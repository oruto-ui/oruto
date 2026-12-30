package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.image.*;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.WindowInput;
import org.glavo.oruto.spi.capture.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.ValueLayout;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static java.util.Objects.requireNonNull;

/// Reads a small rectangle in memory only.
@NotNullByDefault
class Win32CaptureAndDisplayTest {
    /// Fractional high words retain their sign and precision on either axis.
    @Test void wheelMetadata() {
        var wheel = WindowInput.wheel(false, 240L << 16, 0, 0, 0, 0);
        assertEquals(-96, wheel.scrollDeltaY());
        assertEquals(HostScrollSource.WHEEL, wheel.scrollSource());
        assertFalse(wheel.preciseScroll());
        var precise = WindowInput.wheel(true, -30L << 16, 0, 0, 0, 0);
        assertEquals(-12, precise.scrollDeltaX());
        assertEquals(HostScrollSource.TRACKPAD, precise.scrollSource());
        assertEquals(HostScrollPhase.NONE, precise.scrollPhase());
        assertTrue(precise.preciseScroll());
        assertFalse(precise.momentumScroll());
    }

    /// Parses DisplayConfig advanced color flags and SDR white-level scaling cleanly.
    @Test void advancedColorInterpretation() {
        var sdr = org.glavo.oruto.platform.win32.internal.Win32Displays.interpretAdvancedColor(0, 0);
        assertEquals(DisplayColorSpace.SRGB, sdr.colorSpace());
        assertEquals(1f, sdr.hdrHeadroom());
        assertEquals(org.glavo.oruto.base.color.Color.REFERENCE_SDR_WHITE_NITS, sdr.sdrWhiteNits());

        var wcg = org.glavo.oruto.platform.win32.internal.Win32Displays.interpretAdvancedColor(0x4, 1000);
        assertEquals(DisplayColorSpace.DISPLAY_P3, wcg.colorSpace());
        assertEquals(1f, wcg.hdrHeadroom());
        assertEquals(80f, wcg.sdrWhiteNits());

        var hdr = org.glavo.oruto.platform.win32.internal.Win32Displays.interpretAdvancedColor(0x3, 2500);
        assertEquals(DisplayColorSpace.EXTENDED_LINEAR_SRGB, hdr.colorSpace());
        assertEquals(200f, hdr.sdrWhiteNits());
        assertEquals(2.0f, hdr.hdrHeadroom(), 1e-4f);
    }

    /// Explicit physical placement must not be scaled again during a monitor transition.
    @Test void moveBetweenDisplays() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost();
             var window = host.createWindow(new WindowDescriptor("Placement", new Size(64, 64), false, false,
                     WindowInitialPlacement.CENTER_PRIMARY))) {
            var topology = requireNonNull(host.queryCapability(DisplayTopologyCapability.class));
            var placement = requireNonNull(window.queryCapability(WindowPlacementCapability.class));
            for (var display : topology.displays()) {
                var bounds = display.logicalBounds();
                var target = new Rect(bounds.x() + bounds.width() / 2 - 64, bounds.y() + bounds.height() / 2 - 64,
                        128, 128);
                placement.setScreenBounds(target);
                assertEquals(display.physical(target), display.physical(placement.screenBounds()));
            }
        }
    }

    /// Validates primary display, hidden window placement and GDI pixel layout.
    @Test void desktop() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var topology = requireNonNull(host.queryCapability(DisplayTopologyCapability.class));
            assertEquals(1, topology.displays().stream().filter(DisplayInfo::primary).count());
            var monitor = topology.displays().getFirst();
            assertTrue(monitor.capabilities().refreshRateHz() >= 0f);
            assertTrue(monitor.capabilities().frameIntervalNanos() >= 1_000_000L);
            assertTrue(topology.virtualDesktopLogicalBounds().contains(0,0));
            var window = host.createWindow(new WindowDescriptor("Placement",new Size(64,64),false,false));
            var placement = requireNonNull(window.queryCapability(WindowPlacementCapability.class));
            var rect = new Rect(32,32,128,128);
            placement.setScreenBounds(rect);
            assertEquals(monitor.physical(rect),monitor.physical(placement.screenBounds()));
            var capture = requireNonNull(host.queryCapability(ScreenCaptureCapability.class));
            try (@Nullable var frame = capture.captureRegion(new Rect(0,0,32,32)).join()) {
                if (!org.glavo.oruto.platform.win32.internal.Win32EventLoop.interactiveDesktop()) {
                    assertNull(frame, "A private window station has no screen");
                    return;
                }
                assertNotNull(frame);
                assertTrue(frame.bgraOrder());
                assertEquals(Math.round(32 * monitor.scaleFactor()),frame.width());
                assertEquals(frame.width(),frame.height());
                assertEquals(frame.width()*4,frame.strideBytes());
                try (var pixels = PixelBuffer.wrapBorrowed(frame.pixels(),frame.width(),frame.height(),
                        frame.strideBytes(),PixelFormat.BGRA8_UNORM,AlphaMode.STRAIGHT,org.glavo.oruto.base.color.ColorSpace.SRGB)) {
                    assertTrue(ImageCodecRegistry.createDefault().encodeToBytes(ImageFormat.PNG,pixels,
                            EncodeOptions.defaults()).length > 8);
                }
                for (long i=3;i<frame.pixels().byteSize();i+=4)
                    assertEquals((byte)255,frame.pixels().get(ValueLayout.JAVA_BYTE,i));
            }
            window.close();
        }
    }
}
