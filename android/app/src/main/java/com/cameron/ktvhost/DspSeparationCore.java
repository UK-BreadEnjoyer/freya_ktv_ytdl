package com.cameron.ktvhost;

import java.io.IOException;
import java.util.Arrays;

/**
 * Adaptive spectral vocal separation, plain Java (no Android APIs,
 * no model, no native code) so it can be unit-tested on a desktop
 * JVM with synthetic mixes.
 *
 * How it works, per STFT frame (2048 FFT / 512 hop, Hann, own FFT):
 *
 *  1. Instrument floor tracking. A cheap first pass (hop 1024,
 *     mid+side only) builds a per-bin magnitude histogram over the
 *     whole song; a low percentile seeds each bin's "instrument
 *     floor" - the level that bin sits at when the singer is not
 *     on it. During the main pass the floor keeps adapting:
 *     fast down when the bin drops, very slow up while energy is
 *     above it (slower still on bins currently masked as vocal,
 *     so a held note is not learned into the floor). Energy well
 *     above the floor is candidate vocal; energy at the floor is
 *     accompaniment, however loud or centred it is.
 *
 *  2. Voice estimation. The singer's fundamental (70-600 Hz) is
 *     tracked from the floor-excess spectrum, centre-weighted,
 *     by harmonic-sum scoring with a continuity prior. Voicing
 *     confidence is the share of excess energy sitting on that
 *     harmonic comb. Per bin, a harmonic score says how close
 *     the bin is to a multiple of the tracked F0 (tolerance in
 *     cents, so vibrato is covered). No confident voice -> no
 *     harmonic evidence -> masks stay low and centre instruments
 *     in intros/breaks are left alone.
 *
 *  3. Mask cues combined per bin (never one cue alone):
 *       - harmonic score x voicing (main evidence),
 *       - centre dominance |mid|^2/(|mid|^2+|side|^2) - one cue,
 *         NOT a centre cut: panned/stereo energy can still be
 *         masked when it is harmonic + above floor (echo), and
 *         centred energy at the floor is kept (bass, kick,
 *         centre chords),
 *       - excess above the tracked floor (mid and side),
 *       - vocal band weight (formant region full weight, sub-bass
 *         and cymbal air protected),
 *       - sibilance: centre, above-floor noise in 3-9 kHz shortly
 *         after voiced frames,
 *       - percussion guard: broadband transient frames with low
 *         voicing get masks scaled down below 3.5 kHz.
 *     The cue probability multiplies a Wiener-style gain from
 *     excess power over floor power, frequency- and time-smoothed
 *     (fast attack, slower release) to avoid musical noise.
 *
 *  4. Echo/reverb suppression. A per-bin tail state remembers
 *     bins recently masked as vocal and decays over ~1 s; the
 *     tracked F0 is also held (decaying) after voicing stops.
 *     Decaying energy still above the floor on those harmonic
 *     bins - mid or side, so stereo/panned repeats count - keeps
 *     a high mask even as it gets quiet and loses centre
 *     dominance. Once the tail falls to the floor, suppression
 *     stops, so the accompaniment underneath is not eaten.
 *
 *  5. Stems. The same real mask is applied to L and R spectra
 *     (stereo image of what remains is preserved), overlap-added
 *     into the vocal stem; instrumental = mix - vocal sample by
 *     sample, so the two stems always sum exactly to the mix and
 *     stay sample-aligned with it.
 *
 * Limits (honest): this is DSP, not a neural model. A centre
 * instrument playing the singer's exact harmonics at the same
 * time is partly removed with the voice; harmony/backing vocals
 * at a different F0 are only caught by centre+excess cues;
 * dense loud mixes with the voice buried will leak. It should
 * beat centre cut most where centre cut fails: centre bass/
 * drums/chords kept, stereo echo/reverb reduced.
 */
final class DspSeparationCore {

