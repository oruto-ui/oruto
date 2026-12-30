package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Controls whether mouse-wheel events adjust numeric fields when unfocused.
@NotNullByDefault
public enum WheelFocusPolicy {
    /// Wheel adjusts the value only while the field holds keyboard focus (default; prevents scroll corruption).
    STRONG_FOCUS,
    /// Wheel adjusts the value whenever hovered.
    ALWAYS
}
