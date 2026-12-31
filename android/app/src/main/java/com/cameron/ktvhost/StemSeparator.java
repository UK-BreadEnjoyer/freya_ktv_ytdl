package com.cameron.ktvhost;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.util.Base64;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.providers.NNAPIFlags;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * AI vocal separation for local songs only, using UVR MDX-Net
 * (Kim Vocal 2, fp16 ONNX, MIT-tagged release by Kimberley Jensen /
 * Ultimate Vocal Remover). The 33 MB model is downloaded once on
 * Cameron's tap, checksum-verified, then works offline. Separation
 * runs chunked on-device; vocal + instrumental stems are cached as
 * WAV files per song so it only runs once. Streamed songs (YouTube)
 * never reach this code - there is no audio access to them.
 */
final class StemSeparator {
    interface Progress {
        void onProgress(String kind, String songId, int percent, String state);
    }

    static final String MODEL_URL =
            "https://huggingface.co/uddompang/kamvox-voice-separator/resolve/main/kim-vocal-2.fp16.onnx";
    static final long MODEL_BYTES = 33391006L;
    static final String MODEL_SHA256 =
            "e421ee5c61e77b030c27da6f2afffce4549a4cd5b5b80fd992ed4de60635acc4";
    static final int MODEL_MB = 33;

    private static final int SR = 44100;
    private static final int N_FFT = 7680;
    private static final int HOP = 1024;
    private static final int DIM_F = 3072;
    private static final int DIM_T = 256;
    private static final int CHUNK = HOP * (DIM_T - 1);      // 261120
    private static final int TRIM = N_FFT / 2;               // 3840
    private static final int GEN = CHUNK - 2 * TRIM;         // 253440
    private static final float COMPENSATE = 1.009f;

    private final Context ctx;
    private final Progress progress;
    private final ThreadLocal<float[][]> threadBufs =
            ThreadLocal.withInitial(() -> new float[][]{
                    new float[4 * DIM_F * DIM_T],
                    new float[4 * DIM_F * DIM_T]});
    private final ThreadLocal<float[][][]> threadFrames =
            ThreadLocal.withInitial(() -> new float[2][DIM_T][N_FFT]);
    volatile String modelState = "missing";   // missing|downloading|ready|error:..
    volatile int modelPercent = 0;
    volatile String busySongId = null;
    volatile int busyPercent = 0;
    volatile String busyStage = "";
    volatile String cancelledSongId = null;
    private volatile Thread busyThread = null;
    private volatile ExecutorService busyPool = null;
    volatile String lastError = null;
    volatile String lastSepInfo = null;
    private File uploadFile;
    private OutputStream uploadOut;

