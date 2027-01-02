package org.glavo.oruto.render.cpu.simd.tests;

import java.lang.foreign.MemorySegment;
import java.util.Random;
import org.glavo.oruto.render.cpu.internal.kernel.TileKernels;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@code VectorSIMDTileKernelProvider} is discovered via {@link java.util.ServiceLoader},
/// matches the scalar reference within {@code <= 1 LSB} ({@code <= 1e-4f} linear float),
/// and respects the {@code -Doruto.cpu.simd=false} runtime kill switch.
@NotNullByDefault
final class TileKernelsSIMDParityTest {
    /// Verifies ServiceLoader discovery and the runtime kill switch.
    @Test
    void serviceDiscoveryAndKillSwitch() {
        String prev = System.getProperty("oruto.cpu.simd");
        try {
            System.clearProperty("oruto.cpu.simd");
            assertNotNull(TileKernels.accelerated(), "VectorSIMDTileKernelProvider must be discovered via ServiceLoader");
            assertEquals("vector-simd", TileKernels.activeProviderName());
            assertTrue(TileKernels.isSIMDActive());

            System.setProperty("oruto.cpu.simd", "false");
            assertFalse(TileKernels.isSIMDActive());
            assertEquals("scalar", TileKernels.activeProviderName());
            assertSame(TileKernels.scalar(), TileKernels.active());
        } finally {
            if (prev == null) System.clearProperty("oruto.cpu.simd");
            else System.setProperty("oruto.cpu.simd", prev);
        }
    }

    /// Verifies planar tint and masked source-over match within {@code <= 1e-4f}.
    @Test
    void planarTintAndOverAlphaParity() {
        var scalar = TileKernels.scalar();
        var simd = TileKernels.accelerated();
        assertNotNull(simd);
        var rng = new Random(207_01);
        float[] dstScalar = new float[4096];
        float[] dstSimd = new float[4096];
        float[] cov = new float[1024];
        for (int p = 0; p < 1024; p++) {
            float a = p == 0 ? 0f : p == 1 ? 1f : rng.nextFloat();
            dstScalar[p] = dstSimd[p] = rng.nextFloat() * a;
            dstScalar[p + 1024] = dstSimd[p + 1024] = rng.nextFloat() * a;
            dstScalar[p + 2048] = dstSimd[p + 2048] = rng.nextFloat() * a;
            dstScalar[p + 3072] = dstSimd[p + 3072] = a;
            cov[p] = p % 17 == 0 ? 0f : p % 13 == 0 ? 1f : rng.nextFloat();
        }
        scalar.tintPlanarTile(dstScalar, 0.18f, 0.42f, 0.31f, 0.55f);
        simd.tintPlanarTile(dstSimd, 0.18f, 0.42f, 0.31f, 0.55f);
        assertFloatArrayClose(dstScalar, dstSimd, 1e-4f, "tintPlanarTile");

        scalar.overPlanarAlpha(dstScalar, cov, 0.6f, 0.15f, 0.25f, 0.8f);
        simd.overPlanarAlpha(dstSimd, cov, 0.6f, 0.15f, 0.25f, 0.8f);
        assertFloatArrayClose(dstScalar, dstSimd, 1e-4f, "overPlanarAlpha");
    }

