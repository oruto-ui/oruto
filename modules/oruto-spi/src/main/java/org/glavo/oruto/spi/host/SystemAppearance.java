package org.glavo.oruto.spi.host;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Snapshot of desktop accessibility, appearance, dynamic accent, text scale, and shell chrome preferences.
@NotNullByDefault
public record SystemAppearance(ColorScheme colorScheme, boolean highContrast,
                               boolean reducedMotion, @Nullable Color accentColor,
                               float textScale, boolean transparencyEnabled,
                               boolean dynamicScrollbars) {
    /// Minimum supported dynamic text scale multiplier.
    public static final float MIN_TEXT_SCALE = 0.5f;
    /// Maximum supported dynamic text scale multiplier.
    public static final float MAX_TEXT_SCALE = 4.0f;
    /// Fallback for hosts without preference discovery.
    public static final SystemAppearance DEFAULT =
            new SystemAppearance(ColorScheme.LIGHT, false, false, null, 1.0f, true, false);

    /// Validates required appearance fields and text scale domain.
    public SystemAppearance {
        Objects.requireNonNull(colorScheme, "colorScheme");
        if (!Float.isFinite(textScale) || textScale < MIN_TEXT_SCALE || textScale > MAX_TEXT_SCALE) {
            throw new IllegalArgumentException("Invalid text scale: " + textScale);
        }
    }

    /// Creates a snapshot without a reported system accent color and with default {@code 1.0f} text scale.
    public SystemAppearance(ColorScheme colorScheme, boolean highContrast, boolean reducedMotion) {
        this(colorScheme, highContrast, reducedMotion, null, 1.0f, true, false);
    }

    /// Creates a snapshot with default {@code 1.0f} text scale.
    public SystemAppearance(ColorScheme colorScheme, boolean highContrast,
                            boolean reducedMotion, @Nullable Color accentColor) {
        this(colorScheme, highContrast, reducedMotion, accentColor, 1.0f, true, false);
    }

    /// Creates a snapshot with default transparency enabled and persistent scrollbars.
    public SystemAppearance(ColorScheme colorScheme, boolean highContrast,
                            boolean reducedMotion, @Nullable Color accentColor,
                            float textScale) {
        this(colorScheme, highContrast, reducedMotion, accentColor, textScale, true, false);
    }

    /// Clamps host-reported text scale values into {@code [MIN_TEXT_SCALE, MAX_TEXT_SCALE]}, defaulting invalid values to {@code 1.0f}.
    public static float clampTextScale(float value) {
        if (!Float.isFinite(value) || value <= 0f) return 1.0f;
        return Math.clamp(value, MIN_TEXT_SCALE, MAX_TEXT_SCALE);
    }

    /// Returns a copy of this snapshot using the supplied text scale.
    public SystemAppearance withTextScale(float textScale) {
        return Float.compare(this.textScale, textScale) == 0 ? this
                : new SystemAppearance(colorScheme, highContrast, reducedMotion, accentColor, textScale,
                        transparencyEnabled, dynamicScrollbars);
    }

    /// Returns a copy of this snapshot with the supplied transparency preference.
    public SystemAppearance withTransparencyEnabled(boolean enabled) {
        return this.transparencyEnabled == enabled ? this
                : new SystemAppearance(colorScheme, highContrast, reducedMotion, accentColor, textScale,
                        enabled, dynamicScrollbars);
    }

    /// Returns a copy of this snapshot with the supplied dynamic scrollbar preference.
    public SystemAppearance withDynamicScrollbars(boolean enabled) {
        return this.dynamicScrollbars == enabled ? this
                : new SystemAppearance(colorScheme, highContrast, reducedMotion, accentColor, textScale,
                        transparencyEnabled, enabled);
    }
}
