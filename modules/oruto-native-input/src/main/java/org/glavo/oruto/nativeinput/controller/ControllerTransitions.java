package org.glavo.oruto.nativeinput.controller;

import org.glavo.oruto.spi.controller.*;

import org.jetbrains.annotations.*;

/// Last delivered state for one controller. Confined to the platform thread.
@NotNullByDefault
public final class ControllerTransitions {
    /// Positional button order.
    private static final GamepadButton @Unmodifiable [] BUTTONS = GamepadButton.values();
    /// Analog control order.
    private static final GamepadAxis @Unmodifiable [] AXES = GamepadAxis.values();
    /// Last digital values.
    private final boolean[] pressed = new boolean[BUTTONS.length];
    /// Last analog values.
    private final float[] values = new float[AXES.length];
    /// Stable connection identifier.
    private final long id;

    /// Starts with all controls neutral.
    public ControllerTransitions(long id) { this.id = id; }

    /// Reports a changed digital control.
    public void button(GamepadButton key, boolean down, long time, ControllerListener listener) {
        if (pressed[key.ordinal()] == down) return;
        pressed[key.ordinal()] = down;
        listener.onButtonChanged(id, key, down, time);
    }

    /// Reports a changed analog control.
    public void axis(GamepadAxis axis, float value, long time, ControllerListener listener) {
        float prev = values[axis.ordinal()];
        if (prev == value || Float.isNaN(prev) && Float.isNaN(value)) return;
        values[axis.ordinal()] = value;
        listener.onAxisChanged(id, axis, value, time);
    }

    /// Delivers a complete report in positional order.
    public void report(GameControllerDB.Mapping mapping, boolean[] buttons, float[] axes, int[] hats,
                       long time, ControllerListener listener) {
        for (var b : BUTTONS) button(b, mapping.evaluateButton(b, buttons, axes, hats), time, listener);
        for (var a : AXES) axis(a, mapping.evaluateAxis(a, buttons, axes, hats), time, listener);
    }
}
