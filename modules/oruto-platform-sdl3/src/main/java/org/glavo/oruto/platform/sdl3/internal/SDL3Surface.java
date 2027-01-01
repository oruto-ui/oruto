package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.Arena;
import org.glavo.oruto.spi.ime.IMEInputCapability;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Common window and popup lifecycle, input and presentation.
@NotNullByDefault
abstract class SDL3Surface implements Surface, CursorCapability, HibernationCapability {
    /// Owning video host.
    final SDL3PlatformHost host;
    /// Host bindings.
    final SDL3Bindings sdl;
    /// SDL_Window handle.
    final MemorySegment window;
    /// SDL window ID.
    private final int id;
    /// Native composition state.
    private final SDL3IME ime = new SDL3IME(this);
    /// Per-window pointer state.
    private final SDL3InputMapper input = new SDL3InputMapper();
    /// Software presentation resources.
    private final SDL3SoftwarePresenter presenter;
    /// Current event receiver.
    private @Nullable SurfaceEventListener listener;
    /// Last published size and scale.
    private SurfaceMetrics metrics;
    /// Current visibility.
    private SurfaceLifecycleState state = SurfaceLifecycleState.ACTIVE;
    /// Resource generation.
    private long generation = 1;
    /// Preferred cursor.
    private CursorShape cursor = CursorShape.DEFAULT;

    /// Takes ownership of a newly created native window.
    SDL3Surface(SDL3PlatformHost host, MemorySegment window) {
        this.host = host;
        this.sdl = host.sdl;
        this.window = sdl.require(window);
        try {
            id = sdl.getWindowID(window);
            sdl.check(id != 0);
            metrics = measure();
            presenter = new SDL3SoftwarePresenter(this);
            host.windows.put(id, this);
        } catch (Throwable error) {
            sdl.destroyWindow(window);
            throw error;
        }
    }

    /// Measures logical and backing-store dimensions separately.
    private SurfaceMetrics measure() {
        try (var arena = Arena.ofConfined()) {
            var w = arena.allocate(JAVA_INT);
            var h = arena.allocate(JAVA_INT);
            sdl.check(sdl.getWindowSize(window, w, h));
            var logical = new Size(w.get(JAVA_INT, 0), h.get(JAVA_INT, 0));
            sdl.check(sdl.getWindowSizeInPixels(window, w, h));
            var physical = new IntSize(w.get(JAVA_INT, 0), h.get(JAVA_INT, 0));
            float scale = sdl.getWindowDisplayScale(window);
            if (!(scale > 0 && Float.isFinite(scale))) scale = physical.width() / Math.max(1f, logical.width());
            return new SurfaceMetrics(logical, physical, Math.max(0.25f, scale), Rect.EMPTY);
        }
    }

    /// Publishes a changed visibility state at most once.
    private void lifecycle(SurfaceLifecycleState next) {
        if (state == next) return;
        if (state == SurfaceLifecycleState.HIBERNATED && next != SurfaceLifecycleState.CLOSED) return;
        state = next;
        if (listener != null) listener.onLifecycleChanged(next);
    }

    /// Dispatches one borrowed SDL event synchronously.
    void dispatch(int type, MemorySegment event, long time) {
        if (state == SurfaceLifecycleState.CLOSED) return;
        @Nullable SurfaceEventListener target = listener;
        switch (type) {
            case EVENT_WINDOW_RESIZED, EVENT_WINDOW_PIXEL_SIZE_CHANGED, EVENT_WINDOW_DISPLAY_CHANGED,
                    EVENT_WINDOW_DISPLAY_SCALE_CHANGED -> {
                var next = measure();
                if (!metrics.equals(next)) {
                    metrics = next;
                    generation++;
                    presenter.invalidate();
                    if (target != null) target.onMetricsChanged(next);
                }
            }
            case EVENT_WINDOW_SHOWN, EVENT_WINDOW_RESTORED, EVENT_WINDOW_EXPOSED, EVENT_WINDOW_MAXIMIZED -> {
                lifecycle(SurfaceLifecycleState.ACTIVE);
                if (listener != null && state == SurfaceLifecycleState.ACTIVE) listener.onPaintRequested();
            }
            case EVENT_WINDOW_MINIMIZED, EVENT_WINDOW_HIDDEN, EVENT_WINDOW_OCCLUDED ->
                    lifecycle(SurfaceLifecycleState.OCCLUDED);
            case EVENT_WINDOW_MOUSE_ENTER, EVENT_WINDOW_MOUSE_LEAVE -> {
                if (type == EVENT_WINDOW_MOUSE_ENTER) host.cursor(cursor);
                @Nullable HostPointerEvent pointer = input.pointer(event, metrics.logicalSize(),
                        SDL3InputMapper.modifiers(sdl.getModState()), time);
                if (target != null && pointer != null) target.onPointerEvent(pointer);
            }
            case EVENT_WINDOW_FOCUS_GAINED, EVENT_WINDOW_FOCUS_LOST -> {
                if (target != null) target.onFocusChanged(type == EVENT_WINDOW_FOCUS_GAINED);
            }
            case EVENT_WINDOW_CLOSE_REQUESTED -> {
                if (target != null) target.onCloseRequested();
            }
            case EVENT_RENDER_DEVICE_RESET, EVENT_RENDER_TARGETS_RESET -> {
                presenter.invalidate();
                if (target != null) target.onPaintRequested();
            }
            case EVENT_KEY_DOWN, EVENT_KEY_UP -> {
                if (target != null) target.onKeyEvent(SDL3InputMapper.key(event, time));
            }
            case EVENT_TEXT_INPUT, EVENT_TEXT_EDITING -> {
                if (!ime.dispatch(type, event) && type == EVENT_TEXT_INPUT && target != null) {
                    String text = SDL3Layouts.text(event);
                    target.onKeyEvent(new HostKeyEvent(HostKeyAction.DOWN, 0, 0,
                            text, SDL3InputMapper.modifiers(sdl.getModState()), time, 0, null, null, false));
                }
            }
            default -> {
                if (target == null) return;
                @Nullable HostPointerEvent pointer = input.pointer(event, metrics.logicalSize(),
                        SDL3InputMapper.modifiers(sdl.getModState()), time);
                if (pointer != null) target.onPointerEvent(pointer);
            }
        }
    }

