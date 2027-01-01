package org.glavo.oruto.media.tests;

import java.lang.foreign.MemorySegment;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.media.MediaPlayer;
import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneCompositionCapability;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies planar YUV publication skips CPU RGBA conversion when YUV planes are advertised
/// and automatically falls back to RGBA otherwise.
@NotNullByDefault
class MediaPlanarYUVDeliveryTest {
    /// Creates a minimal 4x4 NV12 planar YUV buffer.
    private static PlaneBufferHandle.PlanarYUVBuffer nv12() {
        return new PlaneBufferHandle.PlanarYUVBuffer(
                4, 4, PlanePixelFormat.NV12,
                MemorySegment.ofArray(new byte[16]), 4,
                MemorySegment.ofArray(new byte[8]), 4,
                PlaneBufferHandle.ColorMatrix.BT709,
                PlaneBufferHandle.ColorRange.LIMITED);
    }

    /// Creates a minimal 4x4 RGBA fallback frame.
    private static ExternalPixelFrame rgbaFrame(long rev) {
        return new ExternalPixelFrame(rev, 4, 4, 16, GPUTextureFormat.RGBA8_UNORM, true,
                MemorySegment.ofArray(new byte[64]), List.of());
    }

    /// Skips RGBA conversion while YUV plane support is active, and falls back lazily or eagerly otherwise.
    @Test
    void skipsRGBAFallbackWhenYUVPlaneSupported() {
        var yuvCaps = new PlaneCapabilities(
                Set.of(PlaneRole.PRIMARY, PlaneRole.UNDERLAY),
                Set.of(PlanePixelFormat.XRGB8888, PlanePixelFormat.NV12),
                1, 0, true, false, true, false, false, 0.25f, 4.0f);
        var yuvCap = new PlaneCompositionCapability() {
            @Override public PlaneCapabilities capabilities() { return yuvCaps; }
            @Override public boolean validateAssignment(@Unmodifiable List<PlaneLayerSpec> planes) { return true; }
            @Override public boolean commitPlanes(@Unmodifiable List<PlaneLayerSpec> planes) { return true; }
            @Override public void clearAuxPlanes() {}
        };

        var conversions = new AtomicInteger();
        try (var player = MediaPlayer.create(Runnable::run)) {
            player.configurePlaneCapabilities(yuvCap);
            assertTrue(player.prefersPlanarYUVOutput());

            long rev1 = player.publishPlanarYUVFrame(nv12(), () -> {
                conversions.incrementAndGet();
                return rgbaFrame(1L);
            });
            assertTrue(rev1 > 0L);
            assertNotNull(player.surfaceChannel().planarYUVFrame());
            assertEquals(0, conversions.get());

            // Lazy fallback executes only when a non-YUV consumer reads pixelFrame().
            assertNotNull(player.surfaceChannel().pixelFrame());
            assertEquals(1, conversions.get());

            // Disabling plane capabilities triggers eager RGBA delivery.
            player.configurePlaneCapabilities(null);
            assertFalse(player.prefersPlanarYUVOutput());
            long rev2 = player.publishPlanarYUVFrame(nv12(), () -> {
                conversions.incrementAndGet();
                return rgbaFrame(2L);
            });
            assertTrue(rev2 > rev1);
            assertNull(player.surfaceChannel().planarYUVFrame());
            assertEquals(2, conversions.get());
        }
    }
}