    /// Verifies downsample2xRGBA and separableBlurRowRGBA across non-multiple widths and odd heights.
    @Test
    void blurPyramidKernelsMatchScalarAcrossNonMultipleSizes() {
        var scalar = TileKernels.scalar();
        var simd = TileKernels.accelerated();
        assertNotNull(simd);
        var rng = new Random(207_02);
        int[][] sizes = {{1, 1}, {3, 2}, {5, 5}, {17, 13}, {33, 31}, {65, 49}};
        float[] weights = {0.06136f, 0.24477f, 0.38774f, 0.24477f, 0.06136f};
        for (int[] size : sizes) {
            int w = size[0];
            int h = size[1];
            float[] src = new float[w * h * 4];
            for (int i = 0; i < src.length; i++) src[i] = rng.nextFloat();

            int dstLen = ((w + 1) >>> 1) * ((h + 1) >>> 1) * 4;
            float[] dScalar = new float[dstLen];
            float[] dSimd = new float[dstLen];
            scalar.downsample2xRGBA(src, w, h, dScalar);
            simd.downsample2xRGBA(src, w, h, dSimd);
            assertFloatArrayClose(dScalar, dSimd, 1e-4f, "downsample2xRGBA " + w + "x" + h);

            float[] rScalar = new float[w * 4];
            float[] rSimd = new float[w * 4];
            scalar.separableBlurRowRGBA(src, w, 0, 2, weights, rScalar, 0);
            simd.separableBlurRowRGBA(src, w, 0, 2, weights, rSimd, 0);
            assertFloatArrayClose(rScalar, rSimd, 1e-4f, "separableBlurRowRGBA " + w);

            float[] accScalar = new float[w * 4];
            float[] accSimd = new float[w * 4];
            scalar.separableBlurRowAccumRGBA(src, 0, w * 4, 0.37f, accScalar, 0);
            simd.separableBlurRowAccumRGBA(src, 0, w * 4, 0.37f, accSimd, 0);
            assertFloatArrayClose(accScalar, accSimd, 1e-4f, "separableBlurRowAccumRGBA " + w);
        }
    }

    /// Verifies RGBA and BGRA linear-to-sRGB8 packing within {@code <= 1 LSB} including alpha extremes and additive excess.
    @Test
    void packLinearTileToSRGB8ParityForRGBAAndBGRA() {
        var scalar = TileKernels.scalar();
        var simd = TileKernels.accelerated();
        assertNotNull(simd);
        var rng = new Random(207_03);
        float[] tile = new float[4096];
        for (int p = 0; p < 1024; p++) {
            float alpha = switch (p % 16) {
                case 0 -> 0f;
                case 1 -> 1f;
                case 2 -> 0.0005f;
                case 3 -> 0.9995f;
                default -> rng.nextFloat();
            };
            float r = (p % 19 == 0) ? alpha + rng.nextFloat() * 0.5f : rng.nextFloat() * alpha;
            float g = (p % 23 == 0) ? -0.1f : rng.nextFloat() * Math.max(alpha, 0.01f);
            float b = (p % 29 == 0) ? 1.4f : rng.nextFloat() * Math.max(alpha, 0.01f);
            tile[p] = r;
            tile[p + 1024] = g;
            tile[p + 2048] = b;
            tile[p + 3072] = alpha;
        }
        int stride = 35 * 4;
        for (boolean bgra : new boolean[]{false, true}) {
            byte[] outScalar = new byte[stride * 32];
            byte[] outSimd = new byte[stride * 32];
            scalar.packLinearTileToSRGB8(tile, MemorySegment.ofArray(outScalar), 0, stride, bgra);
            simd.packLinearTileToSRGB8(tile, MemorySegment.ofArray(outSimd), 0, stride, bgra);
            for (int y = 0; y < 32; y++) {
                for (int x = 0; x < 32 * 4; x++) {
                    int idx = y * stride + x;
                    int diff = Math.abs((outScalar[idx] & 255) - (outSimd[idx] & 255));
                    assertTrue(diff <= 1, "bgra=" + bgra + " diff=" + diff + " at (" + x + "," + y + ")"
                            + " scalar=" + (outScalar[idx] & 255) + " simd=" + (outSimd[idx] & 255));
                }
            }
        }
    }

    /// Asserts two float arrays agree element-by-element within {@code tolerance}.
    private static void assertFloatArrayClose(float[] expected, float[] actual, float tolerance, String label) {
        assertEquals(expected.length, actual.length, label + " length");
        for (int i = 0; i < expected.length; i++) {
            float diff = Math.abs(expected[i] - actual[i]);
            assertTrue(diff <= tolerance, label + " mismatch at " + i + ": expected="
                    + expected[i] + " actual=" + actual[i] + " diff=" + diff);
        }
    }
}