    static final int SR = 44100;
    private static final int N = 2048;          // FFT size
    private static final int HOP = 512;         // ~11.6 ms
    private static final int BINS = N / 2 + 1;
    private static final double BIN_HZ = (double) SR / N;

    /** Set by desktop tests to print f0/voicing once a second. */
    static boolean debug = false;

    interface Listener {
        void onProgress(int percent);
        boolean isCancelled();
    }

    /**
     * Separate stereo float PCM at 44.1 kHz.
     * Returns the vocal stem; {@code mix} is modified in place
     * into the instrumental stem (so peak memory is two stereo
     * buffers, not three). Both are float[2][frames].
     */
    static float[][] separate(float[][] mix, Listener listener)
            throws IOException {
        int len = mix[0].length;
        DspSeparationCore core = new DspSeparationCore();
        core.seedFloors(mix, listener);
        float[][] vocal = new float[2][len];
        core.runMainPass(mix, vocal, listener);
        // Instrumental = mix - vocal, exact complement.
        for (int ch = 0; ch < 2; ch++) {
            float[] m = mix[ch];
            float[] v = vocal[ch];
            for (int i = 0; i < len; i++) m[i] -= v[i];
        }
        if (listener != null) listener.onProgress(99);
        return vocal;
    }

    // ---- FFT state (precomputed tables, reused buffers) ----
    private final float[] window = new float[N];
    private final int[] rev = new int[N];
    private final float[] twCos = new float[N / 2];
    private final float[] twSin = new float[N / 2];
    private final float[] reL = new float[N], imL = new float[N];
    private final float[] reR = new float[N], imR = new float[N];

    // ---- per-bin state ----
    private final float[] floorMid = new float[BINS];
    private final float[] floorSide = new float[BINS];
    private final float[] bandWeight = new float[BINS];
    private final float[] sibWeight = new float[BINS];
    private final float[] maskPrev = new float[BINS];
    private final float[] tail = new float[BINS];
    private final float[] prevMagMid = new float[BINS];
    private final float[] magMid = new float[BINS];
    private final float[] magSide = new float[BINS];
    private final float[] centre = new float[BINS];
    private final float[] excess = new float[BINS];
    private final float[] harm = new float[BINS];
    private final float[] gain = new float[BINS];
    private final float[] dilated = new float[BINS];

    // ---- voice tracking state ----
    private double f0 = 0;          // tracked fundamental, Hz
    private double tailF0 = 0;      // held after voicing stops
    private float voiceConf = 0;    // smoothed 0..1
    private float tailVoice = 0;    // decaying hold of voiceConf
    private int recentVoice = 0;    // frames since voiced (countdown)
    private int voicedFrames = 0;   // consecutive confident frames
    private double lastFormantShare = 0;

    private DspSeparationCore() {
        for (int i = 0; i < N; i++) {
            window[i] = (float) (0.5 - 0.5 * Math.cos(2 * Math.PI * i / N));
            rev[i] = Integer.reverse(i) >>> (32 - 11); // log2(2048)=11
        }
        for (int i = 0; i < N / 2; i++) {
            double a = -2 * Math.PI * i / N;
            twCos[i] = (float) Math.cos(a);
            twSin[i] = (float) Math.sin(a);
        }
        for (int k = 0; k < BINS; k++) {
            double f = k * BIN_HZ;
            bandWeight[k] = (float) bandWeight(f);
            sibWeight[k] = (float) (smoothstep(f, 2600, 4200)
                    * (1 - smoothstep(f, 8500, 12000)));
        }
    }

    private static double bandWeight(double f) {
        if (f < 65) return 0;
        if (f < 140) return 0.55 * smoothstep(f, 65, 140);
        if (f < 300) return 0.55 + 0.45 * smoothstep(f, 140, 300);
        if (f < 3400) return 1;
        if (f < 8000) return 1 - 0.25 * smoothstep(f, 3400, 8000);
        if (f < 12000) return 0.75 - 0.5 * smoothstep(f, 8000, 12000);
        return 0.15;
    }

