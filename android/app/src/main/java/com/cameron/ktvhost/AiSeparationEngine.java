package com.cameron.ktvhost;

import android.content.Context;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.providers.NNAPIFlags;

/**
 * AI separation engine ("ai" method): UVR MDX-Net (Kim Vocal 2,
 * fp16 ONNX, MIT-tagged release by Kimberley Jensen / Ultimate
 * Vocal Remover), restored from the pre-1.67 code (1.66) where it
 * lived inside StemSeparator. Best quality, slow: the 33 MB model
 * is downloaded once on Cameron's tap, checksum-verified, then
 * works offline; separation runs chunked on-device (minutes per
 * song) with NNAPI-vs-XNNPACK provider benchmarking and a
 * crash-marker safe mode. The fast adaptive DSP engine
 * (DspSeparationEngine, "dsp" method) and instant centre cut in
 * the web player remain available alongside it.
 */
final class AiSeparationEngine implements SeparationEngine {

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
    private final StemSeparator.Progress progress;
    private final ThreadLocal<float[][]> threadBufs =
            ThreadLocal.withInitial(() -> new float[][]{
                    new float[4 * DIM_F * DIM_T],
                    new float[4 * DIM_F * DIM_T]});
    private final ThreadLocal<float[][][]> threadFrames =
            ThreadLocal.withInitial(() -> new float[2][DIM_T][N_FFT]);
    volatile String modelState = "missing";   // missing|downloading|ready|error:..
    volatile int modelPercent = 0;
    private volatile ExecutorService busyPool = null;
    volatile String lastSepInfo = null;

    AiSeparationEngine(Context ctx, StemSeparator.Progress progress) {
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

    /** Available only once the model is downloaded. */
    @Override
    public boolean isAvailable() {
        return "ready".equals(modelState);
    }

    @Override
    public void onCancel() {
        ExecutorService pool = busyPool;
        if (pool != null) pool.shutdownNow();
    }

    private static void checkCancelled(Cancellation cancellation)
            throws IOException {
        if (cancellation.isCancelled()
                || Thread.currentThread().isInterrupted()) {
            throw new IOException("cancelled");
        }
    }

    @Override
    public void separate(Context ctx, String songId, File sourceFile,
                         File vocalOut, File instOut,
                         Progress progress,
                         Cancellation cancellation)
            throws Exception {
        if (!isAvailable()) {
            throw new IOException("AI model not downloaded yet");
        }
        progress.onProgress(1, "decoding");
        float[][] mix = StemSeparator.decodeTo44100Stereo(
                sourceFile, cancellation);
        checkCancelled(cancellation);
        // Crash marker: cleared only on success, so a native
        // crash/OOM death switches the next launch to safe mode.
        this.ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                .edit().putString("sepAttempt", songId).apply();
        separateChunks(songId, mix, vocalOut, instOut,
                progress, cancellation);
        this.ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                .edit().remove("sepAttempt")
                .remove("lastSepError").apply();
    }

    String modelStatus() {
        if ("downloading".equals(modelState)) {
            return "downloading:" + modelPercent;
        }
        return modelState;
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
                modelState = "error:" + StemSeparator.friendly(e);
                progress.onProgress("model", "", 0, modelState);
            }
        }, "ktv-model-download").start();
    }

    private void separateChunks(String songId, float[][] mix,
                                File vocalOut, File instOut,
                                Progress progress,
                                Cancellation cancellation)
            throws Exception {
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
        File vocalFile = vocalOut;
        File instFile = instOut;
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
        String provider = chooseProvider(padded, paddedLen, window, progress);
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
            StemSeparator.StemWriter vocalWriter;
            StemSeparator.StemWriter instWriter;
            try {
                vocalWriter = new StemSeparator.AacWriter(vocalFile);
                instWriter = new StemSeparator.AacWriter(instFile);
            } catch (Exception aacFail) {
                // Remove any partial .m4a.tmp so the plumbing
                // picks up the .wav.tmp pair instead.
                vocalOut.delete();
                instOut.delete();
                vocalFile = StemSeparator.wavTmp(vocalOut);
                instFile = StemSeparator.wavTmp(instOut);
                vocalWriter = new StemSeparator.WavWriter(vocalFile);
                instWriter = new StemSeparator.WavWriter(instFile);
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
            java.util.concurrent.atomic.AtomicInteger lastPct =
                    new java.util.concurrent.atomic.AtomicInteger(-1);
            java.util.ArrayDeque<Future<float[][]>> futs =
                    new java.util.ArrayDeque<>();
            int written = 0;
            int submitted = 0;
            for (int c = 0; c < chunks; c++) {
                checkCancelled(cancellation);
                final int chunk = c;
                futs.add(pool.submit(() -> {
                        checkCancelled(cancellation);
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
                        if (pct != lastPct.getAndSet(pct)) {
                            progress.onProgress(pct, "separating");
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
                    vocalWriter.write(vocalChunk, 0, take);
                    instWriter.write(instChunk, 0, take);
                    written += take;
                }
            }
            checkCancelled(cancellation);
            progress.onProgress(94, "finishing vocal");
            vocalWriter.close();
            checkCancelled(cancellation);
            progress.onProgress(97, "finishing instrumental");
            instWriter.close();
            checkCancelled(cancellation);
            progress.onProgress(99, "saving");
            long sepSecs = (System.currentTimeMillis() - sepStartMs) / 1000;
            lastSepInfo = "Last separation: " + sepSecs + "s, "
                    + chunks + " chunks, " + workers + " workers, "
                    + sepProvider.toUpperCase()
                    + benchInfoSuffix();
            ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE)
                    .edit().putString("lastSepInfo", lastSepInfo).apply();
        } finally {
            pool.shutdownNow();
            busyPool = null;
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
                                  float[] window, Progress progress) {
        android.content.SharedPreferences prefs =
                ctx.getSharedPreferences("ktv", Context.MODE_PRIVATE);
        String cached = prefs.getString("sepProvider", null);
        if (cached != null) return cached;
        String choice = "xnnpack";
        try {
            prefs.edit().putBoolean("sepBenchAttempt", true).apply();
            progress.onProgress(2, "checking fastest engine");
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

}
