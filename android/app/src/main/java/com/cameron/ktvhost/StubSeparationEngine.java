package com.cameron.ktvhost;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/**
 * Placeholder engine (1.67): the old UVR MDX/ONNX separation was
 * removed at Cameron's request so he can add his own. This stub
 * keeps every button/queue/status path working and reports
 * plainly instead of crashing or blocking playback/centre cut.
 *
 * TODO Cameron: replace this class with your engine (see
 * SeparationEngine for the contract), or implement your code
 * right here and return true from isAvailable().
 */
final class StubSeparationEngine implements SeparationEngine {

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public void separate(Context ctx, String songId, File sourceFile,
                         File vocalOut, File instOut,
                         Progress progress,
                         Cancellation cancellation)
            throws IOException {
        // TODO Cameron: your separation code goes here.
        throw new IOException("Separation not available yet");
    }
}
