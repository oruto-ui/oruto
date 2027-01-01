package org.glavo.oruto.platform.win32.tests;

import java.util.List;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.win32.internal.Win32PlaneComposition;
import org.glavo.oruto.spi.surface.PlaneBufferHandle;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlaneLayerSpec;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies DirectComposition / MPO capability negotiation and Windows XP/7/8 empty-plane fallback.
@NotNullByDefault
class Win32PlaneCapabilityTest {
    /// Windows XP, Vista, 7, 8, or hosts without `dcomp.dll` report zero auxiliary planes.
    @Test
    void degradesOnXP78AndWithoutDComp() {
        assertEquals(PlaneCapabilities.NONE, Win32PlaneComposition.capabilitiesFor("5.1", true));
        assertEquals(PlaneCapabilities.NONE, Win32PlaneComposition.capabilitiesFor("6.1", true));
        assertEquals(PlaneCapabilities.NONE, Win32PlaneComposition.capabilitiesFor("6.2", true));
        assertEquals(PlaneCapabilities.NONE, Win32PlaneComposition.capabilitiesFor("10.0", false));
        try (var legacy = new Win32PlaneComposition("6.1", true)) {
            assertFalse(legacy.capabilities().supportsAuxiliaryPlanes());
            assertFalse(legacy.validateAssignment(List.of()));
            assertFalse(legacy.commitPlanes(List.of()));
        }
    }

    /// Windows 8.1 enables RGB DirectComposition while Windows 10/11 enables MPO YUV (`NV12`/`P010`).
    @Test
    void negotiatesDCompOnWin81AndMPOYUVOnWin10And11() {
        var win81 = Win32PlaneComposition.capabilitiesFor("6.3", true);
        assertTrue(win81.supportsAuxiliaryPlanes());
        assertFalse(win81.supportsYUV());

        try (var win11 = new Win32PlaneComposition("10.0", true)) {
            assertTrue(win11.capabilities().supportsAuxiliaryPlanes());
            assertTrue(win11.capabilities().supportsYUV());
            assertTrue(win11.capabilities().supportsFormat(PlanePixelFormat.P010));
            var dxgi = new PlaneBufferHandle.DXGIHandle(0x1234L, 1920, 1080, PlanePixelFormat.NV12, 0);
            var layer = new PlaneLayerSpec(1L, PlaneRole.UNDERLAY, new Rect(0, 0, 1920, 1080),
                    new IntRect(0, 0, 1920, 1080), -1, 1f, SurfaceRotation.DEGREES_0,
                    PlanePixelFormat.NV12, dxgi);
            assertTrue(win11.validateAssignment(List.of(layer)));
            assertTrue(win11.commitPlanes(List.of(layer)));
            assertEquals(1, win11.activeLayerCount());
            win11.clearAuxPlanes();
            assertEquals(0, win11.activeLayerCount());
        }
    }
}
