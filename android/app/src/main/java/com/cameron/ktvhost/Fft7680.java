package com.cameron.ktvhost;

/**
 * FFT of length 7680 = 512 * 15 (the MDX-Net STFT size), via two-factor
 * Cooley-Tukey: 512-point radix-2 FFTs plus naive 15-point DFTs.
 * X[k1*15+k2] = sum_n2 W15^(n2*k2) * W7680^(n2*k1) *
 *               sum_n1 x[n1*15+n2] * W512^(n1*k1)
 * Inverse uses the conjugate sign and 1/N scaling.
 */
final class Fft7680 {
    static final int N = 7680;
    private static final int N1 = 512;
    private static final int N2 = 15;

    private final float[] tmpRe = new float[N1];
    private final float[] tmpIm = new float[N1];
    private final float[] midRe = new float[N];
    private final float[] midIm = new float[N];
    // Twiddles shared by every instance: a new Fft7680 is created
    // per thread per separation chunk, and recomputing 7,680
    // cos/sin values in every constructor was a large share of
    // separation time on the tablet.
    private static final float[] cos15 = new float[N2 * N2];
    private static final float[] sin15 = new float[N2 * N2];
    private static final float[] twCos = new float[N2 * N1];
    private static final float[] twSin = new float[N2 * N1];

    static {
        for (int k = 0; k < N2; k++) {
            for (int n = 0; n < N2; n++) {
                double a = -2.0 * Math.PI * k * n / N2;
                cos15[k * N2 + n] = (float) Math.cos(a);
                sin15[k * N2 + n] = (float) Math.sin(a);
            }
        }
        for (int n2 = 0; n2 < N2; n2++) {
            for (int k1 = 0; k1 < N1; k1++) {
                double a = -2.0 * Math.PI * n2 * k1 / N;
                twCos[n2 * N1 + k1] = (float) Math.cos(a);
                twSin[n2 * N1 + k1] = (float) Math.sin(a);
            }
        }
    }

    /** In-place transform of re/im (length N). */
    void transform(float[] re, float[] im, boolean inverse) {
        // Stage 1: for each n2, FFT512 over x[n1*N2 + n2], twiddle W_N^(n2*k1).
        for (int n2 = 0; n2 < N2; n2++) {
            for (int n1 = 0; n1 < N1; n1++) {
                tmpRe[n1] = re[n1 * N2 + n2];
                tmpIm[n1] = im[n1 * N2 + n2];
            }
            fft512(tmpRe, tmpIm, inverse);
            for (int k1 = 0; k1 < N1; k1++) {
                float c = twCos[n2 * N1 + k1];
                float s = inverse ? -twSin[n2 * N1 + k1]
                                  : twSin[n2 * N1 + k1];
                float xr = tmpRe[k1];
                float xi = tmpIm[k1];
                midRe[k1 * N2 + n2] = xr * c - xi * s;
                midIm[k1 * N2 + n2] = xr * s + xi * c;
            }
        }
        // Stage 2: for each k1, DFT15 over n2 -> X[k1*N2 + k2].
        for (int k1 = 0; k1 < N1; k1++) {
            for (int k2 = 0; k2 < N2; k2++) {
                float sr = 0f;
                float si = 0f;
                for (int n2 = 0; n2 < N2; n2++) {
                    float c = cos15[k2 * N2 + n2];
                    float s = inverse ? -sin15[k2 * N2 + n2]
                                      : sin15[k2 * N2 + n2];
                    float xr = midRe[k1 * N2 + n2];
                    float xi = midIm[k1 * N2 + n2];
                    sr += xr * c - xi * s;
                    si += xr * s + xi * c;
                }
                re[k2 * N1 + k1] = sr;
                im[k2 * N1 + k1] = si;
            }
        }
        if (inverse) {
            float scale = 1f / N;
            for (int i = 0; i < N; i++) {
                re[i] *= scale;
                im[i] *= scale;
            }
        }
    }

    private static void fft512(float[] re, float[] im, boolean inverse) {
        int n = N1;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) {
                j ^= bit;
            }
            j ^= bit;
            if (i < j) {
                float tr = re[i]; re[i] = re[j]; re[j] = tr;
                float ti = im[i]; im[i] = im[j]; im[j] = ti;
            }
        }
        float sign = inverse ? 1f : -1f;
        for (int len = 2; len <= n; len <<= 1) {
            double ang = sign * 2.0 * Math.PI / len;
            float wlenRe = (float) Math.cos(ang);
            float wlenIm = (float) Math.sin(ang);
            for (int i = 0; i < n; i += len) {
                float wRe = 1f;
                float wIm = 0f;
                for (int j = 0; j < len / 2; j++) {
                    int u = i + j;
                    int v = i + j + len / 2;
                    float vr = re[v] * wRe - im[v] * wIm;
                    float vi = re[v] * wIm + im[v] * wRe;
                    re[v] = re[u] - vr;
                    im[v] = im[u] - vi;
                    re[u] += vr;
                    im[u] += vi;
                    float nextRe = wRe * wlenRe - wIm * wlenIm;
                    wIm = wRe * wlenIm + wIm * wlenRe;
                    wRe = nextRe;
                }
            }
        }
    }
}
