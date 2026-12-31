package org.glavo.oruto.platform.wasm.tests;

import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.wasm.WasmPlatformHost;
import org.glavo.oruto.platform.wasm.WasmWindowSurface;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

/// Drives the browser loop one callback at a time.
@NotNullByDefault
class WasmPlatformHostTest implements SurfaceEventListener {
    /// Browser timers round up, recheck early deliveries and release all outstanding handles.
    @Test void browserDeadlines() {
        var timers = new ArrayList<Runnable>();
        var delays = new ArrayList<Long>();
        var calls = new ArrayList<Long>();
        try (var browser = new WasmPlatformHost(() -> now, ticks::addLast,
                (id, width, height, stride, bgra, pixels, damage) -> fail("Unexpected frame"), null,
                (delay, callback) -> {
                    delays.add(delay);
                    timers.add(callback);
                    return () -> timers.remove(callback);
                })) {
            browser.scheduleAt(20_000_001L, () -> calls.add(now));
            assertEquals(List.of(21L), delays);
            assertTrue(ticks.isEmpty());
            now = 20_000_000L;
            timers.removeFirst().run();
            assertTrue(calls.isEmpty());
            assertEquals(List.of(21L, 1L), delays);
            now++;
            timers.removeFirst().run();
            assertEquals(List.of(now), calls);
            var cancel = browser.scheduleAt(now + 1, () -> fail("Cancelled timer"));
            var stale = timers.getFirst();
            cancel.run();
            cancel.run();
            stale.run();
            assertTrue(timers.isEmpty());
            browser.scheduleAt(now, () -> fail("Cancelled immediate alarm")).run();
            ticks.removeFirst().run();
            browser.scheduleAt(Long.MAX_VALUE, () -> fail("Closed host"));
            assertEquals((long) Integer.MAX_VALUE, delays.getLast());
        }
        assertTrue(timers.isEmpty());
    }

    /// Initial CSS dimensions.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Test", new Size(40, 30), true, false);
    /// Browser refresh callbacks.
    private final ArrayDeque<Runnable> ticks = new ArrayDeque<>();
    /// Current monotonic browser timestamp.
    private long now;
    /// Owner of the test canvas.
    private final WasmPlatformHost host = new WasmPlatformHost(() -> now, ticks::addLast,
            (id, width, height, stride, bgra, pixels, damage) -> fail("Unexpected frame"));
    /// Surface under test.
    private final WasmWindowSurface window = host.createWindow(WINDOW);
    /// Events delivered in order.
    private final List<Object> events = new ArrayList<>();
    /// Work performed during a paint.
    private @Nullable Runnable paint;

    /// Registers one receiver for the lifetime of the test.
    WasmPlatformHostTest() { window.setEventListener(this); }

    /// A raw frame sink has no DOM on which to mount an iframe.
    @Test void rawWindowHasNoNativeViews() {
        assertNull(window.queryCapability(NativeViewHostCapability.class));
    }

    /// Records repaint ordering and optionally requests another frame.
    @Override public void onPaintRequested() {
        events.add("paint");
        if (paint != null) paint.run();
    }

    /// Records device and logical extents.
    @Override public void onMetricsChanged(SurfaceMetrics metrics) { events.add(metrics); }

    /// Records suspension, resume and disposal.
    @Override public void onLifecycleChanged(SurfaceLifecycleState state) { events.add(state); }

    /// Records pointer samples.
    @Override public void onPointerEvent(HostPointerEvent event) { events.add(event); }

    /// Records keyboard samples.
    @Override public void onKeyEvent(HostKeyEvent event) { events.add(event); }

    /// Records focus transitions.
    @Override public void onFocusChanged(boolean focused) { events.add(focused); }

    /// A task batch can paint immediately, while newly posted work waits one refresh.
    @Test void boundedFrameBatch() {
        assertSame(host, host.eventLoop());
        assertThrows(UnsupportedOperationException.class, host::runLoop);
        host.wakeUp();
        assertTrue(ticks.isEmpty());
        host.post(() -> {
            events.add(1);
            window.requestWakeup();
            host.post(() -> events.add(3));
        });
        host.post(() -> events.add(2));
        paint = window::requestWakeup;
        assertEquals(1, ticks.size());
        ticks.removeFirst().run();
        assertEquals(List.of(1, 2, "paint"), events);
        assertEquals(1, ticks.size());
        window.requestWakeup();
        window.requestWakeup();
        paint = null;
        ticks.removeFirst().run();
        assertEquals(List.of(1, 2, "paint", 3, "paint"), events);
        assertTrue(ticks.isEmpty());
    }