    private static double smoothstep(double x, double lo, double hi) {
        double t = (x - lo) / (hi - lo);
        if (t <= 0) return 0;
        if (t >= 1) return 1;
        return t * t * (3 - 2 * t);
    }

    /** Iterative radix-2 FFT in place; inverse scales by 1/N. */
    private void fft(float[] re, float[] im, boolean inverse) {
        for (int i = 0; i < N; i++) {
            int j = rev[i];
            if (j > i) {
                float t = re[i]; re[i] = re[j]; re[j] = t;
                t = im[i]; im[i] = im[j]; im[j] = t;
            }
        }
        for (int size = 2; size <= N; size <<= 1) {
            int half = size >> 1;
            int step = N / size;
            for (int base = 0; base < N; base += size) {
                for (int k = 0; k < half; k++) {
                    float wr = twCos[k * step];
                    float wi = inverse ? -twSin[k * step] : twSin[k * step];
                    int a = base + k;
                    int b = a + half;
                    float br = re[b] * wr - im[b] * wi;
                    float bi = re[b] * wi + im[b] * wr;
                    re[b] = re[a] - br;
                    im[b] = im[a] - bi;
                    re[a] += br;
                    im[a] += bi;
                }
            }
        }
        if (inverse) {
            float s = 1f / N;
            for (int i = 0; i < N; i++) { re[i] *= s; im[i] *= s; }
        }
    }

    /** Load one windowed frame of (L+R)/2 into reL and (L-R)/2
     *  into reR (stats pass), or L into reL and R into reR. */
    private void loadFrame(float[][] mix, int start, boolean midSide) {
        int len = mix[0].length;
        Arrays.fill(imL, 0);
        Arrays.fill(imR, 0);
        for (int i = 0; i < N; i++) {
            int idx = start + i;
            float l = (idx >= 0 && idx < len) ? mix[0][idx] : 0;
            float r = (idx >= 0 && idx < len) ? mix[1][idx] : 0;
            if (midSide) {
                reL[i] = 0.5f * (l + r) * window[i];
                reR[i] = 0.5f * (l - r) * window[i];
            } else {
                reL[i] = l * window[i];
                reR[i] = r * window[i];
            }
        }
    }

    /**
     * First pass: per-bin magnitude histograms (mid and side),
     * low percentile -> instrument floor seed. Hop 1024, so this
     * costs about a quarter of the main pass.
     */
    private void seedFloors(float[][] mix, Listener listener)
            throws IOException {
        final int buckets = 64;
        int[][] histMid = new int[BINS][buckets];
        int[][] histSide = new int[BINS][buckets];
        int len = mix[0].length;
        int frames = 0;
        for (int start = 0; start < len; start += 1024) {
            if ((frames & 63) == 0) {
                checkCancel(listener);
                if (listener != null && len > 0) {
                    listener.onProgress(
                            Math.min(8, 8 * start / Math.max(1, len)));
                }
            }
            loadFrame(mix, start, true);
            fft(reL, imL, false);
            fft(reR, imR, false);
            for (int k = 0; k < BINS; k++) {
                histMid[k][bucket(mag(reL[k], imL[k]))]++;
                histSide[k][bucket(mag(reR[k], imR[k]))]++;
            }
            frames++;
        }
        if (frames == 0) frames = 1;
        // 35th percentile: where the bin sits when the singer is
        // off it, without chasing silence between tracks/sections.
        int target = Math.max(1, (int) (frames * 0.35));
        for (int k = 0; k < BINS; k++) {
            floorMid[k] = Math.max(0.02f,
                    1.15f * percentile(histMid[k], target));
            floorSide[k] = Math.max(0.02f,
                    1.15f * percentile(histSide[k], target));
        }
    }

