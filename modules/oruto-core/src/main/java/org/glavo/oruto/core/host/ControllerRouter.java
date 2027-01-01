package org.glavo.oruto.core.host;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import java.util.*;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.NavigationBinding;
import org.glavo.oruto.core.focus.NavigationGroupId;
import org.glavo.oruto.core.focus.NavigationInputChannel;
import org.glavo.oruto.core.focus.RightStickBindingMode;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import java.util.function.Consumer;
import static org.glavo.oruto.spi.controller.UINavigationAction.*;

/// Translates device-local samples into raw focus-chain events and window- or group-scoped navigation.
@NotNullByDefault
final class ControllerRouter implements ControllerListener, FrameTicker {
    /// Cached enum constants for allocation-free iteration.
    private static final GamepadButton @Unmodifiable [] BUTTONS = GamepadButton.values();
    /// Cached enum constants for allocation-free iteration.
    private static final GamepadAxis @Unmodifiable [] AXES = GamepadAxis.values();
    /// D-pad direction bitmasks stored per device.
    private static final int DPAD_BIT_UP = 1, DPAD_BIT_DOWN = 2, DPAD_BIT_LEFT = 4, DPAD_BIT_RIGHT = 8;

    /// Owning UI writer.
    private final WindowHostSession session;
    /// Per-device button, analog, repeat, trigger, and rotary state.
    private final Map<Long, DeviceState> devices = new HashMap<>();
    /// Sticky zero-based player slot assignments keyed by device category so disconnects never shift peers.
    private final Map<ControllerKind, Map<Long, Integer>> stickySlots = new EnumMap<>(ControllerKind.class);
    /// Registered application controller observers.
    final java.util.List<ControllerListener> observers = new java.util.ArrayList<>();

    /// Subscribes a controller observer and returns an unsubscribe handle.
    Runnable addObserver(ControllerListener listener) {
        Objects.requireNonNull(listener, "listener");
        observers.add(listener);
        return () -> observers.remove(listener);
    }

    /// Dispatches one event callback to a snapshot of registered observers.
    private void notifyObservers(java.util.function.Consumer<ControllerListener> action) {
        if (observers.isEmpty()) return;
        for (var listener : List.copyOf(observers)) {
            action.accept(listener);
        }
    }
    /// Default activation layout policy.
    ConfirmButtonPolicy policy = ConfirmButtonPolicy.AUTO_BY_GLYPH;
    /// Deadzone, repeat, trigger hysteresis, and scroll-curve tuning profile.
    ControllerInputProfile profile = ControllerInputProfile.DEFAULT;
    /// Enables built-in navigation.
    boolean enabled = true;
    /// Opt-in tactile feedback.
    boolean haptics;
    /// Suppresses input in inactive windows.
    boolean focused = true;
    /// Last active controller ID used by single-argument haptic calls.
    private long lastActiveControllerId = -1L;
    /// Controller ID that last entered primary edit mode, or {@code -1L} when none.
    private long primaryEditOwnerId = -1L;
    /// Prevents reentrant synthesis during focus-loss resets.
    private boolean resetting;
    /// Last significant mouse position.
    private float mouseX, mouseY;

    /// Per-device digital/analog snapshot, repeaters, trigger hysteresis, and rotary residue.
    @NotNullByDefault
    private static final class DeviceState {
        /// Cached descriptor so disconnect cleanup still resolves bindings after driver removal.
        @Nullable ControllerInfo info;
        /// Current raw-axis values indexed by {@link GamepadAxis#ordinal()}.
        final float[] raw = new float[6];
        /// Current immutable snapshot exposed to raw listeners and session queries.
        GamepadState state;
        /// Left-stick directional repeater.
        StickNavigationRepeater stickRepeat;
        /// D-pad directional repeater matching left-stick timing.
        StickNavigationRepeater dpadRepeat;
        /// Optional independent right-stick repeater used in {@link RightStickBindingMode#NAVIGATE_WITH_R3}.
        StickNavigationRepeater rightRepeat;
        /// Independent sub-detent accumulator for rotary encoders.
        final RotaryDetentAccumulator rotary = new RotaryDetentAccumulator();
        /// Bitmask of currently held D-pad directions.
        int dpadMask;
        /// Direction currently held by the D-pad repeater (for deduplicating simultaneous left-stick holds).
        @Nullable UINavigationAction activeDpadDirection;
        /// Filtered right stick sample.
        RadialDeadzone.StickSample right = new RadialDeadzone.StickSample(0f, 0f);
        /// Trigger digital hysteresis latches.
        boolean leftTriggerPressed, rightTriggerPressed;
        /// Last scroll integration timestamp.
        long last;
        /// Viewports scrolled during the current right-stick gesture, settled when the stick returns to neutral.
        final List<ScrollableViewport> activeScrollViewports = new ArrayList<>(2);