    StemSeparator(Context ctx, Progress progress) {
        this.ctx = ctx.getApplicationContext();
        this.progress = progress;
        // If a separation attempt marker survived, the app died
        // during separation (native crash/OOM): switch to safe
        // mode (1 worker, XNNPACK) and surface the error.
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE);
        if (prefs.getString("sepAttempt", null) != null) {
            prefs.edit().remove("sepAttempt")
                    .putBoolean("sepSafeMode", true)
                    .putString("sepProvider", "xnnpack")
                    .putString("lastSepError",
                            "Separation crashed last time - safe mode on (1 worker).")
                    .apply();
            lastError = "crashed:safe mode on";
        }
        if (prefs.getBoolean("sepBenchAttempt", false)) {
            prefs.edit().remove("sepBenchAttempt")
                    .putString("sepProvider", "xnnpack")
                    .putBoolean("sepSafeMode", true).apply();
        }
        if (modelFile().exists() && modelFile().length() == MODEL_BYTES) {
            modelState = "ready";
            modelPercent = 100;
        }
    }

    private File modelFile() {
        return new File(new File(ctx.getFilesDir(), "models"),
                "kim-vocal-2.fp16.onnx");
    }

    private File stemsDir() {
        return new File(ctx.getFilesDir(), "stems");
    }

    /** Existing stem file (.m4a AAC preferred, legacy .wav), or the
     *  .m4a path new separations write to. AAC at 160 kbps is about
     *  4.8 MB per stem for a 4-minute song vs 42 MB WAV, so the
     *  500 MB cache holds roughly 50 songs instead of 6. */
    File stemFile(String songId, String which) {
        File m4a = new File(stemsDir(),
                sanitize(songId) + "-" + which + "2.m4a");
        if (m4a.exists()) return m4a;
        File wav = new File(stemsDir(),
                sanitize(songId) + "-" + which + "2.wav");
        return wav.exists() ? wav : m4a;
    }

    private void deleteStems(String songId) {
        // Legacy pre-1.50 stems too: they were subtracted 3840
        // samples out of alignment and must never be reused.
        for (String which : new String[]{"vocal", "inst"}) {
            new File(stemsDir(), sanitize(songId) + "-" + which + ".m4a")
                    .delete();
            new File(stemsDir(), sanitize(songId) + "-" + which + ".wav")
                    .delete();
        }
        for (String which : new String[]{"vocal", "inst"}) {
            new File(stemsDir(), sanitize(songId) + "-" + which + "2.m4a")
                    .delete();
            new File(stemsDir(), sanitize(songId) + "-" + which + "2.wav")
                    .delete();
        }
    }

    private void deleteTempStems(String songId) {
        for (String which : new String[]{"vocal", "inst"}) {
            for (String ext : new String[]{".m4a.tmp", ".wav.tmp"}) {
                new File(stemsDir(),
                        sanitize(songId) + "-" + which + "2" + ext).delete();
                new File(stemsDir(),
                        sanitize(songId) + "-" + which + ext).delete();
            }
        }
    }

    static String sanitize(String id) {
        return id == null ? "song" : id.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    String modelStatus() {
        if ("downloading".equals(modelState)) {
            return "downloading:" + modelPercent;
        }
        return modelState;
    }

    /**
     * Cap the stem cache: delete oldest stem pairs (LRU by file
     * mtime) until under capBytes, never touching keepKeys
     * (playing/queued songs) or the song being separated.
     */
    void prune(String keepCsv, long capBytes) {
        new Thread(() -> {
            try {
                File dir = new File(ctx.getFilesDir(), "stems");
                File[] files = dir.listFiles();
                if (files == null) return;
                Set<String> keep = new HashSet<>();
                if (keepCsv != null) {
                    for (String k : keepCsv.split(",")) {
                        if (!k.trim().isEmpty()) keep.add(sanitize(k.trim()));
                    }
                }
                if (busySongId != null) keep.add(sanitize(busySongId));
                Map<String, long[]> pairs = new HashMap<>(); // key -> {bytes,lastUsed}
                for (File f : files) {
                    String name = f.getName();
                    String key = name.replaceAll(
                            "-(vocal|inst)2?\\.(wav|m4a)$", "");
                    if (key.equals(name)) continue;
                    long[] e = pairs.getOrDefault(key, new long[]{0, 0});
                    e[0] += f.length();
                    e[1] = Math.max(e[1], f.lastModified());
                    pairs.put(key, e);
                }
                long total = 0;
                for (long[] e : pairs.values()) total += e[0];
                List<Map.Entry<String, long[]>> sorted =
                        new ArrayList<>(pairs.entrySet());
                sorted.sort((a, b) -> Long.compare(a.getValue()[1], b.getValue()[1]));
                for (Map.Entry<String, long[]> e : sorted) {
                    if (total <= capBytes) break;
                    if (keep.contains(e.getKey())) continue;
                    deleteStems(e.getKey());
                    total -= e.getValue()[0];
                }
            } catch (Exception ignored) { }
        }, "ktv-stem-prune").start();
    }

    /** Mark stems recently used so LRU keeps favourites. */
    void touch(String songId) {
        long now = System.currentTimeMillis();
        for (String which : new String[]{"vocal", "inst"}) {
            new File(stemsDir(), sanitize(songId) + "-" + which + "2.m4a")
                    .setLastModified(now);
            new File(stemsDir(), sanitize(songId) + "-" + which + "2.wav")
                    .setLastModified(now);
        }
    }

    /** Diagnostic for settings: stem file names + sizes. */
    String stemInfo(String songId) {
        StringBuilder sb = new StringBuilder();
        for (String which : new String[]{"vocal", "inst"}) {
            File f = stemFile(songId, which);
            if (sb.length() > 0) sb.append(", ");
            sb.append(f.getName()).append(" ")
              .append(f.exists() ? (f.length() / 1024) + "KB" : "missing");
        }
        return sb.toString();
    }

    /** Last separation timing/provider for settings diagnostics. */
    String stemTiming() {
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE);
        String info = lastSepInfo != null ? lastSepInfo
                : prefs.getString("lastSepInfo", "");
        String err = prefs.getString("lastSepError", "");
        // Legacy persisted errors (pre-1.54) can hold a raw
        // "key:InterruptedException" forever - never show that.
        if (err.contains("InterruptedException")
                || err.contains("CancellationException")
                || err.contains("RejectedExecutionException")
                || err.endsWith(":cancelled")) {
            err = "";
            prefs.edit().remove("lastSepError").apply();
        }
        if (!err.isEmpty()) {
            info = (info.isEmpty() ? "" : info + " ")
                    + "Last error: " + err;
        }
        return info;
    }

    String stemStatus(String songId) {
        if (songId != null && songId.equals(busySongId)) {
            return "processing:" + busyPercent
                    + (busyStage.isEmpty() ? "" : ":" + busyStage);
        }
        if (stemFile(songId, "vocal").exists()
                && stemFile(songId, "inst").exists()) {
            return "ready";
        }
        if (lastError != null && songId != null
                && lastError.startsWith(sanitize(songId) + ":")) {
            return "error:" + lastError.substring(sanitize(songId).length() + 1);
        }
        return "none";
    }

    synchronized void downloadModel() {
        if ("ready".equals(modelState) || "downloading".equals(modelState)) {
            return;
        }
        modelState = "downloading";
        modelPercent = 0;
        new Thread(() -> {
            File tmp = new File(modelFile().getParentFile(), "model.tmp");
            try {
                modelFile().getParentFile().mkdirs();
                HttpURLConnection conn = (HttpURLConnection)
                        new URL(MODEL_URL).openConnection();
                conn.setConnectTimeout(20000);
                conn.setReadTimeout(60000);
                conn.setInstanceFollowRedirects(true);
                try (InputStream in = conn.getInputStream();
                     OutputStream out = new BufferedOutputStream(
                             new FileOutputStream(tmp))) {
                    byte[] buf = new byte[65536];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        int pct = (int) Math.min(99, done * 100 / MODEL_BYTES);
                        if (pct != modelPercent) {
                            modelPercent = pct;
                            progress.onProgress("model", "", pct, "downloading");
                        }
                    }
                }
                if (tmp.length() != MODEL_BYTES
                        || !MODEL_SHA256.equals(sha256(tmp))) {
                    tmp.delete();
                    throw new IOException("model checksum mismatch");
                }
                if (!tmp.renameTo(modelFile())) {
                    throw new IOException("could not save model");
                }
                modelState = "ready";
                modelPercent = 100;
                progress.onProgress("model", "", 100, "ready");
            } catch (Exception e) {
                tmp.delete();
                modelState = "error:" + friendly(e);
                progress.onProgress("model", "", 0, modelState);
            }
        }, "ktv-model-download").start();
    }

    // ---- song bytes arrive from JS in base64 chunks (imported songs) ----
    synchronized void uploadBegin(String songId) throws IOException {
        uploadClose();
        File dir = new File(ctx.getCacheDir(), "stem-src");
        dir.mkdirs();
        uploadFile = new File(dir, sanitize(songId) + ".src");
        uploadOut = new BufferedOutputStream(new FileOutputStream(uploadFile));
    }

    synchronized void uploadChunk(String base64) throws IOException {
        if (uploadOut == null) {
            throw new IOException("upload not started");
        }
        uploadOut.write(Base64.decode(base64, Base64.DEFAULT));
    }

    private synchronized void uploadClose() throws IOException {
        if (uploadOut != null) {
            uploadOut.close();
            uploadOut = null;
        }
    }

    /** Separate the just-uploaded song file. */
    void separateUploaded(String songId) {
        try {
            uploadClose();
        } catch (IOException ignored) { }
        File src = uploadFile;
        start(songId, () -> new FileInputStream(src), src);
    }

    /** Separate a watched-folder song straight from its document URI. */
    void separateDoc(String songId, String docUri) {
        Uri uri = Uri.parse(docUri);
        start(songId, () -> ctx.getContentResolver().openInputStream(uri), null);
    }

    // ---- instant centre-cut audio extraction (1.58) ----
    // WebView decodeAudioData fails on video containers, so vocal
    // cut never engaged before AI separation on watched MP4s.
    // Decode the audio track natively to a cached .m4a (AAC, WAV
    // fallback) the page can decode; only the latest song is kept.
    volatile String centreState = "none"; // none|processing|ready:file|error:plain
    volatile String centreKey = null;
    private File centreUploadFile;
    private OutputStream centreUploadOut;

    private File centreDir() {
        return new File(ctx.getCacheDir(), "centre");
    }

    String centreStatus(String songId) {
        if (songId != null && songId.equals(centreKey)) {
            return centreState;
        }
        return "none";
    }

    synchronized void centreUploadBegin(String songId) throws IOException {
        if (centreUploadOut != null) centreUploadOut.close();
        File dir = new File(ctx.getCacheDir(), "stem-src");
        dir.mkdirs();
        centreUploadFile = new File(dir, sanitize(songId) + ".centre-src");
        centreUploadOut = new BufferedOutputStream(
                new FileOutputStream(centreUploadFile));
    }

    synchronized void centreUploadChunk(String base64) throws IOException {
        if (centreUploadOut == null) throw new IOException("upload not started");
        centreUploadOut.write(Base64.decode(base64, Base64.DEFAULT));
    }

    void centreExtractUploaded(String songId) {
        try {
            synchronized (this) {
                if (centreUploadOut != null) {
                    centreUploadOut.close();
                    centreUploadOut = null;
                }
            }
        } catch (IOException ignored) { }
        File src = centreUploadFile;
        centreExtract(songId, () -> new FileInputStream(src), src);
    }

    void centreExtractDoc(String songId, String docUri) {
        Uri uri = Uri.parse(docUri);
        centreExtract(songId,
                () -> ctx.getContentResolver().openInputStream(uri), null);
    }

    private void centreExtract(String songId, SourceOpener opener,
                               File tempSrc) {
        centreKey = songId;
        centreState = "processing";
        new Thread(() -> {
            File srcFile = tempSrc;
            try {
                if (srcFile == null) {
                    File dir = new File(ctx.getCacheDir(), "stem-src");
                    dir.mkdirs();
                    srcFile = new File(dir,
                            sanitize(songId) + ".centre-src");
                    try (InputStream in = opener.open();
                         OutputStream out = new BufferedOutputStream(
                                 new FileOutputStream(srcFile))) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    }
                }
                float[][] mix = decodeTo44100Stereo(srcFile,
                        songId + "-centre");
                centreDir().mkdirs();
                // Keep only this song's centre audio (bounded cache).
                File[] old = centreDir().listFiles();
                if (old != null) for (File f : old) f.delete();
                String base = sanitize(songId) + "-centre";
                File tmp = new File(centreDir(), base + ".m4a.tmp");
                StemWriter writer;
                try {
                    writer = new AacWriter(tmp);
                } catch (Exception aacFail) {
                    tmp = new File(centreDir(), base + ".wav.tmp");
                    writer = new WavWriter(tmp);
                }
                try {
                    writer.write(mix, 0, mix[0].length);
                } finally {
                    writer.close();
                }
                String ext = tmp.getName().endsWith(".wav.tmp")
                        ? ".wav" : ".m4a";
                File fin = new File(centreDir(), base + ext);
                if (!tmp.renameTo(fin)) {
                    throw new IOException("could not save centre audio");
                }
                if (songId.equals(centreKey)) {
                    centreState = "ready:" + fin.getName();
                }
            } catch (Throwable e) {
                if (songId.equals(centreKey)) {
                    centreState = "error:" + friendly(e);
                }
            } finally {
                if (srcFile != null) srcFile.delete();
            }
        }, "ktv-centre-extract").start();
    }

    private interface SourceOpener {
        InputStream open() throws Exception;
    }

    /** Cancel a stuck separation (JS watchdog). Interrupts the
     *  worker and its FFT pool; native calls that cannot be
     *  interrupted abort at the next stage check. Partial stems
     *  are temp files, so cancelling never leaves a fake "ready". */
    /** Busy song key, or "" - JS uses this so a tap on another
     *  song queues instead of being silently dropped by start(). */
    String busySongId() {
        return busySongId == null ? "" : busySongId;
    }

    /** Delete a song's stems: cancel its job first, then remove
     *  vocal/inst .m4a/.wav, temp split files and the cached
     *  source copy. Never touches the user's watched-folder file. */
    void deleteSong(String songId) {
        if (songId == null) return;
        cancel(songId);
        deleteStems(songId);
        deleteTempStems(songId);
        new File(new File(ctx.getCacheDir(), "stem-src"),
                sanitize(songId) + ".src").delete();
        if (lastError != null
                && lastError.startsWith(sanitize(songId) + ":")) {
            lastError = null;
        }
    }

    void cancel(String songId) {
        if (songId != null && songId.equals(busySongId)) {
            cancelledSongId = songId;
            ExecutorService pool = busyPool;
            if (pool != null) pool.shutdownNow();
            Thread t = busyThread;
            if (t != null) t.interrupt();
        }
    }

    private void checkCancelled(String songId) throws IOException {
        if (songId.equals(cancelledSongId)
                || Thread.currentThread().isInterrupted()) {
            throw new IOException("cancelled");
        }
    }

    private void setProgress(String songId, int pct, String stage) {
        busyPercent = pct;
        busyStage = stage;
        progress.onProgress("stem", songId, pct, "processing");
    }

    private synchronized void start(String songId, SourceOpener opener,
                                    File tempSrc) {
        if (busySongId != null) {
            return;
        }
        if (!"ready".equals(modelState)) {
            lastError = sanitize(songId) + ":AI model not downloaded yet";
            progress.onProgress("stem", songId, 0, "error");
            return;
        }
        busySongId = songId;
        busyPercent = 0;
        busyStage = "starting";
        cancelledSongId = null;
        lastError = null;
        ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                .edit().remove("lastSepError").apply();
        Thread worker = new Thread(() -> {
            File srcFile = tempSrc;
            try {
                if (srcFile == null) {
                    File dir = new File(ctx.getCacheDir(), "stem-src");
                    dir.mkdirs();
                    srcFile = new File(dir, sanitize(songId) + ".src");
                    try (InputStream in = opener.open();
                         OutputStream out = new BufferedOutputStream(
                                 new FileOutputStream(srcFile))) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                    }
                }
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                        .edit().putString("sepAttempt", songId)
                        .apply();
                setProgress(songId, 1, "decoding");
                float[][] mix = decodeTo44100Stereo(srcFile, songId);
                checkCancelled(songId);
                separate(songId, mix);
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                        .edit().remove("sepAttempt")
                        .remove("lastSepError").apply();
                lastError = null;
                setProgress(songId, 99, "finishing");
                touch(songId);
                busyStage = "";
                progress.onProgress("stem", songId, 100, "ready");
            } catch (Throwable e) {
                // OOM/native Errors must not crash the app (1.53:
                // separation crashed on Cameron's tablet).
                lastError = sanitize(songId) + ":" + friendly(e);
                android.content.SharedPreferences.Editor ed =
                        ctx.getSharedPreferences("ktv",
                                Context.MODE_PRIVATE).edit();
                if ("cancelled".equals(friendly(e))) {
                    ed.remove("lastSepError");
                } else {
                    ed.putString("lastSepError", String.valueOf(lastError));
                }
                ed.apply();
                deleteTempStems(songId);
                progress.onProgress("stem", songId, 0, "error");
            } finally {
                if (srcFile != null) {
                    srcFile.delete();
                }
                busySongId = null;
                busyPercent = 0;
                busyStage = "";
                busyThread = null;
                busyPool = null;
            }
        }, "ktv-stem-separate");
        busyThread = worker;
        worker.start();
    }

    private void separate(String songId, float[][] mix) throws Exception {
        int total = mix[0].length;
        if (total < SR) {
            throw new IOException("song too short");
        }
        int paddedLen = TRIM + total + GEN;
        float[][] padded = new float[2][paddedLen];
        for (int ch = 0; ch < 2; ch++) {
            System.arraycopy(mix[ch], 0, padded[ch], TRIM, total);
        }
        float[] window = new float[N_FFT];
        for (int i = 0; i < N_FFT; i++) {
            window[i] = (float) (0.5 - 0.5 * Math.cos(2.0 * Math.PI * i / N_FFT));
        }
        deleteTempStems(songId);
        File vocalFile = new File(stemsDir(),
                sanitize(songId) + "-vocal2.m4a.tmp");
        File instFile = new File(stemsDir(),
                sanitize(songId) + "-inst2.m4a.tmp");
        vocalFile.getParentFile().mkdirs();
        // Speed (1.51): model inference dominates (~9.5s/chunk on
        // Cameron's tablet, 6-7 min/song; STFT/iSTFT measured
        // ~0.24s/chunk, FFT is not the bottleneck; int8 dynamic
        // quantisation measured 4x SLOWER, fp32 = fp16 on CPU,
        // larger DIM_T no gain). The lever is the execution
        // provider: NNAPI can run the fp16 graph on GPU/NPU.
        // Benchmark NNAPI vs XNNPACK once on this device with a
        // real chunk, cache the winner, fall back to XNNPACK
        // parallel sessions if NNAPI is not clearly faster.
        long sepStartMs = System.currentTimeMillis();
        String provider = chooseProvider(padded, paddedLen, window);
        int cores = Runtime.getRuntime().availableProcessors();
        // 1.53 crash fix: 4 parallel sessions x ~41MB buffers +
        // activations + full-song mix/padded (~170MB) OOM-crashed
        // the app. Cap at 2 workers (1 for NNAPI), in-flight =
        // workers. Slower than 4 on paper, alive in practice.
        boolean safeMode = ctx.getSharedPreferences("ktv",
                Context.MODE_PRIVATE)
                .getBoolean("sepSafeMode", false);
        int workers = safeMode ? 1
                : "nnapi".equals(provider) ? 1 : 2;
        final String sepProvider = provider;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        busyPool = pool;
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        ThreadLocal<OrtSession> sessions = new ThreadLocal<>();
        List<OrtSession> opened = java.util.Collections.synchronizedList(
                new ArrayList<>());
        try {
            StemWriter vocalOut;
            StemWriter instOut;
            try {
                vocalOut = new AacWriter(vocalFile);
                instOut = new AacWriter(instFile);
            } catch (Exception aacFail) {
                vocalFile = new File(stemsDir(),
                        sanitize(songId) + "-vocal2.wav.tmp");
                instFile = new File(stemsDir(),
                        sanitize(songId) + "-inst2.wav.tmp");
                vocalOut = new WavWriter(vocalFile);
                instOut = new WavWriter(instFile);
            }
            int chunks = (int) Math.ceil((double) total / GEN);
            /* 1.59 deadlock fix (stuck at ~6%): the old code acquired
               an in-flight permit before submitting each chunk and
               only released permits in the writer loop AFTER the
               submit loop - so submission blocked forever once
               `workers` chunks were in flight and the writer never
               ran. Now submission and writing interleave with a
               small window of outstanding futures. */
            java.util.concurrent.atomic.AtomicInteger doneChunks =
                    new java.util.concurrent.atomic.AtomicInteger();
            java.util.ArrayDeque<Future<float[][]>> futs =
                    new java.util.ArrayDeque<>();
            int written = 0;
            int submitted = 0;
            for (int c = 0; c < chunks; c++) {
                checkCancelled(songId);
                final int chunk = c;
                futs.add(pool.submit(() -> {
                        checkCancelled(songId);
                        OrtSession session = sessions.get();
                        if (session == null) {
                            session = createSession(env, 2, sepProvider);
                            sessions.set(session);
                            opened.add(session);
                        }
                        String inputName =
                                session.getInputNames().iterator().next();
                        // Reuse per-thread buffers: spec+vocalSpec+
                        // frames is ~40MB of allocation per chunk,
                        // GC churn across 40+ chunks.
                        float[][] bufs = threadBufs.get();
                        float[] spec = bufs[0];
                        float[] vocalSpec = bufs[1];
                        float[][][] frames = threadFrames.get();
                        stftChunk(padded, paddedLen, chunk * GEN, window,
                                spec, null, 1);
                        try (OnnxTensor tensor = OnnxTensor.createTensor(
                                env, java.nio.FloatBuffer.wrap(spec),
                                new long[]{1, 4, DIM_F, DIM_T});
                             OrtSession.Result result = session.run(
                                     java.util.Collections.singletonMap(
                                             inputName, tensor))) {
                            java.nio.FloatBuffer buf = ((OnnxTensor)
                                    result.get(0)).getFloatBuffer();
                            buf.rewind();
                            buf.get(vocalSpec, 0, Math.min(
                                    vocalSpec.length, buf.remaining()));
                        }
                        float[][] vocalChunk = istft(vocalSpec, window,
                                frames, null, 1);
                        int take = Math.min(GEN, total - chunk * GEN);
                        float[][] out = new float[2][take];
                        for (int ch = 0; ch < 2; ch++) {
                            for (int i = 0; i < take; i++) {
                                // ALIGNMENT (1.50 root cause): istft()
                                // already trims TRIM, so vocalChunk[i]
                                // lines up with mix[chunk*GEN + i].
                                // The old code took vocalChunk[TRIM+i],
                                // subtracting the singer 3840 samples
                                // (87ms) out of alignment - the
                                // instrumental still contained the
                                // singer and 100% doubled. Verified
                                // with a synthetic impulse identity
                                // test (peak at 96160 vs 100000).
                                out[ch][i] = vocalChunk[ch][i] * COMPENSATE;
                            }
                        }
                        int done = doneChunks.incrementAndGet();
                        int pct = 5 + (int) (87.0 * done / chunks);
                        if (pct != busyPercent) {
                            setProgress(songId, pct, "separating");
                        }
                        return out;
                }));
                submitted++;
                // Write oldest chunks while submitting, keeping at
                // most workers*2 futures (and their buffers) alive.
                while (futs.size() > workers * 2
                        || (submitted == chunks && !futs.isEmpty())) {
                    float[][] vocalChunk = futs.poll().get();
                    int take = vocalChunk[0].length;
                    float[][] instChunk = new float[2][take];
                    for (int ch = 0; ch < 2; ch++) {
                        for (int i = 0; i < take; i++) {
                            instChunk[ch][i] =
                                    mix[ch][written + i] - vocalChunk[ch][i];
                        }
                    }
                    vocalOut.write(vocalChunk, 0, take);
                    instOut.write(instChunk, 0, take);
                    written += take;
                }
            }
            checkCancelled(songId);
            setProgress(songId, 94, "finishing vocal");
            vocalOut.close();
            checkCancelled(songId);
            setProgress(songId, 97, "finishing instrumental");
            instOut.close();
            checkCancelled(songId);
            setProgress(songId, 99, "saving");
            String ext = vocalFile.getName().endsWith(".wav.tmp")
                    ? ".wav" : ".m4a";
            File vocalFinal = new File(stemsDir(),
                    sanitize(songId) + "-vocal2" + ext);
            File instFinal = new File(stemsDir(),
                    sanitize(songId) + "-inst2" + ext);
            deleteStems(songId);
            if (!vocalFile.renameTo(vocalFinal)
                    || !instFile.renameTo(instFinal)) {
                throw new IOException("could not save stems");
            }
            long sepSecs = (System.currentTimeMillis() - sepStartMs) / 1000;
            lastSepInfo = "Last separation: " + sepSecs + "s, "
                    + chunks + " chunks, " + workers + " workers, "
                    + sepProvider.toUpperCase()
                    + benchInfoSuffix();
            ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                    .edit().putString("lastSepInfo", lastSepInfo).apply();
        } finally {
            pool.shutdownNow();
            for (OrtSession session : opened) {
                try { session.close(); } catch (Exception ignored) { }
            }
        }
    }

    private OrtSession createSession(OrtEnvironment env, int threads,
                                     String provider) throws Exception {
        OrtSession.SessionOptions opts =
                new OrtSession.SessionOptions();
        opts.setOptimizationLevel(
                OrtSession.SessionOptions.OptLevel.ALL_OPT);
        opts.setInterOpNumThreads(1);
        try {
            File optCache = new File(ctx.getCacheDir(),
                    "mdx-optimized-" + provider + ".onnx");
            opts.setOptimizedModelFilePath(optCache.getAbsolutePath());
        } catch (Throwable ignored) { }
        if ("nnapi".equals(provider)) {
            opts.setIntraOpNumThreads(1);
            // FP16 relaxation + no NNAPI CPU fallback (its CPU path
            // is slower than ORT's; unsupported ops fall to ORT CPU).
            opts.addNnapi(EnumSet.of(NNAPIFlags.USE_FP16,
                    NNAPIFlags.CPU_DISABLED));
            return env.createSession(modelFile().getAbsolutePath(), opts);
        }
        try {
            opts.setIntraOpNumThreads(1);
            Map<String, String> xnn = new HashMap<>();
            xnn.put("intra_op_num_threads", String.valueOf(threads));
            opts.addXnnpack(xnn);
            return env.createSession(modelFile().getAbsolutePath(), opts);
        } catch (Throwable xnnFail) {
            OrtSession.SessionOptions plain =
                    new OrtSession.SessionOptions();
            plain.setIntraOpNumThreads(threads);
            plain.setInterOpNumThreads(1);
            plain.setOptimizationLevel(
                    OrtSession.SessionOptions.OptLevel.ALL_OPT);
            return env.createSession(modelFile().getAbsolutePath(), plain);
        }
    }

    private String benchInfoSuffix() {
        String b = ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                .getString("sepBench", "");
        return b.isEmpty() ? "" : " (benchmark " + b + ")";
    }

    /** One-time on-device provider benchmark with a real chunk.
     *  NNAPI compile cost is excluded by timing its second run.
     *  Winner cached in prefs; any failure means XNNPACK. */
    private String chooseProvider(float[][] padded, int paddedLen,
                                  float[] window) {
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE);
        String cached = prefs.getString("sepProvider", null);
        if (cached != null) return cached;
        String choice = "xnnpack";
        try {
            prefs.edit().putBoolean("sepBenchAttempt", true).apply();
            setProgress(busySongId, 2, "checking fastest engine");
            float[] spec = new float[4 * DIM_F * DIM_T];
            stftChunk(padded, paddedLen, 0, window, spec, null, 1);
            OrtEnvironment env = OrtEnvironment.getEnvironment();
            long nnMs = -1, xnnMs = -1;
            try (OrtSession nn = createSession(env, 1, "nnapi")) {
                runChunk(nn, env, spec); // compile/warmup, untimed
                long t0 = System.nanoTime();
                runChunk(nn, env, spec);
                nnMs = (System.nanoTime() - t0) / 1000000;
            } catch (Throwable nnFail) {
                nnMs = -1;
            }
            try (OrtSession xnn = createSession(env, 2, "xnnpack")) {
                long t0 = System.nanoTime();
                runChunk(xnn, env, spec);
                xnnMs = (System.nanoTime() - t0) / 1000000;
            }
            if (nnMs > 0 && (xnnMs <= 0 || nnMs < xnnMs * 0.85)) {
                choice = "nnapi";
            }
            prefs.edit().remove("sepBenchAttempt")
                    .putString("sepProvider", choice)
                    .putString("sepBench",
                            "NNAPI " + nnMs + "ms/chunk, XNNPACK "
                                    + xnnMs + "ms/chunk")
                    .apply();
        } catch (Throwable benchFail) {
            choice = "xnnpack";
        }
        return choice;
    }

    private void runChunk(OrtSession session, OrtEnvironment env,
                          float[] spec) throws Exception {
        String inputName = session.getInputNames().iterator().next();
        try (OnnxTensor tensor = OnnxTensor.createTensor(
                env, java.nio.FloatBuffer.wrap(spec),
                new long[]{1, 4, DIM_F, DIM_T});
             OrtSession.Result result = session.run(
                     java.util.Collections.singletonMap(
                             inputName, tensor))) {
            ((OnnxTensor) result.get(0)).getFloatBuffer().rewind();
        }
    }

    /** STFT of one chunk, frame FFTs spread across the pool. */
    private void stftChunk(float[][] padded, int paddedLen, int start,
                           float[] window, float[] spec,
                           ExecutorService pool, int threads)
            throws Exception {
        if (pool == null) {
            Fft7680 fft = new Fft7680();
            float[] frameRe = new float[N_FFT];
            float[] frameIm = new float[N_FFT];
            for (int job = 0; job < 2 * DIM_T; job++) {
                int ch = job / DIM_T;
                int f = job % DIM_T;
                int base = start + f * HOP;
                for (int i = 0; i < N_FFT; i++) {
                    int idx = base + i;
                    frameRe[i] = (idx < paddedLen
                            ? padded[ch][idx] : 0f) * window[i];
                    frameIm[i] = 0f;
                }
                fft.transform(frameRe, frameIm, false);
                int plane = ch * 2;
                for (int b = 0; b < DIM_F; b++) {
                    spec[(plane * DIM_F + b) * DIM_T + f] = frameRe[b];
                    spec[((plane + 1) * DIM_F + b) * DIM_T + f] =
                            frameIm[b];
                }
            }
            return;
        }
        List<Future<?>> futs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int tt = t;
            futs.add(pool.submit(() -> {
                Fft7680 fft = new Fft7680();
                float[] frameRe = new float[N_FFT];
                float[] frameIm = new float[N_FFT];
                for (int job = tt; job < 2 * DIM_T; job += threads) {
                    int ch = job / DIM_T;
                    int f = job % DIM_T;
                    int base = start + f * HOP;
                    for (int i = 0; i < N_FFT; i++) {
                        int idx = base + i;
                        frameRe[i] = (idx < paddedLen
                                ? padded[ch][idx] : 0f) * window[i];
                        frameIm[i] = 0f;
                    }
                    fft.transform(frameRe, frameIm, false);
                    int plane = ch * 2;
                    for (int b = 0; b < DIM_F; b++) {
                        spec[(plane * DIM_F + b) * DIM_T + f] = frameRe[b];
                        spec[((plane + 1) * DIM_F + b) * DIM_T + f] =
                                frameIm[b];
                    }
                }
                return null;
            }));
        }
        for (Future<?> f : futs) f.get();
    }

    private float[][] istft(float[] spec, float[] window,
                            float[][][] frames, ExecutorService pool,
                            int threads) throws Exception {
        if (pool == null) {
            Fft7680 fft = new Fft7680();
            float[] frameIm = new float[N_FFT];
            for (int job = 0; job < 2 * DIM_T; job++) {
                int ch = job / DIM_T;
                int f = job % DIM_T;
                float[] frameRe = frames[ch][f];
                Arrays.fill(frameRe, 0f);
                Arrays.fill(frameIm, 0f);
                int plane = ch * 2;
                for (int b = 0; b < DIM_F; b++) {
                    frameRe[b] = spec[(plane * DIM_F + b) * DIM_T + f];
                    frameIm[b] =
                            spec[((plane + 1) * DIM_F + b) * DIM_T + f];
                }
                for (int b = 1; b < N_FFT / 2; b++) {
                    frameRe[N_FFT - b] = frameRe[b];
                    frameIm[N_FFT - b] = -frameIm[b];
                }
                fft.transform(frameRe, frameIm, true);
            }
            float[][] out1 = new float[2][CHUNK + 2 * TRIM];
            for (int ch = 0; ch < 2; ch++) {
                float[] env = new float[CHUNK + 2 * TRIM];
                for (int f = 0; f < DIM_T; f++) {
                    int base = f * HOP;
                    float[] frame = frames[ch][f];
                    for (int i = 0; i < N_FFT; i++) {
                        out1[ch][base + i] += frame[i] * window[i];
                        env[base + i] += window[i] * window[i];
                    }
                }
                for (int i = 0; i < out1[ch].length; i++) {
                    if (env[i] > 1e-8f) out1[ch][i] /= env[i];
                }
            }
            float[][] trimmed1 = new float[2][CHUNK];
            for (int ch = 0; ch < 2; ch++) {
                System.arraycopy(out1[ch], TRIM, trimmed1[ch], 0, CHUNK);
            }
            return trimmed1;
        }
        // Inverse FFTs in parallel into per-frame buffers, then the
        // overlap-add (which has sequential dependencies) per channel.
        List<Future<?>> futs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            final int tt = t;
            futs.add(pool.submit(() -> {
                Fft7680 fft = new Fft7680();
                float[] frameIm = new float[N_FFT];
                for (int job = tt; job < 2 * DIM_T; job += threads) {
                    int ch = job / DIM_T;
                    int f = job % DIM_T;
                    float[] frameRe = frames[ch][f];
                    Arrays.fill(frameRe, 0f);
                    Arrays.fill(frameIm, 0f);
                    int plane = ch * 2;
                    for (int b = 0; b < DIM_F; b++) {
                        frameRe[b] = spec[(plane * DIM_F + b) * DIM_T + f];
                        frameIm[b] =
                                spec[((plane + 1) * DIM_F + b) * DIM_T + f];
                    }
                    for (int b = 1; b < N_FFT / 2; b++) {
                        frameRe[N_FFT - b] = frameRe[b];
                        frameIm[N_FFT - b] = -frameIm[b];
                    }
                    fft.transform(frameRe, frameIm, true);
                }
                return null;
            }));
        }
        for (Future<?> f : futs) f.get();
        float[][] out = new float[2][CHUNK + 2 * TRIM];
        List<Future<?>> addFuts = new ArrayList<>();
        for (int ch0 = 0; ch0 < 2; ch0++) {
            final int ch = ch0;
            addFuts.add(pool.submit(() -> {
            float[] env = new float[CHUNK + 2 * TRIM];
            for (int f = 0; f < DIM_T; f++) {
                int base = f * HOP;
                float[] frame = frames[ch][f];
                for (int i = 0; i < N_FFT; i++) {
                    out[ch][base + i] += frame[i] * window[i];
                    env[base + i] += window[i] * window[i];
                }
            }
            for (int i = 0; i < out[ch].length; i++) {
                if (env[i] > 1e-8f) {
                    out[ch][i] /= env[i];
                }
            }
            return null;
            }));
        }
        for (Future<?> f : addFuts) f.get();
        float[][] trimmed = new float[2][CHUNK];
        for (int ch = 0; ch < 2; ch++) {
            System.arraycopy(out[ch], TRIM, trimmed[ch], 0, CHUNK);
        }
        return trimmed;
    }

    /** Decode any audio/video file to stereo float PCM at 44.1 kHz. */
    private float[][] decodeTo44100Stereo(File src, String songId) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        extractor.setDataSource(src.getAbsolutePath());
        int track = -1;
        MediaFormat format = null;
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat f = extractor.getTrackFormat(i);
            String mime = f.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("audio/")) {
                track = i;
                format = f;
                break;
            }
        }
        if (track < 0) {
            extractor.release();
            throw new IOException("no audio track found");
        }
        extractor.selectTrack(track);
        String mime = format.getString(MediaFormat.KEY_MIME);
        int srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE);
        int srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
        MediaCodec codec = MediaCodec.createDecoderByType(mime);
        codec.configure(format, null, null, 0);
        codec.start();
        List<float[]> blocks = new ArrayList<>();
        int totalFrames = 0;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        boolean inputDone = false;
        boolean outputDone = false;
        int outChannels = srcChannels;
        int outRate = srcRate;
        int pcmEncoding = android.media.AudioFormat.ENCODING_PCM_16BIT;
        try {
            while (!outputDone) {
                checkCancelled(songId);
                if (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(1000);
                    if (inIdx >= 0) {
                        ByteBuffer in = codec.getInputBuffer(inIdx);
                        int size = extractor.readSampleData(in, 0);
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inputDone = true;
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size,
                                    extractor.getSampleTime(), 0);
                            extractor.advance();
                        }
                    }
                }
                int outIdx = codec.dequeueOutputBuffer(info, 1000);
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    outChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    outRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                        pcmEncoding = of.getInteger(
                                MediaFormat.KEY_PCM_ENCODING);
                    }
                } else if (outIdx >= 0) {
                    ByteBuffer out = codec.getOutputBuffer(outIdx);
                    out.position(info.offset);
                    out.limit(info.offset + info.size);
                    out.order(ByteOrder.LITTLE_ENDIAN);
                    int bytesPerSample = pcmEncoding
                            == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            ? 4 : 2;
                    int frames = info.size / (bytesPerSample * outChannels);
                    float[] block = new float[frames * 2];
                    for (int i = 0; i < frames; i++) {
                        float l;
                        float r;
                        if (bytesPerSample == 4) {
                            l = out.getFloat();
                            r = outChannels > 1 ? out.getFloat() : l;
                            for (int extra = 2; extra < outChannels; extra++) {
                                out.getFloat();
                            }
                        } else {
                            l = out.getShort() / 32768f;
                            r = outChannels > 1
                                    ? out.getShort() / 32768f : l;
                            for (int extra = 2; extra < outChannels; extra++) {
                                out.getShort();
                            }
                        }
                        block[i * 2] = l;
                        block[i * 2 + 1] = r;
                    }
                    blocks.add(block);
                    totalFrames += frames;
                    if (totalFrames > SR * 60 * 20) {
                        throw new IOException("song longer than 20 minutes");
                    }
                    codec.releaseOutputBuffer(outIdx, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            != 0) {
                        outputDone = true;
                    }
                }
            }
        } finally {
            codec.stop();
            codec.release();
            extractor.release();
        }
        if (totalFrames == 0) {
            throw new IOException("could not decode audio");
        }
        // Already 44.1 kHz (most files): deinterleave only, no
        // resample pass over every sample.
        if (outRate == SR) {
            float[][] direct = new float[2][totalFrames];
            int pos2 = 0;
            for (float[] b : blocks) {
                for (int i = 0; i < b.length; i += 2) {
                    direct[0][pos2] = b[i];
                    direct[1][pos2] = b[i + 1];
                    pos2++;
                }
            }
            return direct;
        }
        // Resample (linear) to 44.1 kHz stereo.
        int outFrames = (int) ((long) totalFrames * SR / outRate);
        float[][] mix = new float[2][outFrames];
        // Flatten first for simple random access.
        float[] flat = new float[totalFrames * 2];
        int pos = 0;
        for (float[] b : blocks) {
            System.arraycopy(b, 0, flat, pos, b.length);
            pos += b.length;
        }
        double ratio = (double) outRate / SR;
        for (int i = 0; i < outFrames; i++) {
            double srcPos = i * ratio;
            int i0 = (int) srcPos;
            int i1 = Math.min(totalFrames - 1, i0 + 1);
            float frac = (float) (srcPos - i0);
            for (int ch = 0; ch < 2; ch++) {
                float a = flat[i0 * 2 + ch];
                float b = flat[i1 * 2 + ch];
                mix[ch][i] = a + (b - a) * frac;
            }
        }
        return mix;
    }

    private static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String friendly(Throwable e) {
        // A cancel (user, delete, or the queue making room) interrupts the
        // worker. That is a cancel, not an error to show ("InterruptedException").
        for (Throwable c = e; c != null; c = c.getCause()) {
            if (c instanceof InterruptedException
                    || c instanceof java.util.concurrent.CancellationException
                    || c instanceof java.util.concurrent.RejectedExecutionException) {
                return "cancelled";
            }
            if (c.getCause() == c) break;
        }
        String m = e.getMessage();
        if (m != null && (m.contains("InterruptedException")
                || m.contains("CancellationException")
                || m.contains("RejectedExecutionException"))) {
            return "cancelled";
        }
        if (m == null || m.isEmpty()) {
            // Never surface a raw exception class name to the UI.
            return "separation failed - tap Separate vocals to retry";
        }
        return m;
    }

    private interface StemWriter extends AutoCloseable {
        void write(float[][] stereo, int offset, int frames)
                throws IOException;
        @Override void close() throws IOException;
    }

    /** Streaming 16-bit stereo WAV writer; header patched on close. */
    private static final class WavWriter implements StemWriter {
        private final RandomAccessFile raf;
        private long dataBytes = 0;

        WavWriter(File f) throws IOException {
            raf = new RandomAccessFile(f, "rw");
            raf.setLength(0);
            raf.write(new byte[44]);
        }

        private byte[] buf = new byte[0];

        @Override
        public void write(float[][] stereo, int offset, int frames)
                throws IOException {
            if (buf.length < frames * 4) buf = new byte[frames * 4];
            byte[] buf = this.buf;
            int p = 0;
            for (int i = 0; i < frames; i++) {
                for (int ch = 0; ch < 2; ch++) {
                    float v = Math.max(-1f, Math.min(1f,
                            stereo[ch][offset + i]));
                    short s = (short) Math.round(v * 32767f);
                    buf[p++] = (byte) (s & 0xff);
                    buf[p++] = (byte) ((s >> 8) & 0xff);
                }
            }
            raf.write(buf, 0, frames * 4);
            dataBytes += (long) frames * 4;
        }

        @Override
        public void close() throws IOException {
            raf.seek(0);
            writeHeader(raf, dataBytes);
            raf.close();
        }

        private static void writeHeader(RandomAccessFile raf, long dataBytes)
                throws IOException {
            ByteBuffer h = ByteBuffer.allocate(44)
                    .order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes("US-ASCII"));
            h.putInt((int) (36 + dataBytes));
            h.put("WAVE".getBytes("US-ASCII"));
            h.put("fmt ".getBytes("US-ASCII"));
            h.putInt(16);
            h.putShort((short) 1);
            h.putShort((short) 2);
            h.putInt(SR);
            h.putInt(SR * 4);
            h.putShort((short) 4);
            h.putShort((short) 16);
            h.put("data".getBytes("US-ASCII"));
            h.putInt((int) dataBytes);
            raf.write(h.array());
        }
    }

    /** AAC-LC stem writer (160 kbps stereo .m4a via MediaCodec +
     *  MediaMuxer). About 9-10 MB per stem pair for a 4-minute song
     *  instead of 85 MB WAV; quality is well above what karaoke
     *  vocal-cut playback needs. Throws on construction if no
     *  encoder is available so the caller can fall back to WAV. */
    private static final class AacWriter implements StemWriter {
        private final MediaCodec codec;
        private final MediaMuxer muxer;
        private final MediaCodec.BufferInfo info =
                new MediaCodec.BufferInfo();
        private int track = -1;
        private boolean muxerStarted = false;
        private long framesWritten = 0;
        private byte[] pcm = new byte[0];

        AacWriter(File f) throws IOException {
            MediaFormat format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC, SR, 2);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE,
                    MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 160000);
            format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 262144);
            codec = MediaCodec.createEncoderByType(
                    MediaFormat.MIMETYPE_AUDIO_AAC);
            codec.configure(format, null, null,
                    MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            muxer = new MediaMuxer(f.getAbsolutePath(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        }

        @Override
        public void write(float[][] stereo, int offset, int frames)
                throws IOException {
            if (pcm.length < frames * 4) pcm = new byte[frames * 4];
            int p = 0;
            for (int i = 0; i < frames; i++) {
                for (int ch = 0; ch < 2; ch++) {
                    float v = Math.max(-1f, Math.min(1f,
                            stereo[ch][offset + i]));
                    short smp = (short) Math.round(v * 32767f);
                    pcm[p++] = (byte) (smp & 0xff);
                    pcm[p++] = (byte) ((smp >> 8) & 0xff);
                }
            }
            int sent = 0;
            int totalBytes = frames * 4;
            long stallDeadline = System.currentTimeMillis() + 20000;
            while (sent < totalBytes) {
                if (System.currentTimeMillis() > stallDeadline) {
                    throw new IOException("AAC encoder timed out");
                }
                int idx = codec.dequeueInputBuffer(1000);
                if (idx >= 0) {
                    ByteBuffer in = codec.getInputBuffer(idx);
                    int n = Math.min(in.capacity(), totalBytes - sent);
                    in.clear();
                    in.put(pcm, sent, n);
                    long pts = framesWritten * 1000000L / SR;
                    codec.queueInputBuffer(idx, 0, n, pts, 0);
                    framesWritten += n / 4;
                    sent += n;
                    stallDeadline = System.currentTimeMillis() + 20000;
                }
                // Non-blocking: waiting 10ms for output on every
                // small input buffer added minutes over a song.
                drain(false, 0);
            }
        }

        private void drain(boolean endOfStream, long timeoutUs) throws IOException {
            if (endOfStream) {
                long deadline = System.currentTimeMillis() + 20000;
                int idx = -1;
                while (idx < 0) {
                    idx = codec.dequeueInputBuffer(100000);
                    if (idx < 0
                            && System.currentTimeMillis() > deadline) {
                        throw new IOException(
                                "AAC encoder timed out finishing");
                    }
                    if (idx < 0) drain(false, 0);
                }
                codec.queueInputBuffer(idx, 0, 0,
                        framesWritten * 1000000L / SR,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
            long deadline = System.currentTimeMillis() + 20000;
            while (true) {
                int idx = codec.dequeueOutputBuffer(info, timeoutUs);
                if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.getOutputFormat());
                    muxer.start();
                    muxerStarted = true;
                } else if (idx >= 0) {
                    ByteBuffer out = codec.getOutputBuffer(idx);
                    if (out != null && info.size > 0 && muxerStarted
                            && (info.flags
                                & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        out.position(info.offset);
                        out.limit(info.offset + info.size);
                        muxer.writeSampleData(track, out, info);
                    }
                    boolean eos = (info.flags
                            & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    codec.releaseOutputBuffer(idx, false);
                    if (eos) return;
                } else if (endOfStream) {
                    if (System.currentTimeMillis() > deadline) {
                        throw new IOException(
                                "AAC encoder timed out finishing");
                    }
                    // keep waiting for EOS until the deadline
                } else {
                    return;
                }
            }
        }

        @Override
        public void close() throws IOException {
            try {
                drain(true, 100000);
            } finally {
                try { codec.stop(); } catch (Exception ignored) { }
                codec.release();
                if (muxerStarted) {
                    try { muxer.stop(); } catch (Exception ignored) { }
                }
                muxer.release();
            }
        }
    }
}
