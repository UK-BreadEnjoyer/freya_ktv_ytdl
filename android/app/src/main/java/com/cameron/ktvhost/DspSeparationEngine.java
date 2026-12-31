package com.cameron.ktvhost;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * On-device adaptive spectral separation engine (see
 * {@link DspSeparationCore} for the algorithm). No model, no
 * download, no native code: decode to 44.1 kHz stereo, run the
 * DSP core, write vocal + instrumental stems as AAC .m4a
 * (WAV fallback if the AAC encoder is unavailable).
 *
 * Centre cut in the web player stays as the instant fallback
 * for streamed songs and songs without stems; this engine is
 * the higher-quality offline path for local songs.
 */
final class DspSeparationEngine implements SeparationEngine {

    @Override
    public boolean isAvailable() {
        return true;
    }

    @Override
    public void separate(Context ctx, String songId, File sourceFile,
                         File vocalOut, File instOut,
                         Progress progress,
                         Cancellation cancellation)
            throws Exception {
        progress.onProgress(2, "decoding");
        float[][] mix = StemSeparator.decodeTo44100Stereo(
                sourceFile, cancellation);
        if (cancellation.isCancelled()) {
            throw new IOException("cancelled");
        }
        // Core returns the vocal stem and turns mix into the
        // instrumental stem in place.
        float[][] vocal = DspSeparationCore.separate(mix,
                new DspSeparationCore.Listener() {
                    @Override
                    public void onProgress(int percent) {
                        // Core reports 0-99; leave room for writing.
                        progress.onProgress(
                                3 + percent * 90 / 100, "separating");
                    }

                    @Override
                    public boolean isCancelled() {
                        return cancellation.isCancelled();
                    }
                });
        if (cancellation.isCancelled()) {
            throw new IOException("cancelled");
        }
        progress.onProgress(95, "saving");
        try {
            writeStem(vocalOut, vocal, true);
            writeStem(instOut, mix, true);
        } catch (Exception aacFail) {
            if (cancellation.isCancelled()) {
                throw new IOException("cancelled");
            }
            // AAC unavailable/failed: remove any partial .m4a.tmp
            // so the plumbing picks up the .wav.tmp pair instead.
            vocalOut.delete();
            instOut.delete();
            writeStem(StemSeparator.wavTmp(vocalOut), vocal, false);
            writeStem(StemSeparator.wavTmp(instOut), mix, false);
        }
        progress.onProgress(99, "saving");
    }

    /** Write in chunks so a cancel lands promptly on long songs
     *  is unnecessary here (encoding is fast); chunking mainly
     *  bounds the writer's PCM buffer. */
    private static void writeStem(File out, float[][] stereo,
                                  boolean aac) throws IOException {
        StemSeparator.StemWriter writer = aac
                ? new StemSeparator.AacWriter(out)
                : new StemSeparator.WavWriter(out);
        try {
            int frames = stereo[0].length;
            int chunk = StemSeparator.SR * 5;
            for (int pos = 0; pos < frames; pos += chunk) {
                writer.write(stereo, pos,
                        Math.min(chunk, frames - pos));
            }
        } finally {
            writer.close();
        }
    }
}
