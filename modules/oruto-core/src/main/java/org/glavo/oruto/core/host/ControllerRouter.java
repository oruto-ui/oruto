package org.glavo.oruto.core.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import java.util.function.Consumer;
import static org.glavo.oruto.spi.controller.UINavigationAction.*;

/// Translates device-local samples into window-scoped navigation.
@NotNullByDefault
final class ControllerRouter implements ControllerListener, FrameTicker {
    /// Owning UI writer.
    private final WindowHostSession session;
    /// Per-device analog history.
    private final Map<Long, Stick> sticks = new HashMap<>();
    /// Independent sub-detent accumulators keyed by controller ID for multi-dial support.
    private final Map<Long, RotaryDetentAccumulator> rotaries = new HashMap<>();
    /// Current application observer.
    @Nullable ControllerListener observer;
    /// Default activation layout.
    ConfirmButtonPolicy policy = ConfirmButtonPolicy.SOUTH_CONFIRM;
    /// Enables built-in navigation.
    boolean enabled = true;
    /// Opt-in feedback.
    boolean haptics;
    /// Suppresses input in inactive windows.
    boolean focused = true;
    /// Last significant mouse position.
    private float mouseX, mouseY;

    /// Independent hold state and elapsed scroll time.
    @NotNullByDefault
    private static final class Stick {
        /// Unfiltered components.
        final float[] raw = new float[4];
        /// Left stick deadlines.
        final StickNavigationRepeater repeat = new StickNavigationRepeater();
        /// Filtered right stick.
        RadialDeadzone.StickSample right = new RadialDeadzone.StickSample(0, 0);
        /// Last scroll integration timestamp.
        long last;
        /// Whether another frame can change the scroll position.
        boolean scrolling() { return right.x() != 0 || right.y() != 0; }
    }

    /// Associates a single session.
    ControllerRouter(WindowHostSession session) { this.session = session; }

    /// Enforces the writer's event-phase boundary.
    void enqueue(Consumer<ControllerRouter> task) { session.input(() -> task.accept(this)); }

    /// Tracks physical movement without responding to subpixel jitter.
    void pointer(PointerKind kind, PointerAction action, float x, float y) {
        if (kind == PointerKind.TOUCH) session.modality(InputModality.TOUCH, null);
        else if (action == PointerAction.DOWN || action == PointerAction.SCROLL
                || action == PointerAction.MOVE && Math.hypot(x - mouseX, y - mouseY) >= 4) {
            mouseX = x;
            mouseY = y;
            session.modality(InputModality.MOUSE_KEYBOARD, null);
        }
    }

    /// Clears held directions and buffered rotary residues on focus or device loss.
    void reset() {
        sticks.clear();
        for (var acc : rotaries.values()) acc.reset();
        rotaries.clear();
    }

    /// Forwards discovery without changing prompts and refreshes reactive observers.
    @Override public void onConnected(ControllerInfo info) {
        session.syncConnectedControllers();
        if (observer != null) observer.onConnected(info);
    }

    /// Cancels pending repeats and clears rotary residue for the disconnected device.
    @Override public void onDisconnected(long id) {
        sticks.remove(id);
        rotaries.remove(id);
        session.syncConnectedControllers();
        if (observer != null) observer.onDisconnected(id);
        if (session.inputModality() == InputModality.GAMEPAD && session.connectedControllers().isEmpty()) {
            session.modality(InputModality.MOUSE_KEYBOARD, null);
        }
    }

    /// Forwards battery telemetry and refreshes reactive observers.
    @Override public void onBatteryChanged(long id, int percent, boolean charging) {
        session.syncConnectedControllers();
        if (observer != null) observer.onBatteryChanged(id, percent, charging);
    }

    /// Finds the originating device.
    private @Nullable ControllerInfo device(long id) {
        for (var pad : session.connectedControllers()) if (pad.id() == id) return pad;
        return null;
    }

    /// Selects the last active device's prompt family.
    private void activate(long id) {
        @Nullable var pad = device(id);
        session.modality(InputModality.GAMEPAD, pad == null ? ControllerGlyphStyle.GENERIC : pad.glyphStyle());
    }

    /// Maps physical positions without relying on printed glyphs.
    @Override public void onButtonChanged(long id, GamepadButton button, boolean pressed, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        if (pressed) activate(id);
        if (observer != null) observer.onButtonChanged(id, button, pressed, time);
        if (!pressed || !enabled) return;
        @Nullable var action = switch (button) {
            case SOUTH -> policy == ConfirmButtonPolicy.SOUTH_CONFIRM ? CONFIRM : CANCEL;
            case EAST -> policy == ConfirmButtonPolicy.EAST_CONFIRM ? CONFIRM : CANCEL;
            case WEST -> SECONDARY;
            case NORTH -> TERTIARY;
            case DPAD_UP -> UP;
            case DPAD_DOWN -> DOWN;
            case DPAD_LEFT -> LEFT;
            case DPAD_RIGHT -> RIGHT;
            case LEFT_SHOULDER -> PAGE_PREV;
            case RIGHT_SHOULDER -> PAGE_NEXT;
            case START -> MENU;
            case BACK -> VIEW;
            default -> null;
        };
        if (action != null) navigate(id, action, false, time);
    }