        /// Creates neutral state configured from {@code profile}.
        DeviceState(long controllerId, ControllerInputProfile profile) {
            this.state = GamepadState.neutral(controllerId, 0L);
            this.stickRepeat = createStickRepeater(profile);
            this.dpadRepeat = createDpadRepeater(profile);
            this.rightRepeat = createStickRepeater(profile);
        }

        /// Rebuilds repeaters when the active {@link ControllerInputProfile} changes.
        void applyProfile(ControllerInputProfile profile) {
            this.stickRepeat = createStickRepeater(profile);
            this.dpadRepeat = createDpadRepeater(profile);
            this.rightRepeat = createStickRepeater(profile);
        }

        /// Whether another frame tick can emit repeats or integrate scroll.
        boolean active() {
            return stickRepeat.active() || dpadRepeat.active() || rightRepeat.active() || scrolling();
        }

        /// Whether the filtered right stick is displaced beyond its deadzone.
        boolean scrolling() {
            return right.x() != 0f || right.y() != 0f;
        }
    }

    /// Creates a stick repeater using the profile's repeat timing.
    private static StickNavigationRepeater createStickRepeater(ControllerInputProfile profile) {
        return new StickNavigationRepeater(0.55f, 0.35f,
                profile.repeatInitialDelayNanos(), profile.repeatIntervalNanos());
    }

    /// Creates a D-pad repeater using the profile's repeat timing.
    private static StickNavigationRepeater createDpadRepeater(ControllerInputProfile profile) {
        return new StickNavigationRepeater(0.5f, 0.25f,
                profile.repeatInitialDelayNanos(), profile.repeatIntervalNanos());
    }

    /// Associates a single session.
    ControllerRouter(WindowHostSession session) {
        this.session = session;
    }

    /// Replaces the active tuning profile and resets repeat timers cleanly.
    void setProfile(ControllerInputProfile next) {
        this.profile = Objects.requireNonNull(next, "profile");
        for (var dev : devices.values()) {
            dev.applyProfile(next);
            dev.activeDpadDirection = null;
        }
    }

    /// Returns the latest immutable state snapshot for {@code controllerId}, if known.
    @Nullable GamepadState state(long controllerId) {
        @Nullable var dev = devices.get(controllerId);
        return dev == null ? null : dev.state;
    }

    /// Enforces the writer's event-phase boundary.
    void enqueue(Consumer<ControllerRouter> task) {
        session.input(() -> task.accept(this));
    }

