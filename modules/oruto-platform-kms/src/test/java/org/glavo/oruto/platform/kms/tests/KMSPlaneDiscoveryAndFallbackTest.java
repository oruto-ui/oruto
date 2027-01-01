package org.glavo.oruto.platform.kms.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.kms.internal.KMSPlaneComposition;
import org.glavo.oruto.platform.kms.internal.KMSPlaneDiscovery;
import org.glavo.oruto.platform.kms.internal.KMSPlaneDiscovery.Discovery;
import org.glavo.oruto.platform.kms.internal.KMSPlaneDiscovery.FBRetirementQueue;
import org.glavo.oruto.platform.kms.internal.KMSPlaneDiscovery.PlaneInfo;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for DRM plane property parsing, `IN_FORMATS` fourcc decoding,
/// atomic `TEST_ONLY` fallback to legacy scanout, and framebuffer retirement lifecycle.
@NotNullByDefault
class KMSPlaneDiscoveryAndFallbackTest {
    /// Decodes DRM plane `type`, `zpos`, and `rotation` property metadata cleanly.
    @Test
    void parsesPlaneRolesAndRotation() {
        assertEquals(PlaneRole.PRIMARY, KMSPlaneDiscovery.parsePlaneRole(KMSPlaneDiscovery.DRM_PLANE_TYPE_PRIMARY, 1, 1));
        assertEquals(PlaneRole.CURSOR, KMSPlaneDiscovery.parsePlaneRole(KMSPlaneDiscovery.DRM_PLANE_TYPE_CURSOR, 2, 1));
        assertEquals(PlaneRole.UNDERLAY, KMSPlaneDiscovery.parsePlaneRole(KMSPlaneDiscovery.DRM_PLANE_TYPE_OVERLAY, 0, 1));
        assertEquals(PlaneRole.OVERLAY, KMSPlaneDiscovery.parsePlaneRole(KMSPlaneDiscovery.DRM_PLANE_TYPE_OVERLAY, 2, 1));
        assertFalse(KMSPlaneDiscovery.parseRotation90Support(KMSPlaneDiscovery.DRM_ROTATE_0));
        assertTrue(KMSPlaneDiscovery.parseRotation90Support(KMSPlaneDiscovery.DRM_ROTATE_90));
        assertTrue(KMSPlaneDiscovery.parseRotation90Support(KMSPlaneDiscovery.DRM_ROTATE_270));
    }

    /// Decodes `NV12`, `P010`, `ARGB8888`, and `XRGB8888` from a synthetic `IN_FORMATS` blob.
    @Test
    void decodesInFormatsBlobAndRejectsTruncatedBlob() {
        try (var arena = Arena.ofConfined()) {
            var blob = KMSPlaneDiscovery.encodeInFormatsBlobForTest(arena, new int[]{
                    PlanePixelFormat.NV12.drmFourCC(),
                    PlanePixelFormat.P010.drmFourCC(),
                    PlanePixelFormat.ARGB8888.drmFourCC(),
                    PlanePixelFormat.XRGB8888.drmFourCC(),
                    0x31323334 // unknown fourcc ignored cleanly
            });
            var decoded = KMSPlaneDiscovery.parseInFormatsBlob(blob);
            assertEquals(Set.of(
                    PlanePixelFormat.NV12,
                    PlanePixelFormat.P010,
                    PlanePixelFormat.ARGB8888,
                    PlanePixelFormat.XRGB8888
            ), decoded);

            assertTrue(KMSPlaneDiscovery.parseInFormatsBlob(arena.allocate(8)).isEmpty());
        }
    }

    /// Atomic `TEST_ONLY` rejection sets fallback state cleanly and legacy discovery reports NONE capabilities.
    @Test
    void atomicTestOnlyRejectionAndFBRetirementLifecycle() {
        var underlay = new PlaneInfo(101, PlaneRole.UNDERLAY, 0, 1, false, true,
                Set.of(PlanePixelFormat.NV12, PlanePixelFormat.XRGB8888), Map.of());
        var primary = new PlaneInfo(100, PlaneRole.PRIMARY, 1, 1, false, false,
                Set.of(PlanePixelFormat.XRGB8888, PlanePixelFormat.ARGB8888), Map.of());
        var caps = KMSPlaneDiscovery.buildCapabilities(List.of(underlay, primary), 0, true);
        assertTrue(caps.supportsYUV());
        assertEquals(1, caps.maxUnderlays());
        assertEquals(PlaneCapabilities.NONE, KMSPlaneDiscovery.buildCapabilities(List.of(underlay, primary), 0, false));

        var discovery = new Discovery(true, true, List.of(underlay, primary), caps);
        var nextFb = new AtomicInteger(10);
        var acceptTestOnly = new AtomicBoolean(true);
        var removed = new ArrayList<Integer>();
        var driver = new KMSPlaneComposition.AtomicDriver() {
            @Override public int acquireFramebuffer(PlaneLayerSpec spec) {
                return nextFb.getAndIncrement();
            }
            @Override public boolean atomicCommit(@Unmodifiable List<PlaneLayerSpec> planes,
                                                  int[] fbIds, boolean testOnly, long serial) {
                return !testOnly || acceptTestOnly.get();
            }
            @Override public void removeFramebuffer(int fbId) {
                removed.add(fbId);
            }
        };

        var dma = new PlaneBufferHandle.DMABufHandle(
                640, 360, PlanePixelFormat.NV12,
                new int[]{3, 4}, new int[]{0, 0}, new int[]{640, 640}, 0L);
        var layer = new PlaneLayerSpec(7L, PlaneRole.UNDERLAY, new Rect(0, 0, 640, 360),
                new IntRect(0, 0, 640, 360), -1, 1f, SurfaceRotation.DEGREES_0,
                PlanePixelFormat.NV12, dma);

        try (var comp = new KMSPlaneComposition(discovery, driver)) {
            assertTrue(comp.validateAssignment(List.of(layer))); // acquires + frees temp fb 10
            assertEquals(List.of(10), removed);
            removed.clear();

            assertTrue(comp.commitPlanes(List.of(layer))); // acquires fb 11
            assertFalse(comp.fellBackToLegacy());
            assertEquals(0, comp.pendingRetirementCount());

            // Second frame replaces fb 11 with fb 12 -> fb 11 stays alive until flip serial 2 completes.
            assertTrue(comp.commitPlanes(List.of(layer)));
            assertEquals(1, comp.pendingRetirementCount());
            assertTrue(removed.isEmpty());

            comp.onFlipCompleted(1L);
            assertTrue(removed.isEmpty());

            comp.onFlipCompleted(2L);
            assertEquals(List.of(11), removed);
            assertEquals(0, comp.pendingRetirementCount());

            // Simulate driver rejecting TEST_ONLY -> falls back cleanly to legacy single-plane scanout.
            acceptTestOnly.set(false);
            assertFalse(comp.validateAssignment(List.of(layer)));
            assertTrue(comp.fellBackToLegacy());
        }
        assertTrue(removed.contains(12));

        // Standalone queue verification.
        var queue = new FBRetirementQueue();
        queue.schedule(50, 5L);
        assertTrue(queue.completeThrough(4L).isEmpty());
        assertEquals(List.of(50), queue.completeThrough(5L));
    }
}
