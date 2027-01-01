package org.glavo.oruto.platform.xdg.tests;

import java.util.List;
import org.glavo.oruto.platform.xdg.internal.wayland.WaylandPlaneComposition;
import org.glavo.oruto.spi.surface.PlaneCapabilities;
import org.glavo.oruto.spi.surface.PlanePixelFormat;
import org.glavo.oruto.spi.surface.PlaneRole;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Wayland subsurface capability negotiation and X11/unsupported compositor degradation.
@NotNullByDefault
class WaylandPlaneCapabilityTest {
    /// X11 sessions and Wayland compositors without `wl_subcompositor` report zero auxiliary planes.
    @Test
    void degradesGracefullyOnX11AndMinimalWayland() {
        assertEquals(PlaneCapabilities.NONE, WaylandPlaneComposition.capabilitiesFor(false, true, true, true));
        assertEquals(PlaneCapabilities.NONE, WaylandPlaneComposition.capabilitiesFor(true, false, true, true));
        assertEquals(PlaneCapabilities.NONE, WaylandPlaneComposition.UNSUPPORTED.capabilities());
        assertFalse(WaylandPlaneComposition.UNSUPPORTED.validateAssignment(List.of()));
        assertFalse(WaylandPlaneComposition.UNSUPPORTED.commitPlanes(List.of()));
    }

    /// Wayland with `wl_subcompositor`, `wp_viewporter`, and `zwp_linux_dmabuf_v1` advertises YUV scaling planes.
    @Test
    void advertisesSubsurfacesViewporterAndDMABuf() {
        var shmOnly = WaylandPlaneComposition.capabilitiesFor(true, true, false, false);
        assertTrue(shmOnly.supportsAuxiliaryPlanes());
        assertTrue(shmOnly.supportsRole(PlaneRole.UNDERLAY));
        assertFalse(shmOnly.supportsScaling());
        assertFalse(shmOnly.supportsYUV());

        var full = WaylandPlaneComposition.capabilitiesFor(true, true, true, true);
        assertTrue(full.supportsAuxiliaryPlanes());
        assertTrue(full.supportsScaling());
        assertTrue(full.supportsYUV());
        assertTrue(full.supportsFormat(PlanePixelFormat.NV12));
        assertTrue(full.supportsFormat(PlanePixelFormat.P010));
    }
}
