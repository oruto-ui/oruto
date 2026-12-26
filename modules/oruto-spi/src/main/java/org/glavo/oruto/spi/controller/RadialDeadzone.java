package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;

/// Direction-preserving stick and trigger normalization.
@NotNullByDefault
@SuppressWarnings("exports")
public final class RadialDeadzone {
    /// Rest radius.
    public static final float DEFAULT_INNER = .15f;
    /// Full deflection radius.
    public static final float DEFAULT_OUTER = .95f;
    /// Trigger rest threshold.
    public static final float DEFAULT_TRIGGER_DEADZONE = .05f;

    /// Static operations only.
    private RadialDeadzone() {}

    /// Screen-space vector.
    @NotNullByDefault
    public record StickSample(float x, float y) {}

    /// Rescales the annulus to a unit disk.
    public static StickSample apply(float rawX, float rawY, float innerDeadzone, float outerDeadzone) {
        if (!(innerDeadzone >= 0 && Float.isFinite(outerDeadzone) && outerDeadzone > innerDeadzone))
            throw new IllegalArgumentException("Invalid radii");
        double m = Math.hypot(rawX, rawY);
        if (m <= innerDeadzone || !Double.isFinite(m)) return new StickSample(0, 0);
        double factor = Math.min(1, (m - innerDeadzone) / (outerDeadzone - innerDeadzone)) / m;
        return new StickSample((float) (rawX * factor), (float) (rawY * factor));
    }

    /// Rescales a unipolar trigger.
    public static float applyTrigger(float raw, float deadzone) {
        if (!(deadzone >= 0 && deadzone < 1)) throw new IllegalArgumentException("Invalid deadzone");
        if (!Float.isFinite(raw)) return raw == Float.POSITIVE_INFINITY ? 1f : 0f;
        return Math.clamp((raw - deadzone) / (1 - deadzone), 0f, 1f);
    }
}
