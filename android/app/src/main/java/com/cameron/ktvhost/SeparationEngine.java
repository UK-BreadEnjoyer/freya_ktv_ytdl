package com.cameron.ktvhost;

import android.content.Context;

import java.io.File;

/**
 * Separation engine contract. Two implementations ship:
 * DspSeparationEngine ("dsp" method, fast adaptive spectral
 * DSP, see DspSeparationCore) and AiSeparationEngine ("ai"
 * method, UVR MDX-Net ONNX, best quality, model download,
 * minutes per song). StemSeparator selects by method name;
 * instant centre cut in the web player is the third option.
 * Everything else - buttons, queue, progress, cancel, stem
 * cache, stem playback routing - is plumbing that needs no
 * changes.
 *
 * Contract:
 *  - separate() runs on a background thread. Block as long as
 *    you need; report progress as you go.
 *  - Input: sourceFile = the song file (audio or video
 *    container, local songs only - streamed songs never reach
 *    here). It is a temp copy; do not delete it.
 *  - Output: write the vocal stem to vocalOut and the
 *    instrumental stem to instOut. AAC .m4a is preferred
 *    (StemSeparator.AacWriter); if you write WAV instead, write
 *    to the same paths with ".m4a.tmp" changed to ".wav.tmp"
 *    (StemSeparator.WavWriter) and the plumbing renames either.
 *    Stems must be sample-aligned with the original song.
 *  - Helpers you can reuse (all static):
 *      float[][] mix = StemSeparator.decodeTo44100Stereo(
 *              sourceFile, cancellation); // stereo float PCM
 *    and the AAC/WAV writers:
 *      try (StemSeparator.StemWriter w =
 *               new StemSeparator.AacWriter(vocalOut)) {
 *          w.write(stereoFloatPcm, 0, frames); // float[2][frames]
 *      }
 *  - Cancellation: poll cancellation.isCancelled() regularly
 *    and throw new java.io.IOException("cancelled") when true.
 *    Partial .tmp files are cleaned up for you.
 *  - Errors: throw with a plain message; it is shown to the
 *    user as-is. Never crash the app.
 *  - isAvailable(): return true once your engine works. The
 *    Separate buttons and Settings toggle light up from this.
 */
interface SeparationEngine {

    interface Progress {
        /** percent 0-99 while working; stage is a short label. */
        void onProgress(int percent, String stage);
    }

    interface Cancellation {
        boolean isCancelled();
    }

    boolean isAvailable();

    /** Called when the running job is cancelled, in addition to
     *  the worker thread being interrupted and Cancellation
     *  turning true. Engines with worker pools shut them down. */
    default void onCancel() { }

    void separate(Context ctx, String songId, File sourceFile,
                  File vocalOut, File instOut,
                  Progress progress, Cancellation cancellation)
            throws Exception;
}