    private static float mag(float re, float im) {
        return (float) Math.sqrt(re * re + im * im);
    }

    // FFT magnitude of a full-scale sine peaks near N/4 = 512;
    // histogram spans 1e-4 .. ~2000 in log10.
    private static int bucket(float m) {
        double v = (Math.log10(m + 1e-6) + 4) / 7.3 * 63;
        int b = (int) v;
        return b < 0 ? 0 : Math.min(63, b);
    }

    private static float percentile(int[] hist, int target) {
        int cum = 0;
        for (int b = 0; b < hist.length; b++) {
            cum += hist[b];
            if (cum >= target) {
                return (float) Math.pow(10, b / 63.0 * 7.3 - 4);
            }
        }
        return 2000f;
    }

    private void runMainPass(float[][] mix, float[][] vocal,
                             Listener listener) throws IOException {
        int len = mix[0].length;
        int totalFrames = Math.max(1, (len + N) / HOP);
        int frame = 0;
        // Frames start before sample 0 so the Hann WOLA envelope
        // is the constant 1.5 right from the first sample.
        for (int start = -N + HOP; start < len; start += HOP, frame++) {
            if ((frame & 31) == 0) {
                checkCancel(listener);
                if (listener != null) {
                    listener.onProgress(8 + Math.min(89,
                            89 * frame / totalFrames));
                }
            }
            loadFrame(mix, start, false);
            fft(reL, imL, false);
            fft(reR, imR, false);

            // Mid/side magnitudes + centre dominance per bin.
            for (int k = 0; k < BINS; k++) {
                float mr = 0.5f * (reL[k] + reR[k]);
                float mi = 0.5f * (imL[k] + imR[k]);
                float sr = 0.5f * (reL[k] - reR[k]);
                float si = 0.5f * (imL[k] - imR[k]);
                float mp = mr * mr + mi * mi;
                float sp = sr * sr + si * si;
                magMid[k] = (float) Math.sqrt(mp);
                magSide[k] = (float) Math.sqrt(sp);
                centre[k] = mp / (mp + sp + 1e-9f);
            }

            updateVoice(frame);
            computeGains();

            // Apply mask to both channels, inverse FFT, window,
            // overlap-add into the vocal stem.
            for (int k = 0; k < BINS; k++) {
                float g = maskPrev[k];
                reL[k] *= g; imL[k] *= g;
                reR[k] *= g; imR[k] *= g;
            }
            // Mirror bins for a real inverse transform.
            for (int k = 1; k < N / 2; k++) {
                float g = maskPrev[k];
                reL[N - k] *= g; imL[N - k] *= g;
                reR[N - k] *= g; imR[N - k] *= g;
            }
            fft(reL, imL, true);
            fft(reR, imR, true);
            float scale = 1f / 1.5f; // Hann^2 WOLA at hop N/4
            for (int i = 0; i < N; i++) {
                int idx = start + i;
                if (idx < 0 || idx >= len) continue;
                float w = window[i] * scale;
                vocal[0][idx] += reL[i] * w;
                vocal[1][idx] += reR[i] * w;
            }
            System.arraycopy(magMid, 0, prevMagMid, 0, BINS);
        }
    }

