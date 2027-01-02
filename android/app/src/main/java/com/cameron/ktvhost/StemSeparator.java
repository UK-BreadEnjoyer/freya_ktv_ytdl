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
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Separation plumbing: stem cache, job lifecycle
 * (progress/cancel/status), song upload, centre-cut audio
 * extraction, and stem playback file lookup. Two engines plug
 * in via {@link SeparationEngine}, selected per job by method
 * name: "dsp" ({@link DspSeparationEngine}, fast adaptive
 * spectral DSP, always available) and "ai"
 * ({@link AiSeparationEngine}, UVR MDX-Net ONNX restored from
 * pre-1.67, best quality, needs the one-time model download).
 * Instant centre cut in the web player is the third option.
 * Both engines write the same stem pair; re-separating with
 * the other method replaces it (last method wins, recorded
 * for stemInfo).
 *
 * Existing stems from older versions still play: stemStatus()
 * reports "ready" when both cached files exist, and the page
 * loads them exactly as before. Centre cut is unaffected.
 */
final class StemSeparator {
    interface Progress {
        void onProgress(String kind, String songId, int percent, String state);
    }

    static final int SR = 44100;

    private final Context ctx;
    private final Progress progress;
    /** Fast adaptive spectral DSP engine ("dsp" method). */
    private final SeparationEngine dspEngine = new DspSeparationEngine();
    /** UVR MDX-Net ONNX engine ("ai" method); created in the
     *  constructor because it needs Context + progress for the
     *  model download and crash-marker handling. */
    private final AiSeparationEngine aiEngine;
    private volatile SeparationEngine busyEngine = null;
    volatile String busyMethod = "";
    volatile String busySongId = null;
    volatile int busyPercent = 0;
    volatile String busyStage = "";
    volatile String cancelledSongId = null;
    private volatile Thread busyThread = null;
    volatile String lastError = null;
    private File uploadFile;
    private OutputStream uploadOut;

    StemSeparator(Context ctx, Progress progress) {
        this.ctx = ctx.getApplicationContext();
        this.progress = progress;
        this.aiEngine = new AiSeparationEngine(this.ctx, progress);
    }

    /** Normalise a method name from the web bridge: "ai" (also
     *  "onnx"/"uvr"/"mdx") selects the AI engine; anything else,
     *  including null/empty, is the always-available "dsp". */
    static String normalizeMethod(String method) {
        if (method != null) {
            String m = method.trim().toLowerCase(java.util.Locale.US);
            if (m.equals("ai") || m.equals("onnx") || m.equals("uvr")
                    || m.equals("mdx")) {
                return "ai";
            }
        }
        return "dsp";
    }

    private SeparationEngine engineFor(String method) {
        return "ai".equals(method) ? aiEngine : dspEngine;
    }

    /** Availability of one method for the page:
     *  dsp -> "ready"; ai -> "ready" | "missing" |
     *  "downloading:<pct>" | "error:<message>". */
    String methodStatus(String method) {
        String m = normalizeMethod(method);
        return "ai".equals(m) ? aiEngine.modelStatus() : "ready";
    }

