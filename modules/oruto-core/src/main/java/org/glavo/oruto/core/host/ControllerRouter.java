package org.glavo.oruto.core.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.NavigationBinding;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.focus.NavigationInputChannel;
import org.glavo.oruto.core.focus.RightStickBindingMode;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import java.util.function.Consumer;
import static org.glavo.oruto.spi.controller.UINavigationAction.*;

/// Translates device-local samples into window-scoped or device-group-scoped navigation.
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
        /// Optional independent right-stick repeater used in {@link RightStickBindingMode#NAVIGATE_WITH_R3}.
        final StickNavigationRepeater rightRepeat = new StickNavigationRepeater();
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

    /// Clears stale right-stick repeat holds after navigation bindings change.
    void onBindingsChanged() {
        for (var stick : sticks.values()) {
            stick.rightRepeat.reset();
        }
    }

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

    /// Resolves the deterministic zero-based slot among connected devices sharing {@code info.kind()}.
    private int kindSlotIndex(ControllerInfo info) {
        int slot = 0;
        var list = session.connectedControllers();
        for (int i = 0; i < list.size(); i++) {
            var pad = list.get(i);
            if (pad.id() == info.id()) return slot;
            if (pad.kind() == info.kind()) slot++;
        }
        return slot;
    }

    /// Resolves the first matching binding for {@code (controllerId, channel)}, or {@code null}.
    private @Nullable NavigationBinding resolveBinding(long id, NavigationInputChannel channel) {
        var bindings = session.navigationBindings();
        if (!bindings.hasBindings()) return null;
        @Nullable ControllerInfo info = device(id);
        if (info == null) return null;
        return bindings.resolve(info, kindSlotIndex(info), channel);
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
        if (button == GamepadButton.LEFT_SHOULDER || button == GamepadButton.RIGHT_SHOULDER) {
            var action = button == GamepadButton.LEFT_SHOULDER ? PAGE_PREV : PAGE_NEXT;
            @Nullable NavigationBinding shoulderBinding = resolveBinding(id, NavigationInputChannel.SHOULDERS);
            if (shoulderBinding != null) {
                navigate(id, action, false, time, 1, 0f,
                        shoulderBinding.group(), shoulderBinding.promoteTextInputToPrimaryFocus());
                return;
            }
            @Nullable NavigationBinding primaryBinding = resolveBinding(id, NavigationInputChannel.PRIMARY);
            navigate(id, action, false, time, 1, 0f,
                    primaryBinding == null ? null : primaryBinding.group(),
                    primaryBinding == null || primaryBinding.promoteTextInputToPrimaryFocus());
            return;
        }
        if (button == GamepadButton.RIGHT_STICK) {
            @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
            if (rightBinding != null && rightBinding.rightStickMode() == RightStickBindingMode.NAVIGATE_WITH_R3) {
                navigate(id, CONFIRM, false, time, 1, 0f,
                        rightBinding.group(), rightBinding.promoteTextInputToPrimaryFocus());
            }
            return;
        }
        @Nullable var action = switch (button) {
            case SOUTH -> policy == ConfirmButtonPolicy.SOUTH_CONFIRM ? CONFIRM : CANCEL;
            case EAST -> policy == ConfirmButtonPolicy.EAST_CONFIRM ? CONFIRM : CANCEL;
            case WEST -> SECONDARY;
            case NORTH -> TERTIARY;
            case DPAD_UP -> UP;
            case DPAD_DOWN -> DOWN;
            case DPAD_LEFT -> LEFT;
            case DPAD_RIGHT -> RIGHT;
            case START -> MENU;
            case BACK -> VIEW;
            default -> null;
        };
        if (action != null) {
            @Nullable NavigationBinding binding = resolveBinding(id, NavigationInputChannel.PRIMARY);
            navigate(id, action, false, time, 1, 0f,
                    binding == null ? null : binding.group(),
                    binding == null || binding.promoteTextInputToPrimaryFocus());
        }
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
            @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
            @Nullable NavigationGroupId group = primary == null ? null : primary.group();
            boolean promote = primary == null || primary.promoteTextInputToPrimaryFocus();
            state.repeat.update(sample.x(), sample.y(), time,
                    (action, repeat) -> navigate(id, action, repeat, time, 1, 0f, group, promote));
        } else {
            @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
            if (rightBinding != null && rightBinding.rightStickMode() == RightStickBindingMode.NAVIGATE_WITH_R3) {
                state.right = new RadialDeadzone.StickSample(0, 0);
                state.rightRepeat.update(sample.x(), sample.y(), time,
                        (action, repeat) -> navigate(id, action, repeat, time, 1, 0f,
                                rightBinding.group(), rightBinding.promoteTextInputToPrimaryFocus()));
            } else {
                state.rightRepeat.reset();
                if (!state.scrolling()) state.last = time;
                state.right = sample;
            }
        }
    }

    /// Handles semantic-only remotes.
    @Override public void onNavigationAction(long id, UINavigationAction action, boolean repeat, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        activate(id);
        if (observer != null) observer.onNavigationAction(id, action, repeat, time);
        if (!enabled) return;
        @Nullable NavigationBinding binding = resolveBinding(id, NavigationInputChannel.PRIMARY);
        navigate(id, action, repeat, time, 1, 0f,
                binding == null ? null : binding.group(),
                binding == null || binding.promoteTextInputToPrimaryFocus());
    }

    /// Routes high-resolution rotary encoder deltas with per-device independent accumulation.
    @Override public void onRotaryDelta(long id, float deltaDetents, float velocityDetentsPerSec, long time) {
        if (observer != null) observer.onRotaryDelta(id, deltaDetents, velocityDetentsPerSec, time);
        if (!focused || !session.acceptsNavigation() || !enabled || deltaDetents == 0f || !Float.isFinite(deltaDetents)) {
            return;
        }
        activate(id);
        var focusManager = session.runtime().focusManager();
        @Nullable NavigationBinding binding = resolveBinding(id, NavigationInputChannel.PRIMARY);
        @Nullable NavigationGroupId group = binding == null ? null : binding.group();
        boolean editing;
        if (group != null) {
            focusManager.validateGroupCursors();
            editing = focusManager.isGroupEditing(group);
            if (editing) {
                var target = focusManager.groupTarget(group);
                var frame = session.runtime().lastHitTestSnapshot();
                if (target != null && frame != null
                        && !frame.isBlocked(target.widget(), target.partId(), session.runtime().visualPose())
                        && target.widget() instanceof FocusEditable editable
                        && editable.handleRotaryDelta(target.partId(), deltaDetents)) {
                    return;
                }
            }
        } else {
            editing = focusManager.isEditing();
            if (editing) {
                var focus = focusManager.currentFocus();
                if (focus != null && focus.widget() instanceof FocusEditable editable
                        && editable.handleRotaryDelta(focus.partId(), deltaDetents)) {
                    return;
                }
            }
        }
        var acc = rotaries.computeIfAbsent(id, _ -> new RotaryDetentAccumulator());
        var accel = editing ? RotaryAcceleration.PROGRESSIVE : RotaryAcceleration.NONE;
        int steps = acc.accumulate(deltaDetents, velocityDetentsPerSec, time, accel);
        if (steps == 0) return;
        var action = steps > 0 ? STEP_NEXT : STEP_PREV;
        navigate(id, action, false, time, Math.abs(steps), deltaDetents,
                group, binding == null || binding.promoteTextInputToPrimaryFocus());
    }

    /// Dispatches a navigation event carrying step count, raw rotary delta, and optional target group.
    private void navigate(long id, UINavigationAction action, boolean repeat, long time,
                          int stepCount, float rawDelta, @Nullable NavigationGroupId targetGroup,
                          boolean promoteTextInput) {
        boolean handled = session.runtime().inputDispatcher().dispatch(
                new UINavigationEvent(action, repeat, id, time, stepCount, rawDelta, targetGroup),
                promoteTextInput);
        if (!handled && action == CANCEL && targetGroup == null) session.cancelPopup();
        if (haptics && (action == CONFIRM || !handled && (action == LEFT || action == RIGHT || action == UP || action == DOWN))) {
            @Nullable var driver = session.driverFor(id);
            if (driver != null) driver.setRumble(id, .08f, .18f, 18);
        }
    }

    /// Centered devices do not request frames.
    @Override public boolean isActive() {
        if (!enabled || sticks.isEmpty() || !session.acceptsNavigation()) return false;
        for (var stick : sticks.values()) {
            if (stick.repeat.active() || stick.rightRepeat.active() || stick.scrolling()) return true;
        }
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
            long id = entry.getKey();
            var stick = entry.getValue();
            @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
            @Nullable NavigationGroupId primaryGroup = primary == null ? null : primary.group();
            boolean primaryPromote = primary == null || primary.promoteTextInputToPrimaryFocus();
            stick.repeat.tick(now, (action, repeat) ->
                    navigate(id, action, repeat, now, 1, 0f, primaryGroup, primaryPromote));
            if (stick.rightRepeat.active()) {
                @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
                if (rightBinding != null && rightBinding.rightStickMode() == RightStickBindingMode.NAVIGATE_WITH_R3) {
                    stick.rightRepeat.tick(now, (action, repeat) ->
                            navigate(id, action, repeat, now, 1, 0f,
                                    rightBinding.group(), rightBinding.promoteTextInputToPrimaryFocus()));
                } else {
                    stick.rightRepeat.reset();
                }
            }
            if (stick.scrolling()) {
                double distance = Math.clamp(now - stick.last, 0L, 50_000_000L) * .0000008;
                stick.last = now;
                @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
                @Nullable NavigationGroupId scrollGroup = rightBinding != null
                        && rightBinding.rightStickMode() == RightStickBindingMode.SCROLL_VIEWPORT
                        ? rightBinding.group()
                        : null;
                scroll(stick.right.x() * distance, stick.right.y() * distance, scrollGroup);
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

    /// Finds the nearest scroll owner or the first visible viewport, restricted to {@code targetGroup} when bound.
    private void scroll(double dx, double dy, @Nullable NavigationGroupId targetGroup) {
        var runtime = session.runtime();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        @Nullable Widget scope = frame == null ? null : runtime.focusManager().navigationRoot(frame);
        if (targetGroup != null) {
            if (frame == null) return;
            var pose = runtime.visualPose();
            // Prefer a visible, unblocked ScrollableViewport inside targetGroup (and active modal trap).
            for (int i = 0; i < frame.entries().size(); i++) {
                var e = frame.entries().get(i);
                Widget w = e.widget();
                if (!(w instanceof ScrollableViewport)) continue;
                if (scope != null && !within(w, scope)) continue;
                if (!targetGroup.equals(FocusManager.navigationGroupOf(w))) continue;
                if (FocusManager.isInert(w)) continue;
                if (!frame.visualClippedBounds(i, pose).isEmpty() && !frame.isBlocked(w, e.partId(), pose)
                        && scroll(w, dx, dy)) return;
            }
            return;
        }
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