    /**
     * Track the singer's F0 from the floor-excess spectrum.
     * Excess is centre-weighted (lead vocal is usually centred)
     * with a smaller side contribution so a stereo echo tail can
     * keep the track alive after the dry voice stops.
     */
    private void updateVoice(int frame) {
        double totalExcess = 0;
        double bandMag = 0, formantExcess = 0;
        for (int k = 0; k < BINS; k++) {
            double f = k * BIN_HZ;
            if (f < 65 || f > 7500) { excess[k] = 0; continue; }
            float eMid = Math.max(0, magMid[k] - 0.9f * floorMid[k]);
            float eSide = Math.max(0, magSide[k] - 0.9f * floorSide[k]);
            excess[k] = eMid * (0.35f + 0.65f * centre[k])
                    + 0.35f * eSide;
            if (f >= 90 && f <= 6000) {
                totalExcess += excess[k];
                bandMag += magMid[k];
                if (f >= 300 && f <= 3400) formantExcess += excess[k];
            }
        }

        // Harmonic-sum score over semitone candidates 73-587 Hz.
        double bestScore = 0;
        double bestF0 = 0;
        for (int midi = 38; midi <= 74; midi++) {
            double cand = 440.0 * Math.pow(2, (midi - 69) / 12.0);
            double score = 0, wSum = 0;
            for (int n = 1; n <= 16; n++) {
                double f = n * cand;
                if (f > 7500) break;
                // Formant-ish weighting: favour harmonics landing
                // in 300-3400 Hz, taper the fundamental a little
                // (bass instruments live there too).
                double w = 1.0 / Math.sqrt(n);
                if (f < 250) w *= 0.55;
                else if (f > 3400) w *= 0.6;
                score += w * sampleExcess(f);
                wSum += w;
            }
            score /= Math.max(1e-9, wSum);
            // Mild prior for typical singing range.
            score *= 0.75 + 0.25 * smoothstep(cand, 70, 130)
                    * (1 - 0.5 * smoothstep(cand, 420, 600));
            // Continuity: prefer staying near the tracked pitch.
            if (f0 > 0) {
                double cents = Math.abs(1200 * Math.log(cand / f0)
                        / Math.log(2));
                score *= 1 + 0.30 * Math.exp(-(cents / 120)
                        * (cents / 120));
            }
            if (score > bestScore) { bestScore = score; bestF0 = cand; }
        }

        // Voicing confidence: share of excess energy on the comb,
        // gated by absolute excess level so quiet sections and
        // accompaniment-only frames do not invent a voice.
        buildHarmonicComb(bestF0);
        double harmExcess = 0;
        for (int k = 0; k < BINS; k++) {
            double f = k * BIN_HZ;
            if (f >= 90 && f <= 6000) harmExcess += excess[k] * harm[k];
        }
        double ratio = totalExcess > 1e-6
                ? harmExcess / totalExcess : 0;
        double levelGate = smoothstep(totalExcess, 10, 60);
        double formantShare = totalExcess > 1e-6
                ? formantExcess / totalExcess : 0;
        lastFormantShare = formantShare;
        float rawConf = (float) (smoothstep(ratio, 0.38, 0.70)
                * levelGate
                * (0.55 + 0.45 * smoothstep(formantShare, 0.50, 0.75)));
        // Fast attack, slower release.
        voiceConf += (rawConf > voiceConf ? 0.55f : 0.14f)
                * (rawConf - voiceConf);

        if (voiceConf > 0.50f) voicedFrames++; else voicedFrames = 0;
        if (voiceConf > 0.30f && bestF0 > 0) {
            if (f0 > 0 && Math.abs(bestF0 / f0 - 1) < 0.06) {
                f0 = 0.55 * f0 + 0.45 * bestF0; // vibrato smoothing
            } else {
                f0 = bestF0;
            }
            // Echo tail / sibilance grace only after sustained
            // voicing, so one accompaniment attack that briefly
            // looks harmonic does not arm suppression for seconds.
            // Formant-share gate: after the dry voice stops the
            // accompaniment can briefly look harmonic at a
            // different pitch; do not let it overwrite the tail
            // pitch the echo is still singing at.
            if (voicedFrames > 22 && lastFormantShare > 0.60) {
                tailF0 = f0;
                tailVoice = Math.max(tailVoice, voiceConf);
                recentVoice = 42; // ~0.5 s of grace
            }
        } else {
            tailVoice *= 0.990f; // ~0.8 s half-life echo hold
            if (recentVoice > 0) recentVoice--;
        }
        // Comb for the pitch we actually mask with: live voice if
        // confident, otherwise the decaying tail pitch (echo).
        double maskF0 = voiceConf >= tailVoice * 0.9 ? f0 : tailF0;
        if (maskF0 != bestF0) buildHarmonicComb(maskF0);

        if (debug && frame % 86 == 0) {
            System.out.printf(
                    "t=%.1fs f0=%.0f conf=%.2f tail=%.2f excess=%.0f ratio=%.2f exMag=%.2f form=%.2f%n",
                    frame * HOP / (double) SR, maskF0, voiceConf,
                    tailVoice, totalExcess, ratio,
                    totalExcess / Math.max(1e-6, bandMag),
                    formantExcess / Math.max(1e-6, totalExcess));
        }
    }

