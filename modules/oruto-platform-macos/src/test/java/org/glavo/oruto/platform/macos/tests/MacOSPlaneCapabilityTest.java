package org.glavo.oruto.platform.macos.tests;

import java.util.List;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.macos.internal.MacOSPlaneComposition;
import org.glavo.oruto.platform.macos.internal.MacOSVersion;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Core Animation `CALayer`/`IOSurface` capability negotiation and OS X 10.10 fallback.
@NotNullByDefault
class MacOSPlaneCapabilityTest {
    /// OS X 10.10 / 10.11 and hosts without Core Animation report zero auxiliary planes.
    @Test
    void degradesSafelyOnOSX1010And1011() {
        assertEquals(PlaneCapabilities.NONE, MacOSPlaneComposition.capabilitiesFor(new MacOSVersion(10, 10, 5), true));
        assertEquals(PlaneCapabilities.NONE, MacOSPlaneComposition.capabilitiesFor(new MacOSVersion(10, 11, 6), true));
        assertEquals(PlaneCapabilities.NONE, MacOSPlaneComposition.capabilitiesFor(new MacOSVersion(15, 0, 0), false));
        try (var legacy = new MacOSPlaneComposition(new MacOSVersion(10, 10, 0), true)) {
            assertFalse(legacy.capabilities().supportsAuxiliaryPlanes());
            assertFalse(legacy.validateAssignment(List.of()));
            assertFalse(legacy.commitPlanes(List.of()));
        }
    }

    /// macOS 10.12+ with Core Animation advertises `IOSurface`-backed YUV underlay/overlay planes.
    @Test
    void advertisesIOSurfacePlanesOnModernMacOS() {
        try (var modern = new MacOSPlaneComposition(new MacOSVersion(14, 5, 0), true)) {
            assertTrue(modern.capabilities().supportsAuxiliaryPlanes());
            assertTrue(modern.capabilities().supportsYUV());
            assertTrue(modern.capabilities().supportsRoundedClip());
            var ioSurface = new PlaneBufferHandle.IOSurfaceHandle(0xCAFEBABEL, 1280, 720, PlanePixelFormat.NV12);
            var layer = new PlaneLayerSpec(2L, PlaneRole.UNDERLAY, new Rect(0, 0, 1280, 720),
                    new IntRect(0, 0, 1280, 720), -1, 1f, SurfaceRotation.DEGREES_0,
                    PlanePixelFormat.NV12, ioSurface);
            assertTrue(modern.validateAssignment(List.of(layer)));
            assertTrue(modern.commitPlanes(List.of(layer)));
        }
    }
}