    /** Both methods at once, e.g. "dsp:ready,ai:missing". */
    String methodsSummary() {
        return "dsp:ready,ai:" + aiEngine.modelStatus();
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

    /** AI model status for the page (pre-1.67 semantics):
     *  "missing" | "downloading:<pct>" | "ready" |
     *  "error:<message>". DSP needs no model; see methodStatus. */
    String modelStatus() {
        return aiEngine.modelStatus();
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
        String method = ctx.getSharedPreferences("ktv",
                Context.MODE_PRIVATE)
                .getString("stemMethod:" + sanitize(songId), "");
        if (!method.isEmpty()) sb.append(", method=").append(method);
        return sb.toString();
    }

    /** Separation status line for settings diagnostics
     *  (last AI separation timing/provider + last error). */
    String stemTiming() {
        return aiEngine.stemTiming();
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

    /** Download the AI model once (33 MB, SHA-256 verified);
     *  progress arrives as kind="model" callbacks. No-op when
     *  already ready/downloading. */
    void downloadModel() {
        aiEngine.downloadModel();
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

    /** Separate the just-uploaded song file (default "dsp"). */
    void separateUploaded(String songId) {
        separateUploaded(songId, "dsp");
    }

    /** Separate the just-uploaded song file with the given
     *  method ("dsp" | "ai"). Returns false if another job is
     *  busy or the AI model is not downloaded yet. */
    boolean separateUploaded(String songId, String method) {
        try {
            uploadClose();
        } catch (IOException ignored) { }
        File src = uploadFile;
        return start(songId, () -> new FileInputStream(src), src, method);
    }

    /** Separate a watched-folder song straight from its document
     *  URI (default "dsp"). */
    void separateDoc(String songId, String docUri) {
        separateDoc(songId, docUri, "dsp");
    }

    /** Separate a watched-folder song with the given method
     *  ("dsp" | "ai"). Returns false if busy / AI model missing. */
    boolean separateDoc(String songId, String docUri, String method) {
        Uri uri = Uri.parse(docUri);
        return start(songId,
                () -> ctx.getContentResolver().openInputStream(uri),
                null, method);
    }

    // ---- separation on the controller (1.77): the host never runs the AI ----
    private File stageFile;
    private OutputStream stageOut;

    /** Host: copy a song's audio here so the controller can fetch it. */
    synchronized void stageBegin(String key) throws IOException {
        stageClose();
        File dir = new File(ctx.getCacheDir(), "stem-stage");
        dir.mkdirs();
        stageFile = new File(dir, sanitize(key) + ".src");
        stageOut = new BufferedOutputStream(new FileOutputStream(stageFile));
    }

    synchronized void stageChunk(String base64) throws IOException {
        if (stageOut == null) throw new IOException("stage not started");
        stageOut.write(Base64.decode(base64, Base64.DEFAULT));
    }

    synchronized void stageClose() throws IOException {
        if (stageOut != null) { stageOut.close(); stageOut = null; }
    }

    File stagedFile(String key) {
        File f = new File(new File(ctx.getCacheDir(), "stem-stage"),
                sanitize(key) + ".src");
        return f.isFile() ? f : null;
    }

    void deleteStaged(String key) {
        File f = new File(new File(ctx.getCacheDir(), "stem-stage"),
                sanitize(key) + ".src");
        if (f.exists()) f.delete();
    }

    /** Controller: fetch the host's audio over HTTP and separate it here. */
    boolean separateUrl(String songId, String url, String method) {
        return start(songId, () -> {
            java.net.HttpURLConnection c =
                    (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(30000);
            if (c.getResponseCode() != 200)
                throw new IOException("host audio HTTP " + c.getResponseCode());
            return c.getInputStream();
        }, null, method);
    }

    /** Controller: send the finished stems to the host. */
    boolean pushStems(String songId, String baseUrl, String code) {
        try {
            for (String which : new String[]{"vocal", "inst"}) {
                File f = stemFile(songId, which);
                if (!f.isFile()) return false;
                String ext = f.getName().endsWith(".wav") ? "wav" : "m4a";
                java.net.URL u = new java.net.URL(baseUrl + "/ctl/stem?code="
                        + java.net.URLEncoder.encode(code, "UTF-8")
                        + "&key=" + java.net.URLEncoder.encode(songId, "UTF-8")
                        + "&which=" + which + "&ext=" + ext);
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(f.length());
                c.setConnectTimeout(8000);
                c.setReadTimeout(60000);
                try (InputStream in = new java.io.FileInputStream(f);
                     OutputStream out = c.getOutputStream()) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                if (c.getResponseCode() != 200) return false;
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Host: one stem arrived from the controller; true once both are in. */
    synchronized boolean acceptRemoteStem(String songId, String which, String ext,
                                          InputStream in, long length) throws IOException {
        stemsDir().mkdirs();
        String e = "wav".equals(ext) ? "wav" : "m4a";
        File tmp = new File(stemsDir(), sanitize(songId) + "-" + which + "2." + e + ".tmp");
        long remaining = length;
        byte[] buf = new byte[65536];
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
            while (remaining > 0) {
                int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                if (n < 0) break;
                out.write(buf, 0, n);
                remaining -= n;
            }
        }
        if (remaining > 0) { tmp.delete(); throw new IOException("incomplete stem"); }
        File[] tmps = new File[2];
        String[] names = {"vocal", "inst"};
        for (int i = 0; i < 2; i++) {
            for (String x : new String[]{"m4a", "wav"}) {
                File t = new File(stemsDir(), sanitize(songId) + "-" + names[i] + "2." + x + ".tmp");
                if (t.exists()) tmps[i] = t;
            }
        }
        if (tmps[0] == null || tmps[1] == null) return false;
        for (String w : names) {
            new File(stemsDir(), sanitize(songId) + "-" + w + "2.m4a").delete();
            new File(stemsDir(), sanitize(songId) + "-" + w + "2.wav").delete();
        }
        for (int i = 0; i < 2; i++) {
            String name = tmps[i].getName();
            tmps[i].renameTo(new File(stemsDir(), name.substring(0, name.length() - 4)));
        }
        deleteStaged(songId);
        return true;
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
                float[][] mix = decodeTo44100Stereo(srcFile, null);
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
     *  worker; the engine polls its Cancellation and aborts.
     *  Partial stems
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
            SeparationEngine e = busyEngine;
            if (e != null) e.onCancel();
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

    private synchronized boolean start(String songId,
                                       SourceOpener opener,
                                       File tempSrc, String method) {
        if (busySongId != null) {
            return false;
        }
        final String sepMethod = normalizeMethod(method);
        final SeparationEngine engine = engineFor(sepMethod);
        if (!engine.isAvailable()) {
            lastError = sanitize(songId)
                    + ":AI model not downloaded yet";
            progress.onProgress("stem", songId, 0, "error");
            return false;
        }
        busySongId = songId;
        busyMethod = sepMethod;
        busyEngine = engine;
        busyPercent = 0;
        busyStage = "starting";
        cancelledSongId = null;
        lastError = null;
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
                deleteTempStems(songId);
                stemsDir().mkdirs();
                File vocalTmp = new File(stemsDir(),
                        sanitize(songId) + "-vocal2.m4a.tmp");
                File instTmp = new File(stemsDir(),
                        sanitize(songId) + "-inst2.m4a.tmp");
                setProgress(songId, 1, "starting");
                // The engine writes the two .tmp stem files (AAC
                // .m4a preferred; rename the temps to .wav.tmp
                // first if it writes WAV - see SeparationEngine).
                engine.separate(ctx, songId, srcFile, vocalTmp, instTmp,
                        (percent, stage) -> setProgress(songId,
                                Math.max(0, Math.min(99, percent)),
                                stage == null ? "" : stage),
                        () -> songId.equals(cancelledSongId)
                                || Thread.currentThread().isInterrupted());
                checkCancelled(songId);
                // Engine may have written WAV temps instead.
                File vocalDone = vocalTmp.exists() ? vocalTmp
                        : new File(stemsDir(),
                                sanitize(songId) + "-vocal2.wav.tmp");
                File instDone = instTmp.exists() ? instTmp
                        : new File(stemsDir(),
                                sanitize(songId) + "-inst2.wav.tmp");
                if (!vocalDone.exists() || !instDone.exists()) {
                    throw new IOException(
                            "separation produced no stems");
                }
                setProgress(songId, 99, "saving");
                String vExt = vocalDone.getName().endsWith(".wav.tmp")
                        ? ".wav" : ".m4a";
                String iExt = instDone.getName().endsWith(".wav.tmp")
                        ? ".wav" : ".m4a";
                File vocalFinal = new File(stemsDir(),
                        sanitize(songId) + "-vocal2" + vExt);
                File instFinal = new File(stemsDir(),
                        sanitize(songId) + "-inst2" + iExt);
                deleteStems(songId);
                if (!vocalDone.renameTo(vocalFinal)
                        || !instDone.renameTo(instFinal)) {
                    throw new IOException("could not save stems");
                }
                lastError = null;
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                        .edit().putString(
                                "stemMethod:" + sanitize(songId),
                                sepMethod).apply();
                touch(songId);
                busyStage = "";
                progress.onProgress("stem", songId, 100, "ready");
            } catch (Throwable e) {
                lastError = sanitize(songId) + ":" + friendly(e);
                if ("ai".equals(sepMethod)) {
                    android.content.SharedPreferences.Editor ed =
                            ctx.getSharedPreferences("ktv",
                                    Context.MODE_PRIVATE).edit();
                    if ("cancelled".equals(friendly(e))) {
                        ed.remove("lastSepError");
                    } else {
                        ed.putString("lastSepError",
                                String.valueOf(lastError));
                    }
                    ed.apply();
                }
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
                busyEngine = null;
                busyMethod = "";
            }
        }, "ktv-stem-separate");
        busyThread = worker;
        worker.start();
        return true;
    }

    /** Decode any audio/video file to stereo float PCM at 44.1 kHz. */
    static float[][] decodeTo44100Stereo(File src,
            SeparationEngine.Cancellation cancellation) throws Exception {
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
                if (cancellation != null && cancellation.isCancelled())
                    throw new IOException("cancelled");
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

    static String friendly(Throwable e) {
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

    /** ".m4a.tmp" path -> matching ".wav.tmp" path, for the
     *  WAV fallback when the AAC encoder is unavailable. */
    static File wavTmp(File m4aTmp) {
        String name = m4aTmp.getName();
        if (name.endsWith(".m4a.tmp")) {
            name = name.substring(0,
                    name.length() - ".m4a.tmp".length()) + ".wav.tmp";
        }
        return new File(m4aTmp.getParentFile(), name);
    }

    interface StemWriter extends AutoCloseable {
        void write(float[][] stereo, int offset, int frames)
                throws IOException;
        @Override void close() throws IOException;
    }

    /** Streaming 16-bit stereo WAV writer; header patched on close. */
    static final class WavWriter implements StemWriter {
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
    static final class AacWriter implements StemWriter {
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
