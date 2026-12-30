package org.glavo.oruto.image.jpeg.internal;

import org.jetbrains.annotations.NotNullByDefault;

/// Separable 2D DCT and multi-scale IDCT (1/1, 1/2, 1/4, and 1/8 DC-only) for fast thumbnail decoding.
@NotNullByDefault
public final class JPEGIDCT {
    /// Precomputed 8×8 DCT cosine matrix {@code C[u][x] = alpha(u) * cos((2x+1)*u*pi/16)}.
    private static final double[][] COS = new double[8][8];
    /// Precomputed transpose of {@link #COS} for fast IDCT inner loops.
    private static final double[][] COS_T = new double[8][8];

    static {
        double invSqrt2 = 1.0 / Math.sqrt(2.0);
        for (int u = 0; u < 8; u++) {
            double alpha = (u == 0 ? invSqrt2 : 1.0) * 0.5;
            for (int x = 0; x < 8; x++) {
                double v = alpha * Math.cos(((2 * x + 1) * u * Math.PI) / 16.0);
                COS[u][x] = v;
                COS_T[x][u] = v;
            }
        }
    }

    /// Static transforms only.
    private JPEGIDCT() {}

    /// Forward 8×8 DCT writing unquantized floating-point coefficients into {@code out}.
    public static void forward8x8(double[] in, double[] out) {
        double[] tmp = new double[64];
        for (int y = 0; y < 8; y++) {
            int row = y * 8;
            for (int u = 0; u < 8; u++) {
                double sum = 0.0;
                double[] cu = COS[u];
                for (int x = 0; x < 8; x++) {
                    sum += in[row + x] * cu[x];
                }
                tmp[row + u] = sum;
            }
        }
        for (int u = 0; u < 8; u++) {
            for (int v = 0; v < 8; v++) {
                double sum = 0.0;
                double[] cv = COS[v];
                for (int y = 0; y < 8; y++) {
                    sum += tmp[y * 8 + u] * cv[y];
                }
                out[v * 8 + u] = sum;
            }
        }
    }

    /// Dequantizes and performs an inverse DCT into {@code out} with output block edge {@code outSize} (1, 2, 4, or 8).
    public static void inverseScaled(int[] coeffZigzag, int[] quantNatural, int outSize, int[] out, double[] tmp) {
        if (outSize == 1) {
            // Scale 1/8: DC-only fast path.
            double dc = coeffZigzag[0] * quantNatural[0] * 0.125;
            out[0] = clampByte(dc + 128.0);
            return;
        }
        // Build dequantized natural-order 8x8 block using only the lowest outSize x outSize frequencies.
        double[] block = new double[64];
        for (int zz = 0; zz < 64; zz++) {
            int val = coeffZigzag[zz];
            if (val == 0) continue;
            int nat = JPEGConstants.ZIGZAG[zz];
            int u = nat & 7;
            int v = nat >>> 3;
            if (u < outSize && v < outSize) {
                block[nat] = val * quantNatural[nat];
            }
        }
        if (outSize == 8) {
            inverse8x8(block, out, tmp);
            return;
        }
        // Reduced-scale separable IDCT sampling uniformly across the 8x8 spatial extent.
        int step = 8 / outSize;
        double scale = outSize == 4 ? 1.0 : outSize == 2 ? 1.0 : 1.0;
        for (int v = 0; v < outSize; v++) {
            int row = v * 8;
            for (int ox = 0; ox < outSize; ox++) {
                int x = ox * step + (step >> 1);
                double sum = 0.0;
                double[] cx = COS_T[x];
                for (int u = 0; u < outSize; u++) {
                    sum += block[row + u] * cx[u];
                }
                tmp[v * 8 + ox] = sum;
            }
        }
        for (int oy = 0; oy < outSize; oy++) {
            int y = oy * step + (step >> 1);
            double[] cy = COS_T[y];
            for (int ox = 0; ox < outSize; ox++) {
                double sum = 0.0;
                for (int v = 0; v < outSize; v++) {
                    sum += tmp[v * 8 + ox] * cy[v];
                }
                out[oy * outSize + ox] = clampByte(sum * scale + 128.0);
            }
        }
    }

    /// Full 8×8 separable inverse DCT writing clamped unsigned byte samples {@code 0..255} into {@code out}.
    private static void inverse8x8(double[] block, int[] out, double[] tmp) {
        for (int v = 0; v < 8; v++) {
            int row = v * 8;
            for (int x = 0; x < 8; x++) {
                double sum = 0.0;
                double[] cx = COS_T[x];
                for (int u = 0; u < 8; u++) {
                    sum += block[row + u] * cx[u];
                }
                tmp[row + x] = sum;
            }
        }
        for (int y = 0; y < 8; y++) {
            double[] cy = COS_T[y];
            int outRow = y * 8;
            for (int x = 0; x < 8; x++) {
                double sum = 0.0;
                for (int v = 0; v < 8; v++) {
                    sum += tmp[v * 8 + x] * cy[v];
                }
                out[outRow + x] = clampByte(sum + 128.0);
            }
        }
    }

    /// Rounds and clamps a reconstructed sample into {@code [0, 255]}.
    private static int clampByte(double value) {
        int r = (int) Math.round(value);
        return r < 0 ? 0 : Math.min(255, r);
    }
}
