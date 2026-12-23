package cloud.oruto.platform.win32.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.color.ColorSpace;
import cloud.oruto.base.geometry.IntPoint;
import cloud.oruto.base.geometry.IntRect;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.host.RenderThreadingMode;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.image.AlphaMode;
import cloud.oruto.image.DecodeOptions;
import cloud.oruto.image.EncodeOptions;
import cloud.oruto.image.ImageCodecRegistry;
import cloud.oruto.image.ImageFormat;
import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import cloud.oruto.platform.win32.PopupPositioner;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import cloud.oruto.spi.surface.NativeHandleCapability;
import cloud.oruto.spi.surface.PopupAnchor;
import cloud.oruto.spi.surface.PopupFlipRule;
import cloud.oruto.spi.surface.SoftwarePresentCapability;
import cloud.oruto.spi.surface.SurfaceLifecycleState;
import cloud.oruto.test.GoldenAssert;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Win32 integration without activating a foreground window.
@NotNullByDefault
class Win32RenderingAndPopupTest {
    /// Initial client area for input and bitmap probes.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Test", new Size(300, 160), true, true);

    /// Checks each pixel, then losslessly encodes and decodes the same DIB.
    @Test
    void fractionalDpi() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost(); var ui = new UiRuntime()) {
            var window = host.createWindow(WINDOW);
            ui.configureViewport(new Size(20, 8), 1.25f, Color.BLACK);
            ui.mount(Row.create().children(
                    Box.create().size(10, 8).style(s -> s.bg(Color.srgb(1, 0, 0))),
                    Box.create().size(10, 8).style(s -> s.bg(Color.srgb(0, 0, 1)))));
            ui.commitFrame(host.nanoTime());
            var capability = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            assertNull(capability.acquireFrame(0, 10));
            assertTrue(new CpuSurfacePresenter().present(window, Objects.requireNonNull(ui.lastScene()), null));
            MemorySegment dib;
            try (var frame = Objects.requireNonNull(capability.acquireFrame(25, 10))) {
                dib = frame.pixels();
                assertTrue(frame.bgraOrder());
                assertTrue(dib.isNative());
                assertNull(capability.acquireFrame(25, 10));
                for (int y = 0; y < 10; y++) {
                    for (int x = 0; x < 25; x++) {
                        int pixel = dib.get(ValueLayout.JAVA_INT_UNALIGNED, y * frame.strideBytes() + x * 4L);
                        assertEquals(x < 13 ? 0xffff0000 : 0xff0000ff, pixel);
                    }
                }
                var codecs = ImageCodecRegistry.withBuiltins();
                try (var pixels = PixelBuffer.wrapBorrowed(dib, 25, 10, frame.strideBytes(),
                        PixelFormat.BGRA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB)) {
                    var bytes = codecs.encodeToBytes(ImageFormat.PNG, pixels, EncodeOptions.defaults());
                    var options = DecodeOptions.builder().preferredPixelFormat(PixelFormat.BGRA8_UNORM).build();
                    try (var decoded = codecs.decode(MemorySegment.ofArray(bytes), options)) {
                        GoldenAssert.assertPixelBufferEquals(pixels, decoded, 0);
                    }
                }
                frame.present();
                assertThrows(IllegalStateException.class, frame::present);
            }
            assertFalse(dib.scope().isAlive());
            try (var resized = Objects.requireNonNull(capability.acquireFrame(90, 30))) {
                assertEquals(90 * 30 * 4, resized.pixels().byteSize());
                resized.present();
            }
        }
    }

    /// Projects a widget center from logical to native client coordinates.
    private static long center(Widget widget, float scale) {
        var bounds = Objects.requireNonNull(widget.layoutGeometry()).snappedLogicalBounds();
        return Math.round(bounds.centerX() * scale) | (long) Math.round(bounds.centerY() * scale) << 16;
    }

    /// Dispatches pointer, key and committed text messages through the real WNDPROC.
    @Test
    void nativeInput() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        var errors = new ArrayList<Throwable>();
        try (var host = new Win32PlatformHost()) {
            host.setUncaughtUpcallHandler(errors::add);
            var window = host.createWindow(WINDOW);
            var ui = new UiRuntime();
            try (var session = new WindowHostSession(host, window, ui, new CpuSurfacePresenter()::present,
                    new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                var clicks = new AtomicInteger();
                var button = Button.of("Test", clicks::incrementAndGet);
                var field = TextInput.of("b");
                var keys = new ArrayList<KeyEvent>();
                field.onKey(EventPhase.AT_TARGET, event -> keys.add(event.event()));
                session.mount(Column.create().children(button, field));
                long hwnd = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class)).nativeHandle();
                for (Widget target : new Widget[] {button, field}) {
                    long point = center(target, window.metrics().scaleFactor());
                    host.postMessage(hwnd, 0x200, 0, point);
                    host.postMessage(hwnd, 0x201, 1, point);
                    host.postMessage(hwnd, 0x202, 0, point);
                }
                host.postMessage(hwnd, 0x100, 0x24, 1); // VK_HOME
                host.postMessage(hwnd, 0x101, 0x24, 1);
                host.postMessage(hwnd, 0x102, 'a', 1);
                host.eventLoop().post(host.eventLoop()::requestExit);
                host.eventLoop().runLoop();
                assertEquals(1, clicks.get());
                if (!errors.isEmpty()) throw new AssertionError("Callback failed", errors.getFirst());
                assertSame(field, Objects.requireNonNull(ui.focusManager().currentFocus()).widget());
                assertEquals("ab", field.text(), keys::toString);
            }
        }
        assertTrue(errors.isEmpty(), errors::toString);
    }

    /// Checks below-anchor placement, flipping on both axes and negative monitor origins.
    @Test
    void placement() {
        var work = new IntRect(0, 0, 800, 600);
        var size = new Size(100, 64);
        var center = new PopupAnchor(new Rect(20, 20, 40, 20), Point.ZERO, PopupFlipRule.FLIP_BOTH);
        assertEquals(new IntRect(45, 70, 125, 80),
                PopupPositioner.position(center, size, 1.25f, new IntPoint(20, 20), work));
        var edge = new PopupAnchor(new Rect(740, 560, 40, 20), Point.ZERO, PopupFlipRule.FLIP_BOTH);
        assertEquals(new IntRect(680, 496, 100, 64), PopupPositioner.position(edge, size, 1, IntPoint.ZERO, work));
        var small = new IntRect(-100, -32, 80, 30);
        assertEquals(small, PopupPositioner.position(edge, size, 1, IntPoint.ZERO, small));
    }

    /// Closing an owner retires its remaining child windows.
    @Test
    void ownedPopup() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var owner = host.createWindow(WINDOW);
            var anchor = new PopupAnchor(new Rect(10, 10, 24, 16), Point.ZERO, PopupFlipRule.FLIP_VERTICAL);
            var popup = owner.createPopup(anchor, new Size(120, 80));
            var handle = Objects.requireNonNull(popup.queryCapability(NativeHandleCapability.class));
            assertNotEquals(0, handle.nativeHandle());
            var next = new PopupAnchor(anchor.anchorRectLogical(), new Point(8, 4), PopupFlipRule.FLIP_BOTH);
            popup.reposition(next, new Size(160, 88));
            assertEquals(next, popup.anchor());
            assertEquals(160, popup.metrics().logicalSize().width(), 1);
            owner.close();
            assertEquals(SurfaceLifecycleState.CLOSED, popup.lifecycleState());
            assertEquals(0, handle.nativeHandle());
            popup.close();
        }
    }
}