    private float sampleExcess(double freq) {
        double pos = freq / BIN_HZ;
        int k = (int) pos;
        if (k < 1 || k >= BINS - 1) return 0;
        float frac = (float) (pos - k);
        return excess[k] * (1 - frac) + excess[k + 1] * frac;
    }

    /** harm[k] = closeness of bin k to a harmonic of f0Hz. */
    private void buildHarmonicComb(double f0Hz) {
        Arrays.fill(harm, 0);
        if (f0Hz <= 0) return;
        for (int n = 1; n <= 40; n++) {
            double f = n * f0Hz;
            if (f > 11000) break;
            double kc = f / BIN_HZ;
            // Tolerance ~55 cents (vibrato + bin width), min ~1 bin.
            double sigma = Math.max(1.25, kc * 0.034);
            int lo = Math.max(0, (int) Math.floor(kc - 3 * sigma));
            int hi = Math.min(BINS - 1, (int) Math.ceil(kc + 3 * sigma));
            for (int k = lo; k <= hi; k++) {
                double d = (k - kc) / sigma;
                float v = (float) Math.exp(-0.5 * d * d);
                if (v > harm[k]) harm[k] = v;
            }
        }
    }

    /** Per-bin vocal mask target, smoothed into maskPrev. */
    private void computeGains() {
        // Percussion guard: broadband upward flux with no voice.
        double fluxNum = 0, fluxDen = 0;
        for (int k = 3; k < 320; k++) {
            fluxNum += Math.max(0, magMid[k] - prevMagMid[k]);
            fluxDen += magMid[k];
        }
        double flux = fluxDen > 1e-6 ? fluxNum / fluxDen : 0;
        boolean percussive = flux > 0.55 && voiceConf < 0.45f
                && tailVoice < 0.45f;

        float harmConf = Math.max(voiceConf, tailVoice * 0.9f);
        float sibGate = Math.min(1f, recentVoice / 18f);

        for (int k = 0; k < BINS; k++) {
            float mm = magMid[k], ms = magSide[k];
            float fm = floorMid[k], fs = floorSide[k];
            double centreScore = smoothstep(centre[k], 0.58, 0.90);
            double excessMid = smoothstep(
                    Math.log(mm / (fm + 0.02f)) / Math.log(2), 0.1, 1.1);
            double excessSide = smoothstep(
                    Math.log(ms / (fs + 0.02f)) / Math.log(2), 0.1, 1.1);
            double harmEff = harm[k] * harmConf;
            double band = bandWeight[k];

            // Main cue combination.
            double p = band * (0.10 + 0.90 * harmEff)
                    * (0.40 + 0.60 * centreScore)
                    * (0.30 + 0.70 * excessMid);
            // Held note: harmonic + centred + voiced keeps the
            // mask even once the floor starts catching up.
            double pSustain = band * harmEff * centreScore * 0.92
                    * (0.35 + 0.65 * excessMid);
            if (pSustain > p) p = pSustain;
            // Echo/reverb: harmonic energy above floor in mid OR
            // side (stereo repeats), boosted by the per-bin tail
            // state, no centre requirement.
            double pEcho = band * harmEff
                    * Math.max(excessSide, 0.8 * excessMid)
                    * (0.55 + 0.45 * tail[k]) * 0.99;
            if (pEcho > p) p = pEcho;
            // Sibilance/fricatives near voiced frames.
            double pSib = sibWeight[k] * centreScore * excessMid
                    * sibGate * 0.90;
            if (pSib > p) p = pSib;
            if (percussive && k * BIN_HZ < 3500) p *= 0.35;

            // Wiener-style gain from excess power over floor power.
            double pvMid = Math.max(0, (double) mm * mm
                    - 0.5625 * fm * fm);
            double wMid = pvMid / (pvMid + (double) fm * fm + 4e-4);
            double pvSide = Math.max(0, (double) ms * ms
                    - 0.5625 * fs * fs);
            double wSide = pvSide / (pvSide + (double) fs * fs + 4e-4);
            double w = Math.max(wMid, wSide * (0.35 + 0.65 * harmEff));
            double g = p * Math.pow(w, 0.6);
            // Strong evidence: do not let a floor overestimate
            // hold the mask back.
            if (p > 0.85 && Math.max(excessMid, excessSide) > 0.65) {
                g = Math.max(g, 0.92 * p);
            }
            if (pSustain > 0.7) g = Math.max(g, 0.78 * pSustain);
            // Echo tail: harmonic + above floor in either channel
            // is enough; do not let the side floor estimate (which
            // includes stereo accompaniment) veto suppression.
            if (pEcho > 0.55) g = Math.max(g, 0.85 * pEcho);
            // Absolute gate: leave near-silence alone.
            g *= smoothstep(Math.log10(mm + ms + 1e-6), -0.7, 0.3);
            gain[k] = (float) Math.min(0.98, g);

            // Adapt floors for the next frame: fast down, slow up,
            // slowest on bins masked as vocal.
            floorMid[k] = adaptFloor(fm, mm, gain[k]);
            floorSide[k] = adaptFloor(fs, ms, gain[k]);
            // Tail state for echo suppression.
            if (gain[k] > 0.55f) {
                tail[k] = Math.max(tail[k] * 0.995f, gain[k]);
            } else {
                tail[k] *= 0.990f;
            }
        }

        // Frequency dilation, not averaging: a Hann-windowed
        // harmonic spreads over +-2 bins, and averaging would
        // dilute the mask exactly at its peak. Dilating keeps
        // the peak and covers the leakage bins. Then temporal
        // smoothing: fast attack so onsets are caught, slower
        // release so the mask does not chatter between syllables.
        System.arraycopy(gain, 0, dilated, 0, BINS);
        for (int k = 0; k < BINS; k++) {
            float raw = gain[k];
            float smoothed = raw;
            if (k > 0) smoothed = Math.max(smoothed, 0.86f * gain[k - 1]);
            if (k + 1 < BINS) smoothed = Math.max(smoothed, 0.86f * gain[k + 1]);
            if (k > 1) smoothed = Math.max(smoothed, 0.58f * gain[k - 2]);
            if (k + 2 < BINS) smoothed = Math.max(smoothed, 0.58f * gain[k + 2]);
            dilated[k] = smoothed;
        }
        for (int k = 0; k < BINS; k++) {
            float smoothed = dilated[k];
            float cur = maskPrev[k];
            float alpha = smoothed > cur ? 0.55f : 0.16f;
            maskPrev[k] = cur + alpha * (smoothed - cur);
        }
    }

    private static float adaptFloor(float floor, float mag, float gain) {
        if (mag < floor) {
            return floor + 0.22f * (mag - floor);
        }
        float up = gain > 0.55f ? 0.0003f : 0.0012f;
        return Math.max(0.02f, floor + up * (mag - floor));
    }

    private static void checkCancel(Listener listener)
            throws IOException {
        if (listener != null && listener.isCancelled()) {
            throw new IOException("cancelled");
        }
    }
}
