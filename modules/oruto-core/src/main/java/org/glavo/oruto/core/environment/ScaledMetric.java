package org.glavo.oruto.core.environment;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Helper utilities for scaling icons, spacing, and custom control metrics with {@link Environment#TEXT_SCALE}.
@NotNullByDefault
public final class ScaledMetric {
    /// Utility class only.
    private ScaledMetric() {}

    /// Returns the active dynamic text scale multiplier from {@code env}.
    public static float scaleFactor(Environment env) {
        Objects.requireNonNull(env, "env");
        return env.get(Environment.TEXT_SCALE);
    }

    /// Multiplies {@code baseValue} by the active {@link Environment#TEXT_SCALE}.
    public static float scale(Environment env, float baseValue) {
        return baseValue * scaleFactor(env);
    }

    /// Scales {@code baseValue} by {@link Environment#TEXT_SCALE} and clamps the result to {@code [minValue, maxValue]}.
    public static float scaleClamped(Environment env, float baseValue, float minValue, float maxValue) {
        return Math.clamp(scale(env, baseValue), minValue, maxValue);
    }
}
