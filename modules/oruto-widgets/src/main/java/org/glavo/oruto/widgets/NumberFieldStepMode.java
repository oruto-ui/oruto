package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Stepping strategy used by {@link NumberFieldWidget} for arrow keys, wheel, spin buttons, and rotary encoders.
@NotNullByDefault
public enum NumberFieldStepMode {
    /// Increments and decrements by the constant configured {@code step} value (default).
    FIXED,
    /// Scales the step magnitude dynamically to the current value's decimal decade (Qt adaptive stepping).
    ADAPTIVE_DECADE,
    /// Highlights one decimal place {@code 10^exponent} and steps that exact digit column with {@code BigDecimal} math.
    CURSOR_DIGIT
}
