package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Colored or tone-tinted warning/danger range band painted along a {@link ScaleWidget} or {@link ArcSliderWidget}.
///
/// @param start inclusive lower bound in scale units (clamped to the host range during rendering)
/// @param end inclusive upper bound in scale units (clamped to the host range during rendering)
/// @param color optional explicit band color, overriding {@code tone} when present
/// @param tone optional semantic {@link Tone} resolved from the active theme palette
/// @param trackWidthScale positive multiplier applied to the base track thickness
@NotNullByDefault
public record ScaleSection(
        double start,
        double end,
        @Nullable Color color,
        @Nullable Tone tone,
        float trackWidthScale
) {
    /// Validates finite ordered bounds and a finite positive track width multiplier.
    public ScaleSection {
        if (!Double.isFinite(start) || !Double.isFinite(end) || start > end) {
            throw new IllegalArgumentException("Invalid scale section range: [" + start + ", " + end + "]");
        }
        if (!Float.isFinite(trackWidthScale) || trackWidthScale <= 0f) {
            throw new IllegalArgumentException("trackWidthScale must be finite and > 0: " + trackWidthScale);
        }
    }

    /// Creates a section with an explicit color and default {@code 1.0} track width scale.
    public static ScaleSection of(double start, double end, Color color) {
        return new ScaleSection(start, end, Objects.requireNonNull(color, "color"), null, 1f);
    }

    /// Creates a section with an explicit color and custom track width multiplier.
    public static ScaleSection of(double start, double end, Color color, float trackWidthScale) {
        return new ScaleSection(start, end, Objects.requireNonNull(color, "color"), null, trackWidthScale);
    }

    /// Creates a section resolving its color from a semantic {@link Tone}.
    public static ScaleSection ofTone(double start, double end, Tone tone) {
        return new ScaleSection(start, end, null, Objects.requireNonNull(tone, "tone"), 1f);
    }

    /// Creates a section resolving its color from a semantic {@link Tone} with custom track width multiplier.
    public static ScaleSection ofTone(double start, double end, Tone tone, float trackWidthScale) {
        return new ScaleSection(start, end, null, Objects.requireNonNull(tone, "tone"), trackWidthScale);
    }
}
