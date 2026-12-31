package org.glavo.oruto.spi.controller;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable snapshot of all buttons and analog axes for one controller at a single monotonic timestamp.
@NotNullByDefault
public record GamepadState(
        long controllerId,
        int buttonMask,
        float leftX,
        float leftY,
        float rightX,
        float rightY,
        float leftTrigger,
        float rightTrigger,
        long timestampNanos
) {
    /// Returns a neutral snapshot with no pressed buttons and all axes at zero.
    public static GamepadState neutral(long controllerId, long timestampNanos) {
        return new GamepadState(controllerId, 0, 0f, 0f, 0f, 0f, 0f, 0f, timestampNanos);
    }

    /// Reports whether {@code button} is currently pressed in this snapshot.
    public boolean isPressed(GamepadButton button) {
        Objects.requireNonNull(button, "button");
        return (buttonMask & (1 << button.ordinal())) != 0;
    }

    /// Returns the stored value for {@code axis}.
    public float axis(GamepadAxis axis) {
        Objects.requireNonNull(axis, "axis");
        return switch (axis) {
            case LEFT_X -> leftX;
            case LEFT_Y -> leftY;
            case RIGHT_X -> rightX;
            case RIGHT_Y -> rightY;
            case LEFT_TRIGGER -> leftTrigger;
            case RIGHT_TRIGGER -> rightTrigger;
        };
    }

    /// Returns an updated snapshot with {@code button} set or cleared.
    public GamepadState withButton(GamepadButton button, boolean pressed, long timestampNanos) {
        Objects.requireNonNull(button, "button");
        int bit = 1 << button.ordinal();
        int nextMask = pressed ? (buttonMask | bit) : (buttonMask & ~bit);
        if (nextMask == buttonMask && timestampNanos == this.timestampNanos) return this;
        return new GamepadState(controllerId, nextMask, leftX, leftY, rightX, rightY,
                leftTrigger, rightTrigger, timestampNanos);
    }

    /// Returns an updated snapshot with {@code axis} replaced by {@code value}.
    public GamepadState withAxis(GamepadAxis axis, float value, long timestampNanos) {
        Objects.requireNonNull(axis, "axis");
        return switch (axis) {
            case LEFT_X -> new GamepadState(controllerId, buttonMask, value, leftY, rightX, rightY,
                    leftTrigger, rightTrigger, timestampNanos);
            case LEFT_Y -> new GamepadState(controllerId, buttonMask, leftX, value, rightX, rightY,
                    leftTrigger, rightTrigger, timestampNanos);
            case RIGHT_X -> new GamepadState(controllerId, buttonMask, leftX, leftY, value, rightY,
                    leftTrigger, rightTrigger, timestampNanos);
            case RIGHT_Y -> new GamepadState(controllerId, buttonMask, leftX, leftY, rightX, value,
                    leftTrigger, rightTrigger, timestampNanos);
            case LEFT_TRIGGER -> new GamepadState(controllerId, buttonMask, leftX, leftY, rightX, rightY,
                    value, rightTrigger, timestampNanos);
            case RIGHT_TRIGGER -> new GamepadState(controllerId, buttonMask, leftX, leftY, rightX, rightY,
                    leftTrigger, value, timestampNanos);
        };
    }
}