    /// Shows a window and enables committed text events.
    final void visible(boolean show) {
        checkOpen();
        if (show) {
            sdl.check(sdl.showWindow(window));
            ime.show();
            lifecycle(SurfaceLifecycleState.ACTIVE);
        } else {
            sdl.stopTextInput(window);
            sdl.check(sdl.hideWindow(window));
            lifecycle(SurfaceLifecycleState.OCCLUDED);
        }
    }

    /// Guards all native operations after disposal.
    final void checkOpen() {
        host.loop.checkThread();
        if (state == SurfaceLifecycleState.CLOSED) throw new IllegalStateException("Closed SDL surface");
    }

    /// Suspends presentation and discards idle backing storage.
    @Override public void hibernate() {
        checkOpen();
        if (state == SurfaceLifecycleState.HIBERNATED) return;
        presenter.hibernate();
        lifecycle(SurfaceLifecycleState.HIBERNATED);
    }

    /// Reactivates presentation and schedules a fresh frame.
    @Override public void resume() {
        checkOpen();
        if (state != SurfaceLifecycleState.HIBERNATED) return;
        state = SurfaceLifecycleState.ACTIVE;
        if (listener != null) listener.onLifecycleChanged(state);
        requestWakeup();
    }

    /// Returns the native window identifier.
    @Override public long surfaceId() { return Integer.toUnsignedLong(id); }

    /// Returns the backing generation.
    @Override public long surfaceGeneration() { return generation; }

    /// Returns cached visibility.
    @Override public SurfaceLifecycleState lifecycleState() { return state; }

    /// Returns the last measured size.
    @Override public SurfaceMetrics metrics() { return metrics; }

    /// Updates event delivery.
    @Override public void setEventListener(@Nullable SurfaceEventListener listener) { this.listener = listener; }

    /// Shared wakeup and frame-pacing controller supporting ON_DEMAND, CAPPED, and CONTINUOUS_VSYNC.
    private final PacedWakeupController pacingController = new PacedWakeupController();

    /// Changes renderer synchronization.
    @Override public void setFramePacing(FramePacingConfig config) {
        checkOpen();
        pacingController.setFramePacing(config);
        presenter.pacing(config);
    }

    /// Interrupts the host wait.
    @Override public void requestWakeup() {
        if (pacingController.requestWakeup()) host.loop.wakeUp();
    }

    /// Returns the active frame pacing interval in nanoseconds.
    @Override public long compositionIntervalNanos() {
        return pacingController.compositionIntervalNanos(16_666_667L);
    }

    /// Computes the remaining pacing wait timeout in milliseconds for the event loop, or {@code -1L}.
    long nextWaitTimeoutMillis(long nowNanos) {
        return pacingController.nextWaitTimeoutMillis(nowNanos, state == SurfaceLifecycleState.ACTIVE, 16_666_667L);
    }

    /// Delivers at most one paced paint per event-loop iteration.
    void paint() {
        if (pacingController.consumeIfReady(System.nanoTime(), state == SurfaceLifecycleState.ACTIVE, 16_666_667L)
                && listener != null) {
            listener.onPaintRequested();
        }
    }

    /// Changes the pointer shape.
    @Override public void setCursor(CursorShape shape) { checkOpen(); host.cursor(cursor = shape); }

    /// Exposes the shared surface capabilities.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        if (type == SoftwarePresentCapability.class) return type.cast(presenter);
        if (type == HibernationCapability.class) return type.cast(this);
        if (type == IMEInputCapability.class) return type.cast(ime);
        if (type == CursorCapability.class) return type.cast(this);
        return null;
    }

    /// Tears down the presentation target before its window.
    @Override public void close() {
        host.loop.checkThread();
        if (state == SurfaceLifecycleState.CLOSED) return;
        host.windows.remove(id);
        presenter.close();
        sdl.destroyWindow(window);
        lifecycle(SurfaceLifecycleState.CLOSED);
        listener = null;
    }
}