    /// A throwing task leaves later tasks scheduled.
    @Test void failingTask() {
        host.post(() -> { throw new IllegalStateException("Test task"); });
        host.post(window::requestWakeup);
        assertThrows(IllegalStateException.class, ticks.removeFirst()::run);
        ticks.removeFirst().run();
        assertEquals(List.of("paint"), events);
        assertTrue(ticks.isEmpty());
    }

    /// Capped redraws wait on the host clock, and continuous redraws stop on hide.
    @Test void pacing() {
        window.setFramePacing(new FramePacingConfig(FramePacingMode.CAPPED, 20, 1));
        window.requestWakeup();
        ticks.removeFirst().run();
        now = 49_999_999;
        window.requestWakeup();
        ticks.removeFirst().run();
        assertEquals(List.of("paint"), events);
        now++;
        ticks.removeFirst().run();
        assertEquals(List.of("paint", "paint"), events);
        assertTrue(ticks.isEmpty());
        window.setFramePacing(new FramePacingConfig(FramePacingMode.CONTINUOUS_VSYNC, 0, 1));
        ticks.removeFirst().run();
        window.setVisible(false);
        ticks.removeFirst().run();
        assertTrue(ticks.isEmpty());
        assertEquals(List.of("paint", "paint", "paint", SurfaceLifecycleState.OCCLUDED), events);
    }

    /// Resizing respects fractional scales and recovers from a collapsed canvas.
    @Test void resizeAndVisibility() {
        var size = new Size(41, 29);
        window.resize(size, 1.5f);
        window.resize(size, 1.5f);
        var metrics = window.metrics();
        assertEquals(new IntSize(62, 44), metrics.physicalSize());
        assertEquals(List.of(metrics), events);
        assertThrows(IllegalArgumentException.class, () -> window.resize(size, Float.NaN));
        assertSame(metrics, window.metrics());
        window.resize(Size.ZERO, 1);
        assertEquals(SurfaceLifecycleState.OCCLUDED, window.lifecycleState());
        ticks.removeFirst().run();
        assertTrue(ticks.isEmpty());
        window.setVisible(false);
        window.resize(size, 2);
        assertTrue(ticks.isEmpty());
        window.setVisible(true);
        assertEquals(SurfaceLifecycleState.ACTIVE, window.lifecycleState());
        ticks.removeFirst().run();
        assertEquals("paint", events.getLast());
        assertTrue(ticks.isEmpty());
    }

    /// Input stays in logical coordinates and stops when hidden or closed.
    @Test void input() {
        assertNull(window.queryCapability(IMEInputCapability.class));
        var pointer = new HostPointerEvent(7, HostPointerKind.TOUCH, HostPointerAction.DOWN,
                3.5f, 4, 0, 0, 1, 1, 0, 123);
        var key = new HostKeyEvent(HostKeyAction.DOWN, 65, 0, "a", 0, 456, 0x04, "a", "A", false);
        window.setFocused(true);
        window.pointer(pointer);
        window.key(key);
        window.setVisible(false);
        window.pointer(pointer);
        window.key(key);
        window.close();
        window.setFocused(true);
        window.resize(Size.ZERO, 1);
        assertEquals(List.of(true, pointer, key, SurfaceLifecycleState.OCCLUDED, SurfaceLifecycleState.CLOSED), events);
        assertTrue(ticks.isEmpty());
    }

    /// One canvas can be reused without accepting callbacks from a retired window.
    @Test void singleCanvasAndExit() {
        assertThrows(IllegalStateException.class, () -> host.createWindow(WINDOW));
        var anchor = new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE);
        assertThrows(UnsupportedOperationException.class, () -> window.createPopup(anchor, Size.ZERO));
        window.requestWakeup();
        window.close();
        var replacement = host.createWindow(WINDOW);
        assertNotEquals(window.surfaceId(), replacement.surfaceId());
        host.post(host::requestExit);
        host.post(() -> fail("Task after exit"));
        ticks.removeFirst().run();
        assertEquals(SurfaceLifecycleState.CLOSED, replacement.lifecycleState());
        host.close();
        host.post(() -> fail("Task after close"));
        assertThrows(IllegalStateException.class, () -> host.createWindow(WINDOW));
        assertEquals(List.of(SurfaceLifecycleState.CLOSED), events);
        assertTrue(ticks.isEmpty());
    }

    /// Browser events cannot be posted from a second JVM thread.
    @Test void ownerThread() {
        CompletableFuture.runAsync(() -> {
            assertFalse(host.isPlatformThread());
            assertThrows(IllegalStateException.class, () -> host.post(() -> {}));
            assertThrows(IllegalStateException.class, window::requestWakeup);
        }).join();
        assertTrue(ticks.isEmpty());
    }
}
