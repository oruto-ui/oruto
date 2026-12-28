package org.glavo.oruto.platform.android.internal;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerListener;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Bridges Android gamepad button and motion axis events into [ControllerCapability].
@NotNullByDefault
public final class AndroidControllers implements ControllerCapability {
    /// Android `AMOTION_EVENT_AXIS_X`.
    public static final int AXIS_X = 0;
    /// Android `AMOTION_EVENT_AXIS_Y`.
    public static final int AXIS_Y = 1;
    /// Android `AMOTION_EVENT_AXIS_Z` (right stick X).
    public static final int AXIS_Z = 11;
    /// Android `AMOTION_EVENT_AXIS_RZ` (right stick Y).
    public static final int AXIS_RZ = 14;
    /// Android `AMOTION_EVENT_AXIS_HAT_X`.
    public static final int AXIS_HAT_X = 15;
    /// Android `AMOTION_EVENT_AXIS_HAT_Y`.
    public static final int AXIS_HAT_Y = 16;
    /// Android `AMOTION_EVENT_AXIS_LTRIGGER`.
    public static final int AXIS_LTRIGGER = 17;
    /// Android `AMOTION_EVENT_AXIS_RTRIGGER`.
    public static final int AXIS_RTRIGGER = 18;
    /// Android `AMOTION_EVENT_AXIS_GAS`.
    public static final int AXIS_GAS = 22;
    /// Android `AMOTION_EVENT_AXIS_BRAKE`.
    public static final int AXIS_BRAKE = 23;

    /// Outgoing bridge used for motor rumble commands.
    private final AndroidHostBridge bridge;
    /// Connected controller states keyed by Android device id.
    private final Map<Long, DeviceState> devices = new LinkedHashMap<>();
    /// Active controller listener.
    private @Nullable ControllerListener listener;

    /// Cached per-device button and axis values for change deduplication.
    @NotNullByDefault
    private static final class DeviceState {
        /// Immutable device descriptor.
        final ControllerInfo info;
        /// Last reported button states.
        final Map<GamepadButton, Boolean> buttons = new EnumMap<>(GamepadButton.class);
        /// Last reported axis values.
        final Map<GamepadAxis, Float> axes = new EnumMap<>(GamepadAxis.class);

        /// Tracks one connected controller.
        DeviceState(ControllerInfo info) {
            this.info = info;
        }
    }

    /// Creates a controller registry forwarding rumble requests to [bridge].
    public AndroidControllers(AndroidHostBridge bridge) {
        this.bridge = bridge;
    }

    /// Returns a snapshot of currently connected controllers.
    @Override
    public @Unmodifiable List<ControllerInfo> connectedControllers() {
        return devices.values().stream().map(state -> state.info).toList();
    }

    /// Installs or clears the controller event listener.
    @Override
    public void setListener(@Nullable ControllerListener next) {
        listener = next;
    }

    /// Delegates vibration requests to [AndroidHostBridge#setControllerRumble].
    @Override
    public boolean setRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis) {
        float low = ControllerCapability.strength(lowFrequency, durationMillis);
        float high = ControllerCapability.strength(highFrequency, durationMillis);
        var state = devices.get(controllerId);
        if (state == null || !state.info.hasRumble()) return false;
        return bridge.setControllerRumble(controllerId, low, high, durationMillis);
    }

    /// Registers a newly connected gamepad.
    public void onConnected(long controllerId, String name, int vendorId, int productId, boolean hasRumble) {
        var info = new ControllerInfo(
                controllerId, name, vendorId, productId,
                Integer.toHexString(vendorId) + ":" + Integer.toHexString(productId),
                ControllerGlyphStyle.infer(vendorId, productId, name, false),
                hasRumble, false, false, -1, false, "android");
        devices.put(controllerId, new DeviceState(info));
        if (listener != null) listener.onConnected(info);
    }

    /// Removes a disconnected gamepad.
    public void onDisconnected(long controllerId) {
        if (devices.remove(controllerId) != null && listener != null) {
            listener.onDisconnected(controllerId);
        }
    }

    /// Translates an Android gamepad button key transition.
    public void onButtonEvent(long controllerId, int action, int keyCode, long eventTimeNanos) {
        var state = devices.get(controllerId);
        @Nullable var button = AndroidKeyMapper.mapGamepadButton(keyCode);
        if (state == null || button == null) return;
        boolean pressed = action == AndroidKeyMapper.ACTION_DOWN;
        emitButton(state, button, pressed, eventTimeNanos);
    }

    /// Translates Android joystick and HAT motion axes into normalized controller events.
    public void onMotionEvent(long controllerId, int[] axes, float[] values, long eventTimeNanos) {
        var state = devices.get(controllerId);
        if (state == null) return;
        int count = Math.min(axes.length, values.length);
        for (int i = 0; i < count; i++) {
            int axisCode = axes[i];
            float raw = Float.isFinite(values[i]) ? values[i] : 0f;
            switch (axisCode) {
                case AXIS_X -> emitAxis(state, GamepadAxis.LEFT_X, Math.clamp(raw, -1f, 1f), eventTimeNanos);
                case AXIS_Y -> emitAxis(state, GamepadAxis.LEFT_Y, Math.clamp(raw, -1f, 1f), eventTimeNanos);
                case AXIS_Z -> emitAxis(state, GamepadAxis.RIGHT_X, Math.clamp(raw, -1f, 1f), eventTimeNanos);
                case AXIS_RZ -> emitAxis(state, GamepadAxis.RIGHT_Y, Math.clamp(raw, -1f, 1f), eventTimeNanos);
                case AXIS_LTRIGGER, AXIS_BRAKE ->
                        emitAxis(state, GamepadAxis.LEFT_TRIGGER, Math.clamp(raw, 0f, 1f), eventTimeNanos);
                case AXIS_RTRIGGER, AXIS_GAS ->
                        emitAxis(state, GamepadAxis.RIGHT_TRIGGER, Math.clamp(raw, 0f, 1f), eventTimeNanos);
                case AXIS_HAT_X -> {
                    emitButton(state, GamepadButton.DPAD_LEFT, raw <= -0.5f, eventTimeNanos);
                    emitButton(state, GamepadButton.DPAD_RIGHT, raw >= 0.5f, eventTimeNanos);
                }
                case AXIS_HAT_Y -> {
                    emitButton(state, GamepadButton.DPAD_UP, raw <= -0.5f, eventTimeNanos);
                    emitButton(state, GamepadButton.DPAD_DOWN, raw >= 0.5f, eventTimeNanos);
                }
                default -> {}
            }
        }
    }

    /// Emits a button transition only when its state changed.
    private void emitButton(DeviceState state, GamepadButton button, boolean pressed, long timestampNanos) {
        Boolean previous = state.buttons.put(button, pressed);
        if (listener != null && (previous == null || previous != pressed)) {
            listener.onButtonChanged(state.info.id(), button, pressed, timestampNanos);
        }
    }

    /// Emits an axis value only when it changed from the cached value.
    private void emitAxis(DeviceState state, GamepadAxis axis, float value, long timestampNanos) {
        Float previous = state.axes.put(axis, value);
        if (listener != null && (previous == null || Float.compare(previous, value) != 0)) {
            listener.onAxisChanged(state.info.id(), axis, value, timestampNanos);
        }
    }
}
