package org.glavo.oruto.platform.xdg.tests;

import java.util.List;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.platform.xdg.internal.XDGDisplays;
import org.glavo.oruto.platform.xdg.internal.wayland.WaylandOutput;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Wayland `wl_output` subpixel rotation, refresh-rate conversion, and topology preservation.
@NotNullByDefault
final class WaylandOutputCapabilitiesTest {
    /// Checks all Wayland `subpixel` enums across normal, rotated, and flipped transforms.
    @Test
    void mapsSubpixelAndTransforms() {
        assertEquals(DisplaySubpixelOrder.UNKNOWN, WaylandOutput.mapSubpixel(0, 0));
        assertEquals(DisplaySubpixelOrder.NONE, WaylandOutput.mapSubpixel(1, 2));
        assertEquals(DisplaySubpixelOrder.UNKNOWN, WaylandOutput.mapSubpixel(99, 0));

        // HORIZONTAL_RGB (2)
        assertEquals(DisplaySubpixelOrder.RGB_HORIZONTAL, WaylandOutput.mapSubpixel(2, 0));
        assertEquals(DisplaySubpixelOrder.BGR_VERTICAL, WaylandOutput.mapSubpixel(2, 1));
        assertEquals(DisplaySubpixelOrder.BGR_HORIZONTAL, WaylandOutput.mapSubpixel(2, 2));
        assertEquals(DisplaySubpixelOrder.RGB_VERTICAL, WaylandOutput.mapSubpixel(2, 3));
        assertEquals(DisplaySubpixelOrder.BGR_HORIZONTAL, WaylandOutput.mapSubpixel(2, 4));
        assertEquals(DisplaySubpixelOrder.RGB_VERTICAL, WaylandOutput.mapSubpixel(2, 5));
        assertEquals(DisplaySubpixelOrder.RGB_HORIZONTAL, WaylandOutput.mapSubpixel(2, 6));
        assertEquals(DisplaySubpixelOrder.BGR_VERTICAL, WaylandOutput.mapSubpixel(2, 7));

        // HORIZONTAL_BGR (3)
        assertEquals(DisplaySubpixelOrder.BGR_HORIZONTAL, WaylandOutput.mapSubpixel(3, 0));
        assertEquals(DisplaySubpixelOrder.RGB_VERTICAL, WaylandOutput.mapSubpixel(3, 1));
        assertEquals(DisplaySubpixelOrder.RGB_HORIZONTAL, WaylandOutput.mapSubpixel(3, 2));
        assertEquals(DisplaySubpixelOrder.BGR_VERTICAL, WaylandOutput.mapSubpixel(3, 3));

        // VERTICAL_RGB (4) and VERTICAL_BGR (5)
        assertEquals(DisplaySubpixelOrder.RGB_VERTICAL, WaylandOutput.mapSubpixel(4, 0));
        assertEquals(DisplaySubpixelOrder.RGB_HORIZONTAL, WaylandOutput.mapSubpixel(4, 1));
        assertEquals(DisplaySubpixelOrder.BGR_VERTICAL, WaylandOutput.mapSubpixel(4, 2));
        assertEquals(DisplaySubpixelOrder.BGR_HORIZONTAL, WaylandOutput.mapSubpixel(4, 3));
        assertEquals(DisplaySubpixelOrder.RGB_VERTICAL, WaylandOutput.mapSubpixel(4, 4));
        assertEquals(DisplaySubpixelOrder.BGR_VERTICAL, WaylandOutput.mapSubpixel(5, 0));
        assertEquals(DisplaySubpixelOrder.BGR_HORIZONTAL, WaylandOutput.mapSubpixel(5, 1));
    }

    /// Converts millihertz refresh rates cleanly to hertz.
    @Test
    void convertsMillihertz() {
        assertEquals(0f, WaylandOutput.refreshHzFromMillihertz(0));
        assertEquals(0f, WaylandOutput.refreshHzFromMillihertz(-60000));
        assertEquals(60f, WaylandOutput.refreshHzFromMillihertz(60000), 1e-4f);
        assertEquals(143.998f, WaylandOutput.refreshHzFromMillihertz(143998), 1e-4f);
        assertEquals(240f, WaylandOutput.refreshHzFromMillihertz(240000), 1e-4f);
    }

    /// Ensures [XDGDisplays#update] preserves each output's [DisplayCapabilities].
    @Test
    void xdgDisplaysPreservesCapabilities() {
        var caps = new DisplayCapabilities(144f, DisplaySubpixelOrder.BGR_HORIZONTAL,
                DisplayColorSpace.DISPLAY_P3, 1.5f, DisplayMedium.OLED,
                org.glavo.oruto.base.color.Color.REFERENCE_SDR_WHITE_NITS);
        var bounds = new Rect(0, 0, 2560, 1440);
        var displays = new XDGDisplays();
        displays.update(List.of(new DisplayInfo(10L, "DP-1", false, bounds, bounds,
                new IntRect(0, 0, 2560, 1440), 1f, caps)));
        var published = displays.displays().getFirst();
        assertTrue(published.primary());
        assertEquals(caps, published.capabilities());
    }

    /// Maps `wp-color-management-v1` primaries and transfer functions to [DisplayColorSpace].
    @Test
    void mapsColorManagementDescription() {
        assertEquals(DisplayColorSpace.SRGB, WaylandOutput.mapColorSpace(1, 9));
        assertEquals(DisplayColorSpace.DISPLAY_P3, WaylandOutput.mapColorSpace(9, 9));
        assertEquals(DisplayColorSpace.DISPLAY_P3, WaylandOutput.mapColorSpace(8, 2));
        assertEquals(DisplayColorSpace.REC_2020, WaylandOutput.mapColorSpace(6, 2));
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, WaylandOutput.mapColorSpace(6, 11));
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, WaylandOutput.mapColorSpace(6, 13));
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, WaylandOutput.mapColorSpace(1, 5));
    }
}