    /// Clears stale right-stick repeat holds after navigation bindings change.
    void onBindingsChanged() {
        for (var dev : devices.values()) {
            dev.rightRepeat.reset();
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

    /// Synthesizes release and neutral-axis transitions for all active devices and clears held repeaters
    /// without altering sticky player slot assignments.
    void reset() {
        if (resetting) return;
        resetting = true;
        try {
            long now = session.controllerTime();
            for (var entry : List.copyOf(devices.entrySet())) {
                synthesizeNeutral(entry.getKey(), entry.getValue(), now, true);
            }
            primaryEditOwnerId = -1L;
        } finally {
            resetting = false;
        }
    }

    /// Clears all sticky slots during full session teardown.
    void clearSlots() {
        stickySlots.clear();
        devices.clear();
        lastActiveControllerId = -1L;
        primaryEditOwnerId = -1L;
    }

    /// Synthesizes button-up and zero-axis notifications for every non-neutral control on {@code dev}.
    private void synthesizeNeutral(long id, DeviceState dev, long now, boolean dispatchRaw) {
        GamepadState previous = dev.state;
        int pressedMask = previous.buttonMask();
        float[] previousAxes = dev.raw.clone();
        dev.stickRepeat.reset();
        dev.dpadRepeat.reset();
        dev.rightRepeat.reset();
        dev.activeDpadDirection = null;
        dev.dpadMask = 0;
        dev.right = new RadialDeadzone.StickSample(0f, 0f);
        endActiveScroll(dev);
        dev.leftTriggerPressed = false;
        dev.rightTriggerPressed = false;
        dev.rotary.reset();
        Arrays.fill(dev.raw, 0f);
        GamepadState neutral = GamepadState.neutral(id, now);
        dev.state = neutral;
        if (pressedMask == 0 && allZero(previousAxes)) return;
        boolean canDispatchRaw = dispatchRaw && session.runtime().root() != null
                && session.runtime().lastHitTestSnapshot() != null;
        for (var button : BUTTONS) {
            if ((pressedMask & (1 << button.ordinal())) == 0) continue;
            if (canDispatchRaw) {
                session.runtime().inputDispatcher().dispatch(
                        new GamepadButtonEvent(id, button, false, false, neutral, now));
            }
            notifyObservers(o -> o.onButtonChanged(id, button, false, now));
        }
        for (var axis : AXES) {
            float prev = previousAxes[axis.ordinal()];
            if (prev == 0f) continue;
            if (canDispatchRaw) {
                session.runtime().inputDispatcher().dispatch(
                        new GamepadAxisEvent(id, axis, 0f, -prev, neutral, now));
            }
            notifyObservers(o -> o.onAxisChanged(id, axis, 0f, now));
        }
    }

    /// Returns whether every element of {@code values} is exactly zero.
    private static boolean allZero(float[] values) {
        for (float v : values) {
            if (v != 0f) return false;
        }
        return true;
    }

    /// Assigns the lowest vacant sticky slot for {@code info.kind()} and notifies observers.
    @Override public void onConnected(ControllerInfo info) {
        assignSlot(info);
        var dev = devices.computeIfAbsent(info.id(), id -> new DeviceState(id, profile));
        dev.info = info;
        session.syncConnectedControllers();
        notifyObservers(o -> o.onConnected(info));
    }

    /// Releases held inputs, exits edit mode owned by this device, frees its sticky slot without
    /// compacting other players, and updates modality when the last device leaves.
    @Override public void onDisconnected(long id) {
        long now = session.controllerTime();
        @Nullable var dev = devices.get(id);
        @Nullable var disconnectedInfo = dev != null && dev.info != null ? dev.info : device(id);
        @Nullable Set<NavigationGroupId> boundGroups = collectBoundGroups(disconnectedInfo);
        devices.remove(id);
        if (dev != null) {
            synthesizeNeutral(id, dev, now, focused && session.acceptsNavigation());
        }
        if (lastActiveControllerId == id) lastActiveControllerId = -1L;
        var focusManager = session.runtime().focusManager();
        if (primaryEditOwnerId == id) {
            primaryEditOwnerId = -1L;
            focusManager.exitEditMode();
        }
        releaseSlot(id);
        session.syncConnectedControllers();
        if (boundGroups != null && !boundGroups.isEmpty()) {
            for (var group : boundGroups) {
                focusManager.exitGroupEditMode(group);
                if (!anyDeviceBoundToGroup(group)) {
                    focusManager.clearGroupCursor(group);
                }
            }
        }
        notifyObservers(o -> o.onDisconnected(id));
        if (session.inputModality() == InputModality.GAMEPAD && session.connectedControllers().isEmpty()) {
            session.modality(InputModality.MOUSE_KEYBOARD, null);
        }
    }

    /// Forwards battery telemetry and refreshes reactive observers.
    @Override public void onBatteryChanged(long id, int percent, boolean charging) {
        session.syncConnectedControllers();
        notifyObservers(o -> o.onBatteryChanged(id, percent, charging));
    }

    /// Collects all navigation groups currently matched by {@code info}.
    private @Nullable Set<NavigationGroupId> collectBoundGroups(@Nullable ControllerInfo info) {
        var bindings = session.navigationBindings();
        if (info == null || !bindings.hasBindings()) return null;
        int slot = slotFor(info);
        @Nullable Set<NavigationGroupId> result = null;
        for (var channel : NavigationInputChannel.values()) {
            @Nullable var b = bindings.resolve(info, slot, channel);
            if (b != null) {
                if (result == null) result = new LinkedHashSet<>();
                result.add(b.group());
            }
        }
        return result;
    }

    /// Reports whether any currently connected device still resolves to {@code group}.
    private boolean anyDeviceBoundToGroup(NavigationGroupId group) {
        var bindings = session.navigationBindings();
        if (!bindings.hasBindings()) return false;
        for (var info : session.connectedControllers()) {
            int slot = slotFor(info);
            for (var channel : NavigationInputChannel.values()) {
                @Nullable var b = bindings.resolve(info, slot, channel);
                if (b != null && b.group().equals(group)) return true;
            }
        }
        return false;
    }

    /// Finds the originating device descriptor.
    private @Nullable ControllerInfo device(long id) {
        for (var pad : session.connectedControllers()) if (pad.id() == id) return pad;
        return null;
    }

    /// Assigns the lowest unused zero-based sticky slot for {@code info.kind()}.
    private int assignSlot(ControllerInfo info) {
        var byId = stickySlots.computeIfAbsent(info.kind(), _ -> new HashMap<>());
        @Nullable Integer existing = byId.get(info.id());
        if (existing != null) return existing;
        int candidate = 0;
        while (byId.containsValue(candidate)) candidate++;
        byId.put(info.id(), candidate);
        return candidate;
    }

    /// Removes a disconnected device from its sticky slot without renumbering peers.
    private void releaseSlot(long id) {
        for (var byId : stickySlots.values()) {
            byId.remove(id);
        }
    }

    /// Returns the sticky slot index for {@code info}, assigning one lazily if needed.
    private int slotFor(ControllerInfo info) {
        return assignSlot(info);
    }

    /// Caches {@code info} on {@code dev} so disconnect cleanup can still inspect bindings after driver removal.
    private @Nullable ControllerInfo cacheInfo(DeviceState dev, long id) {
        if (dev.info != null) return dev.info;
        @Nullable var found = device(id);
        if (found != null) dev.info = found;
        return found;
    }

    /// Notifies viewports scrolled during the current right-stick gesture that the stick returned to neutral.
    private static void endActiveScroll(DeviceState dev) {
        if (dev.activeScrollViewports.isEmpty()) return;
        var list = List.copyOf(dev.activeScrollViewports);
        dev.activeScrollViewports.clear();
        for (var viewport : list) {
            viewport.onUserScrollEnd();
        }
    }

    /// Resolves the first matching binding for {@code (controllerId, channel)}, or {@code null}.
    private @Nullable NavigationBinding resolveBinding(long id, NavigationInputChannel channel) {
        var bindings = session.navigationBindings();
        if (!bindings.hasBindings()) return null;
        @Nullable ControllerInfo info = device(id);
        if (info == null) return null;
        return bindings.resolve(info, slotFor(info), channel);
    }

    /// Resolves the effective glyph style for {@code id}.
    private ControllerGlyphStyle glyphStyle(long id) {
        @Nullable var pad = device(id);
        return pad == null ? ControllerGlyphStyle.GENERIC : pad.glyphStyle();
    }

    /// Resolves the originating device kind for {@code id}.
    private ControllerKind deviceKind(long id) {
        @Nullable var pad = device(id);
        return pad == null ? ControllerKind.GAMEPAD : pad.kind();
    }

    /// Selects the last active device's prompt family.
    private void activate(long id) {
        lastActiveControllerId = id;
        session.modality(InputModality.GAMEPAD, glyphStyle(id));
    }

    /// Triggers a semantic haptic cue on {@code id} when haptics are enabled.
    boolean triggerHaptic(long id, HapticCue cue) {
        Objects.requireNonNull(cue, "cue");
        @Nullable var driver = session.driverFor(id);
        if (driver == null) return false;
        return driver.setRumble(id, cue.lowFrequency(), cue.highFrequency(), cue.durationMillis());
    }

    /// Triggers a semantic haptic cue on the last active controller, if any.
    boolean triggerHaptic(HapticCue cue) {
        Objects.requireNonNull(cue, "cue");
        if (lastActiveControllerId >= 0L && triggerHaptic(lastActiveControllerId, cue)) return true;
        var list = session.connectedControllers();
        if (list.isEmpty()) return false;
        return triggerHaptic(list.getFirst().id(), cue);
    }

    /// Routes raw button transitions before synthesizing UI navigation and D-pad hold repeats.
    @Override public void onButtonChanged(long id, GamepadButton button, boolean pressed, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        var dev = devices.computeIfAbsent(id, k -> new DeviceState(k, profile));
        cacheInfo(dev, id);
        dev.state = dev.state.withButton(button, pressed, time);
        if (pressed) activate(id);
        boolean consumed = session.runtime().inputDispatcher().dispatch(
                new GamepadButtonEvent(id, button, pressed, false, dev.state, time));
        notifyObservers(o -> o.onButtonChanged(id, button, pressed, time));
        if (consumed || !enabled) return;
        var kind = deviceKind(id);
        if (isDpadButton(button)) {
            updateDpad(id, dev, button, pressed, time, kind);
            return;
        }
        NavigationActionPhase phase = pressed ? NavigationActionPhase.PRESSED : NavigationActionPhase.RELEASED;
        if (button == GamepadButton.LEFT_SHOULDER || button == GamepadButton.RIGHT_SHOULDER) {
            var action = button == GamepadButton.LEFT_SHOULDER ? PAGE_PREV : PAGE_NEXT;
            @Nullable NavigationBinding shoulderBinding = resolveBinding(id, NavigationInputChannel.SHOULDERS);
            if (shoulderBinding != null) {
                navigate(id, action, phase, time, 1, 0f,
                        shoulderBinding.group(), shoulderBinding.promoteTextInputToPrimaryFocus(), kind);
                return;
            }
            @Nullable NavigationBinding primaryBinding = resolveBinding(id, NavigationInputChannel.PRIMARY);
            navigate(id, action, phase, time, 1, 0f,
                    primaryBinding == null ? null : primaryBinding.group(),
                    primaryBinding == null || primaryBinding.promoteTextInputToPrimaryFocus(), kind);
            return;
        }
        if (button == GamepadButton.RIGHT_STICK) {
            @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
            if (rightBinding != null && rightBinding.rightStickMode() == RightStickBindingMode.NAVIGATE_WITH_R3) {
                navigate(id, CONFIRM, phase, time, 1, 0f,
                        rightBinding.group(), rightBinding.promoteTextInputToPrimaryFocus(), kind);
            }
            return;
        }
        var effectivePolicy = policy.resolve(glyphStyle(id));
        @Nullable var action = switch (button) {
            case SOUTH -> effectivePolicy == ConfirmButtonPolicy.SOUTH_CONFIRM ? CONFIRM : CANCEL;
            case EAST -> effectivePolicy == ConfirmButtonPolicy.EAST_CONFIRM ? CONFIRM : CANCEL;
            case WEST -> SECONDARY;
            case NORTH -> TERTIARY;
            case START -> MENU;
            case BACK -> VIEW;
            default -> null;
        };
        if (action != null) {
            @Nullable NavigationBinding binding = resolveBinding(id, NavigationInputChannel.PRIMARY);
            navigate(id, action, phase, time, 1, 0f,
                    binding == null ? null : binding.group(),
                    binding == null || binding.promoteTextInputToPrimaryFocus(), kind);
        }
    }

    /// Reports whether {@code button} belongs to the directional pad.
    private static boolean isDpadButton(GamepadButton button) {
        return switch (button) {
            case DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT -> true;
            default -> false;
        };
    }

    /// Updates D-pad mask and drives immediate press, hold-to-repeat, and release phases.
    private void updateDpad(long id, DeviceState dev, GamepadButton button, boolean pressed,
                            long time, ControllerKind kind) {
        int bit = switch (button) {
            case DPAD_UP -> DPAD_BIT_UP;
            case DPAD_DOWN -> DPAD_BIT_DOWN;
            case DPAD_LEFT -> DPAD_BIT_LEFT;
            default -> DPAD_BIT_RIGHT;
        };
        if (pressed) {
            // Re-arm if a synthetic caller emits a duplicate press edge without an intervening release.
            if ((dev.dpadMask & bit) != 0) dev.dpadRepeat.reset();
            dev.dpadMask |= bit;
        } else {
            dev.dpadMask &= ~bit;
        }
        @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
        @Nullable NavigationGroupId group = primary == null ? null : primary.group();
        boolean promote = primary == null || primary.promoteTextInputToPrimaryFocus();
        if (!pressed) {
            var releasedAction = switch (button) {
                case DPAD_UP -> UP;
                case DPAD_DOWN -> DOWN;
                case DPAD_LEFT -> LEFT;
                default -> RIGHT;
            };
            navigate(id, releasedAction, NavigationActionPhase.RELEASED, time, 1, 0f, group, promote, kind);
        }
        float dx = ((dev.dpadMask & DPAD_BIT_RIGHT) != 0 ? 1f : 0f)
                - ((dev.dpadMask & DPAD_BIT_LEFT) != 0 ? 1f : 0f);
        float dy = ((dev.dpadMask & DPAD_BIT_DOWN) != 0 ? 1f : 0f)
                - ((dev.dpadMask & DPAD_BIT_UP) != 0 ? 1f : 0f);
        dev.dpadRepeat.update(dx, dy, time, (action, repeat) -> {
            dev.activeDpadDirection = action;
            navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                    time, 1, 0f, group, promote, kind);
        });
        if (!dev.dpadRepeat.active()) dev.activeDpadDirection = null;
    }

    /// Routes independent left stick, right stick, and analog triggers with raw event precedence.
    @Override public void onAxisChanged(long id, GamepadAxis axis, float value, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        var dev = devices.computeIfAbsent(id, k -> new DeviceState(k, profile));
        cacheInfo(dev, id);
        int i = axis.ordinal();
        float prevRaw = dev.raw[i];
        float clamped = axis == GamepadAxis.LEFT_TRIGGER || axis == GamepadAxis.RIGHT_TRIGGER
                ? Math.clamp(Float.isFinite(value) ? value : 0f, 0f, 1f)
                : Math.clamp(Float.isFinite(value) ? value : 0f, -1f, 1f);
        dev.raw[i] = clamped;
        dev.state = dev.state.withAxis(axis, clamped, time);
        boolean consumed = session.runtime().inputDispatcher().dispatch(
                new GamepadAxisEvent(id, axis, clamped, clamped - prevRaw, dev.state, time));
        notifyObservers(o -> o.onAxisChanged(id, axis, clamped, time));
        var kind = deviceKind(id);
        if (i >= 4) {
            if (consumed) return;
            float filtered = RadialDeadzone.applyTrigger(clamped, RadialDeadzone.DEFAULT_TRIGGER_DEADZONE);
            if (filtered >= profile.modalityWakeDeadzone()) activate(id);
            if (!enabled) return;
            boolean isLeft = axis == GamepadAxis.LEFT_TRIGGER;
            boolean wasPressed = isLeft ? dev.leftTriggerPressed : dev.rightTriggerPressed;
            if (!wasPressed && filtered >= profile.triggerPressThreshold()) {
                if (isLeft) dev.leftTriggerPressed = true;
                else dev.rightTriggerPressed = true;
                @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
                navigate(id, isLeft ? PAGE_PREV : PAGE_NEXT, NavigationActionPhase.PRESSED, time, 1, filtered,
                        primary == null ? null : primary.group(),
                        primary == null || primary.promoteTextInputToPrimaryFocus(), kind);
            } else if (wasPressed && filtered <= profile.triggerReleaseThreshold()) {
                if (isLeft) dev.leftTriggerPressed = false;
                else dev.rightTriggerPressed = false;
                @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
                navigate(id, isLeft ? PAGE_PREV : PAGE_NEXT, NavigationActionPhase.RELEASED, time, 1, filtered,
                        primary == null ? null : primary.group(),
                        primary == null || primary.promoteTextInputToPrimaryFocus(), kind);
            }
            return;
        }
        float rawX = dev.raw[i & ~1];
        float rawY = dev.raw[i | 1];
        float deadzone = i < 2 ? profile.leftStickDeadzone() : profile.rightStickDeadzone();
        var sample = RadialDeadzone.apply(rawX, rawY, deadzone, RadialDeadzone.DEFAULT_OUTER);
        if (consumed) {
            if (i < 2) dev.stickRepeat.reset();
            else {
                dev.rightRepeat.reset();
                dev.right = new RadialDeadzone.StickSample(0f, 0f);
                endActiveScroll(dev);
            }
            return;
        }
        if (Math.hypot(rawX, rawY) >= profile.modalityWakeDeadzone()) activate(id);
        if (!enabled) return;
        if (i < 2) {
            @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
            @Nullable NavigationGroupId group = primary == null ? null : primary.group();
            boolean promote = primary == null || primary.promoteTextInputToPrimaryFocus();
            dev.stickRepeat.update(sample.x(), sample.y(), time, (action, repeat) -> {
                if (dev.activeDpadDirection == action) return;
                navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                        time, 1, 0f, group, promote, kind);
            });
        } else {
            @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
            if (rightBinding != null && rightBinding.rightStickMode() == RightStickBindingMode.NAVIGATE_WITH_R3) {
                dev.right = new RadialDeadzone.StickSample(0f, 0f);
                endActiveScroll(dev);
                dev.rightRepeat.update(sample.x(), sample.y(), time, (action, repeat) ->
                        navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                                time, 1, 0f, rightBinding.group(),
                                rightBinding.promoteTextInputToPrimaryFocus(), kind));
            } else {
                dev.rightRepeat.reset();
                boolean wasScrolling = dev.scrolling();
                if (!wasScrolling) dev.last = time;
                dev.right = sample;
                if (wasScrolling && !dev.scrolling()) {
                    endActiveScroll(dev);
                }
            }
        }
    }

    /// Handles semantic-only remotes.
    @Override public void onNavigationAction(long id, UINavigationAction action, boolean repeat, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        activate(id);
        notifyObservers(o -> o.onNavigationAction(id, action, repeat, time));
        if (!enabled) return;
        @Nullable NavigationBinding binding = resolveBinding(id, NavigationInputChannel.PRIMARY);
        navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                time, 1, 0f, binding == null ? null : binding.group(),
                binding == null || binding.promoteTextInputToPrimaryFocus(), deviceKind(id));
    }

    /// Routes high-resolution rotary encoder deltas with per-device independent accumulation.
    @Override public void onRotaryDelta(long id, float deltaDetents, float velocityDetentsPerSec, long time) {
        if (!focused || !session.acceptsNavigation()) return;
        var dev = devices.computeIfAbsent(id, k -> new DeviceState(k, profile));
        cacheInfo(dev, id);
        notifyObservers(o -> o.onRotaryDelta(id, deltaDetents, velocityDetentsPerSec, time));
        if (!enabled || deltaDetents == 0f || !Float.isFinite(deltaDetents)) return;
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
                @Nullable var editable = target == null ? null : target.widget().resolvedFocusEditable();
                if (target != null && frame != null
                        && !frame.isBlocked(target.widget(), target.partId(), session.runtime().visualPose())
                        && editable != null
                        && editable.handleRotaryDelta(target.partId(), deltaDetents)) {
                    if (haptics) triggerHaptic(id, HapticCue.EDIT_TICK);
                    return;
                }
            }
        } else {
            editing = focusManager.isEditing();
            if (editing) {
                var focus = focusManager.currentFocus();
                @Nullable var editable = focus == null ? null : focus.widget().resolvedFocusEditable();
                if (focus != null && editable != null
                        && editable.handleRotaryDelta(focus.partId(), deltaDetents)) {
                    if (haptics) triggerHaptic(id, HapticCue.EDIT_TICK);
                    return;
                }
            }
        }
        var accel = editing ? RotaryAcceleration.PROGRESSIVE : RotaryAcceleration.NONE;
        int steps = dev.rotary.accumulate(deltaDetents, velocityDetentsPerSec, time, accel);
        if (steps == 0) return;
        var action = steps > 0 ? STEP_NEXT : STEP_PREV;
        navigate(id, action, NavigationActionPhase.PRESSED, time, Math.abs(steps), deltaDetents,
                group, binding == null || binding.promoteTextInputToPrimaryFocus(), deviceKind(id));
    }

    /// Dispatches a navigation event carrying phase, step count, rotary delta, device kind, and optional group.
    private void navigate(long id, UINavigationAction action, NavigationActionPhase phase, long time,
                          int stepCount, float rawDelta, @Nullable NavigationGroupId targetGroup,
                          boolean promoteTextInput, ControllerKind sourceKind) {
        var focusManager = session.runtime().focusManager();
        boolean wasEditing = focusManager.isEditing();
        boolean handled = session.runtime().inputDispatcher().dispatch(
                new UINavigationEvent(action, phase == NavigationActionPhase.REPEAT, id, time,
                        stepCount, rawDelta, targetGroup, phase, sourceKind),
                promoteTextInput);
        boolean isEditing = focusManager.isEditing();
        if (targetGroup == null) {
            if (!wasEditing && isEditing) primaryEditOwnerId = id;
            else if (!isEditing && primaryEditOwnerId == id) primaryEditOwnerId = -1L;
        }
        if (phase != NavigationActionPhase.RELEASED) {
            if (!handled && action == CANCEL && targetGroup == null) {
                handled = session.dispatchBack();
            }
            if (haptics) {
                if (action == CONFIRM && handled) {
                    triggerHaptic(id, HapticCue.CONFIRM);
                } else if (action == CANCEL && handled) {
                    triggerHaptic(id, HapticCue.CANCEL);
                } else if (!handled && (action == LEFT || action == RIGHT || action == UP || action == DOWN)) {
                    triggerHaptic(id, HapticCue.BOUNDARY_HIT);
                } else if ((action == STEP_PREV || action == STEP_NEXT) && isEditing && handled) {
                    triggerHaptic(id, HapticCue.EDIT_TICK);
                }
            }
        }
    }

    /// Centered devices do not request frames.
    @Override public boolean isActive() {
        if (!enabled || devices.isEmpty() || !session.acceptsNavigation()) return false;
        for (var dev : devices.values()) {
            if (dev.active()) return true;
        }
        return false;
    }

    /// Defers input until the propagation phase finishes.
    @Override public void tick(long frameTimeNanos) {
        enqueue(router -> {
            if (router.isActive()) router.advance(session.controllerTime());
        });
    }

    /// Integrates repeats and scrolling in the same monotonic domain as hardware events.
    private void advance(long now) {
        for (var entry : List.copyOf(devices.entrySet())) {
            long id = entry.getKey();
            var dev = entry.getValue();
            var kind = deviceKind(id);
            @Nullable NavigationBinding primary = resolveBinding(id, NavigationInputChannel.PRIMARY);
            @Nullable NavigationGroupId primaryGroup = primary == null ? null : primary.group();
            boolean primaryPromote = primary == null || primary.promoteTextInputToPrimaryFocus();
            dev.dpadRepeat.tick(now, (action, repeat) -> {
                dev.activeDpadDirection = action;
                navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                        now, 1, 0f, primaryGroup, primaryPromote, kind);
            });
            if (!dev.dpadRepeat.active()) dev.activeDpadDirection = null;
            dev.stickRepeat.tick(now, (action, repeat) -> {
                if (dev.activeDpadDirection == action) return;
                navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                        now, 1, 0f, primaryGroup, primaryPromote, kind);
            });
            if (dev.rightRepeat.active()) {
                @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
                if (rightBinding != null && rightBinding.rightStickMode() == RightStickBindingMode.NAVIGATE_WITH_R3) {
                    dev.rightRepeat.tick(now, (action, repeat) ->
                            navigate(id, action, repeat ? NavigationActionPhase.REPEAT : NavigationActionPhase.PRESSED,
                                    now, 1, 0f, rightBinding.group(),
                                    rightBinding.promoteTextInputToPrimaryFocus(), kind));
                } else {
                    dev.rightRepeat.reset();
                }
            }
            if (dev.scrolling()) {
                double dtSec = Math.clamp(now - dev.last, 0L, 50_000_000L) / 1_000_000_000.0;
                dev.last = now;
                double maxSpeed = profile.rightStickMaxScrollSpeedDpPerSec();
                double exp = profile.rightStickScrollExponent();
                double sx = Math.copySign(Math.pow(Math.abs(dev.right.x()), exp), dev.right.x()) * maxSpeed * dtSec;
                double sy = Math.copySign(Math.pow(Math.abs(dev.right.y()), exp), dev.right.y()) * maxSpeed * dtSec;
                @Nullable NavigationBinding rightBinding = resolveBinding(id, NavigationInputChannel.RIGHT_STICK);
                @Nullable NavigationGroupId scrollGroup = rightBinding != null
                        && rightBinding.rightStickMode() == RightStickBindingMode.SCROLL_VIEWPORT
                        ? rightBinding.group()
                        : null;
                scroll(dev, sx, sy, scrollGroup);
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

    /// Scrolls X and Y independently along eligible ancestor viewports, respecting {@code canUserScroll()}
    /// and {@code scrollChaining()}, falling back to the largest visible unblocked viewport by clipped area.
    private void scroll(DeviceState dev, double dx, double dy, @Nullable NavigationGroupId targetGroup) {
        var runtime = session.runtime();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        @Nullable Widget scope = frame == null ? null : runtime.focusManager().navigationRoot(frame);
        if (targetGroup != null) {
            if (frame == null) return;
            var pose = runtime.visualPose();
            @Nullable ScrollableViewport best = findLargestViewport(frame, scope, targetGroup, pose, dx, dy);
            if (best != null) {
                if (applyAxisScroll(dev, best, dx, 0d) | applyAxisScroll(dev, best, 0d, dy)) return;
            }
            return;
        }
        boolean xDone = dx == 0d;
        boolean yDone = dy == 0d;
        boolean xBlocked = false;
        boolean yBlocked = false;
        @Nullable var focus = runtime.focusManager().currentFocus();
        for (@Nullable Widget p = focus == null ? null : focus.widget(); p != null && !(xDone && yDone); p = p.parent()) {
            if (p instanceof ScrollableViewport vp && vp.canUserScroll()) {
                if (!xDone && !xBlocked) {
                    if (applyAxisScroll(dev, vp, dx, 0d)) xDone = true;
                    else if (!vp.scrollChaining()) xBlocked = true;
                }
                if (!yDone && !yBlocked) {
                    if (applyAxisScroll(dev, vp, 0d, dy)) yDone = true;
                    else if (!vp.scrollChaining()) yBlocked = true;
                }
            }
            if (p == scope) break;
        }
        if ((xDone || xBlocked) && (yDone || yBlocked) || frame == null) return;
        var pose = runtime.visualPose();
        if (!xDone && !xBlocked) {
            @Nullable ScrollableViewport bestX = findLargestViewport(frame, scope, null, pose, dx, 0d);
            if (bestX != null) applyAxisScroll(dev, bestX, dx, 0d);
        }
        if (!yDone && !yBlocked) {
            @Nullable ScrollableViewport bestY = findLargestViewport(frame, scope, null, pose, 0d, dy);
            if (bestY != null) applyAxisScroll(dev, bestY, 0d, dy);
        }
    }

    /// Selects the largest visible, unblocked, user-scrollable viewport capable of consuming {@code (dx, dy)}.
    private static @Nullable ScrollableViewport findLargestViewport(
            HitTestSnapshot frame, @Nullable Widget scope, @Nullable NavigationGroupId targetGroup,
            org.glavo.oruto.scene.composition.EvaluatedPose pose, double dx, double dy) {
        @Nullable ScrollableViewport best = null;
        double bestArea = 0d;
        var entries = frame.entries();
        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            Widget w = e.widget();
            if (!(w instanceof ScrollableViewport vp) || !vp.canUserScroll()) continue;
            if (scope != null && !within(w, scope)) continue;
            if (targetGroup != null && !targetGroup.equals(FocusManager.navigationGroupOf(w))) continue;
            if (FocusManager.isInert(w) || frame.isBlocked(w, e.partId(), pose)) continue;
            boolean canMove = (dx != 0d && vp.canAcceptChainedScroll(org.glavo.oruto.core.scroll.ScrollAxis.HORIZONTAL, dx))
                    || (dy != 0d && vp.canAcceptChainedScroll(org.glavo.oruto.core.scroll.ScrollAxis.VERTICAL, dy));
            if (!canMove) continue;
            var clipped = frame.visualClippedBounds(i, pose);
            if (clipped.isEmpty()) continue;
            double area = (double) clipped.width() * clipped.height();
            if (area > bestArea) {
                bestArea = area;
                best = vp;
            }
        }
        return best;
    }

    /// Applies one axis delta to {@code vp} and records it for {@link ScrollableViewport#onUserScrollEnd()}.
    private static boolean applyAxisScroll(DeviceState dev, ScrollableViewport vp, double dx, double dy) {
        if (!vp.canUserScroll() || !vp.scrollByClamped(dx, dy)) return false;
        if (!dev.activeScrollViewports.contains(vp)) {
            dev.activeScrollViewports.add(vp);
        }
        return true;
    }
}
