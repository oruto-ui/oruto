package org.glavo.oruto.spi.tests;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies [DisplayCapabilities] validation, refresh-rate frame intervals, and [DisplayInfo] compatibility.
@NotNullByDefault
final class DisplayCapabilitiesTest {
    /// Checks exact frame intervals across common refresh rates and unknown `0 Hz` fallback.
    @Test
    void frameIntervalNanos() {
        assertEquals(16_666_667L, capabilities(60f).frameIntervalNanos());
        assertEquals(11_111_111L, capabilities(90f).frameIntervalNanos());
        assertEquals(8_333_333L, capabilities(120f).frameIntervalNanos());
        assertEquals(6_944_444L, capabilities(144f).frameIntervalNanos());
        assertEquals(4_166_667L, capabilities(240f).frameIntervalNanos());
        assertEquals(16_666_667L, capabilities(0f).frameIntervalNanos());
        assertEquals(1_000_000L, capabilities(2000f).frameIntervalNanos());
    }

    /// Rejects negative or non-finite refresh rates and HDR headrooms below 1.0.
    @Test
    void validatesBoundsAndWitherHelpers() {
        assertThrows(IllegalArgumentException.class, () -> capabilities(-1f));
        assertThrows(IllegalArgumentException.class, () -> capabilities(Float.NaN));
        assertThrows(IllegalArgumentException.class, () -> capabilities(Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new DisplayCapabilities(
                60f, DisplaySubpixelOrder.UNKNOWN, DisplayColorSpace.SRGB, 0.99f, DisplayMedium.STANDARD, 203f));
        assertThrows(IllegalArgumentException.class, () -> new DisplayCapabilities(
                60f, DisplaySubpixelOrder.UNKNOWN, DisplayColorSpace.SRGB, Float.NaN, DisplayMedium.STANDARD, 203f));

        var oled = DisplayCapabilities.DEFAULT.withMedium(DisplayMedium.OLED);
        assertEquals(DisplayMedium.OLED, oled.medium());
        assertSame(oled, oled.withMedium(DisplayMedium.OLED));

        var rgb = oled.withSubpixelOrder(DisplaySubpixelOrder.RGB_HORIZONTAL);
        assertEquals(DisplaySubpixelOrder.RGB_HORIZONTAL, rgb.subpixelOrder());
        assertSame(rgb, rgb.withSubpixelOrder(DisplaySubpixelOrder.RGB_HORIZONTAL));

        var hdr = rgb.withColorCapabilities(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 3.0f, 160f);
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, hdr.colorSpace());
        assertEquals(3.0f, hdr.hdrHeadroom());
        assertEquals(160f, hdr.sdrWhiteNits());
        assertSame(hdr, hdr.withColorCapabilities(DisplayColorSpace.EXTENDED_LINEAR_SRGB, 3.0f, 160f));
        assertThrows(IllegalArgumentException.class,
                () -> hdr.withColorCapabilities(DisplayColorSpace.SRGB, 1f, 0f));
    }

    /// Ensures [DisplayInfo] retains the supplied [DisplayCapabilities#DEFAULT].
    @Test
    void displayInfoRetainsDefaultCapabilities() {
        var bounds = new Rect(0, 0, 1920, 1080);
        var info = new DisplayInfo(7L, "Primary", true, bounds, bounds, new IntRect(0, 0, 1920, 1080), 1f,
                DisplayCapabilities.DEFAULT);
        assertEquals(DisplayCapabilities.DEFAULT, info.capabilities());
        assertEquals(60f, info.capabilities().refreshRateHz());
        assertEquals(DisplaySubpixelOrder.UNKNOWN, info.capabilities().subpixelOrder());
        assertEquals(DisplayColorSpace.SRGB, info.capabilities().colorSpace());
        assertEquals(1f, info.capabilities().hdrHeadroom());
        assertEquals(DisplayMedium.STANDARD, info.capabilities().medium());
    }

    /// Builds standard SDR capabilities for the requested refresh rate.
    private static DisplayCapabilities capabilities(float hz) {
        return new DisplayCapabilities(hz, DisplaySubpixelOrder.UNKNOWN, DisplayColorSpace.SRGB, 1f,
                DisplayMedium.STANDARD, 203f);
    }
}
