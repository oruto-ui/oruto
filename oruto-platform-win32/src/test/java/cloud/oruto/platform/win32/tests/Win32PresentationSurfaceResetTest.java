package cloud.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.base.geometry.*;
import cloud.oruto.platform.win32.Win32PlatformHost;
import cloud.oruto.platform.win32.internal.Win32EventLoop;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.surface.*;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.*;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the presentation child without showing or activating its parent.
@NotNullByDefault
@EnabledOnOs(OS.WINDOWS)
class Win32PresentationSurfaceResetTest {
    /// Child replacement keeps sizing and hit testing independent of the presentation API.
    @Test void replaceAndResize() {
        try (var host = new Win32PlatformHost()) {
            var loop = (Win32EventLoop) host.eventLoop();
            var window = host.createWindow(new WindowDescriptor("Reset", new Size(120, 90), true, true));
            var reset = Objects.requireNonNull(window.queryCapability(PresentationSurfaceResetCapability.class));
            var handles = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class));
            long parent = handles.nativeHandle();
            assertTrue(reset.resetPresentationSurface());
            long first = handles.nativeHandle();
            assertNotEquals(parent, first);
            assertTrue(reset.resetPresentationSurface());
            long second = handles.nativeHandle();
            assertNotEquals(first, second);
            assertThrows(IllegalArgumentException.class, () -> loop.presentationSize(first));
            assertEquals(-1L, host.sendMessage(second, 0x84, 0, 0));
            var placement = Objects.requireNonNull(window.queryCapability(WindowPlacementCapability.class));
            placement.setScreenBounds(new Rect(50, 50, 400, 300));
            assertEquals(window.metrics().physicalSize(), loop.presentationSize(second));
            window.close();
            assertThrows(IllegalArgumentException.class, () -> loop.presentationSize(second));
            assertThrows(IllegalArgumentException.class, () -> host.sendMessage(parent, 0x84, 0, 0));
        }
    }

    /// A dedicated presenter can request a UI-owned HWND without waiting for an outer message loop.
    @Test void dedicatedReset() {
        try (var host = new Win32PlatformHost()) {
            var window = host.createWindow(new WindowDescriptor("Worker", new Size(120, 90), true, true));
            var reset = Objects.requireNonNull(window.queryCapability(PresentationSurfaceResetCapability.class));
            var handles = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class));
            long parent = handles.nativeHandle();
            try (var session = new cloud.oruto.core.host.WindowHostSession(host, window,
                    new cloud.oruto.core.UiRuntime(), (surface, scene, damage) -> true,
                    new cloud.oruto.spi.resource.ResourceLifecycleTracker(),
                    cloud.oruto.core.host.RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
                session.runOnPresentBarrier(() -> assertTrue(reset.resetPresentationSurface()));
                assertNotEquals(parent, handles.nativeHandle());
            }
        }
    }
}
