package org.glavo.oruto.render.cpu.tests;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.render.cpu.internal.kernel.TileKernels;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies built-in scalar kernel behavior and the {@code -Doruto.cpu.simd=false} runtime kill switch.
@NotNullByDefault
final class TileKernelsSIMDParityTest {
    /// Confirms the core module operates cleanly with scalar kernels and honors the kill switch.
    @Test
    void scalarFallbackAndKillSwitchWorkDeterministically() {
        String prev = System.getProperty("oruto.cpu.simd");
        try {
            System.setProperty("oruto.cpu.simd", "false");
            assertFalse(TileKernels.isSIMDEnabled());
            assertFalse(TileKernels.isSIMDActive());
            assertEquals("scalar", TileKernels.activeProviderName());
            assertSame(TileKernels.scalar(), TileKernels.active());

            var k = TileKernels.active();
            float[] tile = new float[4096];
            k.tintPlanarTile(tile, 0.25f, 0.5f, 0.75f, 0.5f);
            assertEquals(0.25f, tile[0], 1e-6f);
            assertEquals(0.5f, tile[1024], 1e-6f);
            assertEquals(0.75f, tile[2048], 1e-6f);
            assertEquals(0.5f, tile[3072], 1e-6f);

            float[] cov = new float[1024];
            cov[0] = 0f;
            cov[1] = 1f;
            k.overPlanarAlpha(tile, cov, 0.5f, 0f, 0f, 1f);
            assertEquals(0.25f, tile[0], 1e-6f);
            assertEquals(0.5f, tile[1], 1e-6f);

            float[] src = {
                    1f, 0f, 0f, 1f, 0f, 1f, 0f, 1f, 0f, 0f, 1f, 1f,
                    1f, 1f, 0f, 1f, 0f, 1f, 1f, 1f, 1f, 0f, 1f, 1f
            };
            float[] dst = new float[2 * 4];
            k.downsample2xRGBA(src, 3, 2, dst);
            assertEquals(0.5f, dst[0], 1e-6f);
            assertEquals(0.5f, dst[4], 1e-6f);

            byte[] out = new byte[32 * 32 * 4];
            k.packLinearTileToSRGB8(tile, MemorySegment.ofArray(out), 0, 32 * 4, false);
            assertEquals(128, out[3] & 255, 1);
        } finally {
            if (prev == null) System.clearProperty("oruto.cpu.simd");
            else System.setProperty("oruto.cpu.simd", prev);
        }
    }
}