    /// Routes independent left and right sticks.
    @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        if (observer != null) observer.onAxisChanged(id, axis, value, time);
        int i = axis.ordinal();
        if (i >= 4) return;
        var state = sticks.computeIfAbsent(id, ignored -> new Stick());
        state.raw[i] = value;
        var sample = RadialDeadzone.apply(state.raw[i & ~1], state.raw[i | 1],
                RadialDeadzone.DEFAULT_INNER, RadialDeadzone.DEFAULT_OUTER);
        if (sample.x() != 0 || sample.y() != 0) activate(id);
        if (!enabled) return;
        if (i < 2) {
            state.repeat.update(sample.x(), sample.y(), time, (action, repeat) -> navigate(id, action, repeat, time));
        } else {
            if (!state.scrolling()) state.last = time;
            state.right = sample;
        }
    }

    /// Handles semantic-only remotes.
    @Override public void onNavigationAction(long id, UINavigationAction action, boolean repeat, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        activate(id);
        if (observer != null) observer.onNavigationAction(id, action, repeat, time);
        if (enabled) navigate(id, action, repeat, time, 1, 0f);
    }

    /// Routes high-resolution rotary encoder deltas with per-device independent accumulation.
    @Override public void onRotaryDelta(long id, float deltaDetents, float velocityDetentsPerSec, long time) {
        if (observer != null) observer.onRotaryDelta(id, deltaDetents, velocityDetentsPerSec, time);
        if (!focused || !session.acceptsNavigation() || !enabled || deltaDetents == 0f || !Float.isFinite(deltaDetents)) {
            return;
        }
        activate(id);
        var focusManager = session.runtime().focusManager();
        boolean editing = focusManager.isEditing();
        if (editing) {
            var focus = focusManager.currentFocus();
            if (focus != null && focus.widget() instanceof org.glavo.oruto.core.focus.FocusEditable editable
                    && editable.handleRotaryDelta(focus.partId(), deltaDetents)) {
                return;
            }
        }
        var acc = rotaries.computeIfAbsent(id, _ -> new RotaryDetentAccumulator());
        var accel = editing ? RotaryAcceleration.PROGRESSIVE : RotaryAcceleration.NONE;
        int steps = acc.accumulate(deltaDetents, velocityDetentsPerSec, time, accel);
        if (steps == 0) return;
        var action = steps > 0 ? STEP_NEXT : STEP_PREV;
        navigate(id, action, false, time, Math.abs(steps), deltaDetents);
    }

    /// Applies feedback only to the originating device.
    private void navigate(long id, UINavigationAction action, boolean repeat, long time) {
        navigate(id, action, repeat, time, 1, 0f);
    }

    /// Dispatches a navigation event carrying explicit step count and optional raw rotary delta.
    private void navigate(long id, UINavigationAction action, boolean repeat, long time, int stepCount, float rawDelta) {
        boolean handled = session.runtime().inputDispatcher().dispatch(
                new UINavigationEvent(action, repeat, id, time, stepCount, rawDelta));
        if (!handled && action == CANCEL) session.cancelPopup();
        if (haptics && (action == CONFIRM || !handled && (action == LEFT || action == RIGHT || action == UP || action == DOWN))) {
            @Nullable var driver = session.driverFor(id);
            if (driver != null) driver.setRumble(id, .08f, .18f, 18);
        }
    }

    /// Centered devices do not request frames.
    @Override public boolean isActive() {
        if (!enabled || sticks.isEmpty() || !session.acceptsNavigation()) return false;
        for (var stick : sticks.values()) if (stick.repeat.active() || stick.scrolling()) return true;
        return false;
    }

    /// Defers input until the propagation phase finishes.
    @Override public void tick(long frameTimeNanos) {
        enqueue(router -> {
            if (router.isActive()) router.advance(session.controllerTime());
        });
    }

    /// Integrates in the same monotonic domain as hardware events.
    private void advance(long now) {
        for (var entry : List.copyOf(sticks.entrySet())) {
            var stick = entry.getValue();
            stick.repeat.tick(now, (action, repeat) -> navigate(entry.getKey(), action, repeat, now));
            if (stick.scrolling()) {
                double distance = Math.clamp(now - stick.last, 0L, 50_000_000L) * .0000008;
                stick.last = now;
                scroll(stick.right.x() * distance, stick.right.y() * distance);
            }
        }
    }

    /// Returns whether the widget lies within the given focus scope.
    private static boolean within(Widget widget, Widget scope) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w == scope) return true;
        }
        return false;
    }

    /// Finds the nearest scroll owner or the first visible viewport.
    private void scroll(double dx, double dy) {
        var runtime = session.runtime();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        @Nullable Widget scope = frame == null ? null : runtime.focusManager().navigationRoot(frame);
        @Nullable var focus = runtime.focusManager().currentFocus();
        for (@Nullable Widget p = focus == null ? null : focus.widget(); p != null; p = p.parent()) {
            if (scroll(p, dx, dy)) return;
            if (p == scope) break;
        }
        if (frame == null) return;
        var pose = runtime.visualPose();
        for (int i = 0; i < frame.entries().size(); i++) {
            var e = frame.entries().get(i);
            if (!(e.widget() instanceof ScrollableViewport) || scope != null && !within(e.widget(), scope)) continue;
            if (!frame.visualClippedBounds(i, pose).isEmpty() && !frame.isBlocked(e.widget(), e.partId(), pose)
                    && scroll(e.widget(), dx, dy)) return;
        }
    }

    /// Clamps ordinary and virtualized viewports to the measured document.
    private static boolean scroll(Widget widget, double dx, double dy) {
        return widget instanceof ScrollableViewport viewport && viewport.scrollByClamped(dx, dy);
    }
}
