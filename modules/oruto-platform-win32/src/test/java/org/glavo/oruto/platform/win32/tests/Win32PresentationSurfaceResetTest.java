package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32EventLoop;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.surface.*;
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
            try (var session = new org.glavo.oruto.core.host.WindowHostSession(host, window,
                    new org.glavo.oruto.core.UiRuntime(), (surface, scene, damage) -> true,
                    new org.glavo.oruto.spi.resource.ResourceLifecycleTracker(),
                    org.glavo.oruto.core.host.RenderThreadingMode.DEDICATED_RENDER_THREAD)) {
                session.runOnPresentBarrier(() -> assertTrue(reset.resetPresentationSurface()));
                assertNotEquals(parent, handles.nativeHandle());
            }
        }
    }

    /// Native view slots always stay above the presentation child across creation, reset, resize, and moves.
    @Test void nativeSlotsStayAbovePresentationChild() {
        try (var host = new Win32PlatformHost()) {
            var loop = (Win32EventLoop) host.eventLoop();
            var window = host.createWindow(new WindowDescriptor("ZOrder", new Size(240, 180), true, true));
            var reset = Objects.requireNonNull(window.queryCapability(PresentationSurfaceResetCapability.class));
            var handles = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class));
            var slots = Objects.requireNonNull(window.queryCapability(org.glavo.oruto.spi.nativeview.NativeViewHostCapability.class));
            long parent = slots.parentNativeHandle();
            assertTrue(reset.resetPresentationSurface());
            long firstRender = handles.nativeHandle();
            var placement = Objects.requireNonNull(window.queryCapability(WindowPlacementCapability.class));
            var initialBounds = placement.screenBounds();
            try (var first = slots.createNativeViewSlot(new org.glavo.oruto.spi.nativeview.NativeViewSlotConfig("First", false));
                 var second = slots.createNativeViewSlot(new org.glavo.oruto.spi.nativeview.NativeViewSlotConfig("Second", false))) {
                long firstHwnd = Objects.requireNonNull(first.queryCapability(NativeHandleCapability.class)).nativeHandle();
                long secondHwnd = Objects.requireNonNull(second.queryCapability(NativeHandleCapability.class)).nativeHandle();
                var order = loop.childOrder(parent);
                assertEquals(firstRender, order.getLast());
                assertTrue(order.indexOf(firstHwnd) >= 0 && order.indexOf(firstHwnd) < order.indexOf(firstRender));
                assertTrue(order.indexOf(secondHwnd) >= 0 && order.indexOf(secondHwnd) < order.indexOf(firstRender));

                assertTrue(reset.resetPresentationSurface());
                long secondRender = handles.nativeHandle();
                assertNotEquals(firstRender, secondRender);
                order = loop.childOrder(parent);
                assertEquals(secondRender, order.getLast());
                assertTrue(order.indexOf(firstHwnd) < order.indexOf(secondRender));
                assertTrue(order.indexOf(secondHwnd) < order.indexOf(secondRender));

                placement.setScreenBounds(new Rect(initialBounds.x(), initialBounds.y(), 360, 260));
                order = loop.childOrder(parent);
                assertEquals(secondRender, order.getLast());
                assertTrue(order.indexOf(firstHwnd) < order.indexOf(secondRender));
                assertTrue(order.indexOf(secondHwnd) < order.indexOf(secondRender));

                var replays = new java.util.concurrent.atomic.AtomicInteger();
                var area = new IntRect(0, 0, 120, 80);
                first.updatePlacement(new org.glavo.oruto.spi.nativeview.NativeViewPlacement(area, area, 1f, true, false));
                first.setPlacementListener(p -> replays.incrementAndGet());
                assertEquals(1, replays.get());
                placement.setScreenBounds(new Rect(initialBounds.x() + 24, initialBounds.y() + 16, 360, 260));
                assertTrue(replays.get() >= 2, "Expected placement replay on host window move");
            }
            window.close();
        }
    }
}
