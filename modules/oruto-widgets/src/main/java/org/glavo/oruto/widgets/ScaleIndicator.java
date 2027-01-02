package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableDoubleSignal;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reactive value marker painted on a {@link ScaleWidget} without invalidating cached ticks or labels.
///
/// @param value reactive signal supplying the current marker value in scale units
/// @param style visual marker shape
/// @param color optional explicit indicator color, overriding {@code tone} when present
/// @param tone optional semantic {@link Tone} resolved from the active theme palette
/// @param size positive logical size (dot radius, triangle edge, or needle stroke scale)
/// @param origin anchor value used by {@link Style#RANGE_BAR}
@NotNullByDefault
public record ScaleIndicator(
        ReadableDoubleSignal value,
        Style style,
        @Nullable Color color,
        @Nullable Tone tone,
        float size,
        double origin
) {
    /// Visual representation of a {@link ScaleIndicator}.
    @NotNullByDefault
    public enum Style {
        /// Radial or perpendicular line needle pointing to the value.
        NEEDLE,
        /// Small triangular pointer positioned beside the track.
        TRIANGLE,
        /// Circular dot positioned directly on the track.
        DOT,
        /// Filled bar or arc spanning from {@link ScaleIndicator#origin()} to {@link ScaleIndicator#value()}.
        RANGE_BAR
    }

    /// Validates non-null signal/style, positive finite size, and finite origin.
    public ScaleIndicator {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(style, "style");
        if (!Float.isFinite(size) || size <= 0f) {
            throw new IllegalArgumentException("size must be finite and > 0: " + size);
        }
        if (!Double.isFinite(origin)) {
            throw new IllegalArgumentException("origin must be finite: " + origin);
        }
    }

    /// Creates an accent-colored needle indicator.
    public static ScaleIndicator needle(ReadableDoubleSignal value) {
        return new ScaleIndicator(value, Style.NEEDLE, null, Tone.ACCENT, 2.5f, 0.0);
    }

    /// Creates an explicitly colored needle indicator.
    public static ScaleIndicator needle(ReadableDoubleSignal value, Color color) {
        return new ScaleIndicator(value, Style.NEEDLE, Objects.requireNonNull(color, "color"), null, 2.5f, 0.0);
    }

    /// Creates an accent-colored triangular pointer indicator.
    public static ScaleIndicator triangle(ReadableDoubleSignal value) {
        return new ScaleIndicator(value, Style.TRIANGLE, null, Tone.ACCENT, 7f, 0.0);
    }

    /// Creates an accent-colored dot indicator resting on the track.
    public static ScaleIndicator dot(ReadableDoubleSignal value) {
        return new ScaleIndicator(value, Style.DOT, null, Tone.ACCENT, 5f, 0.0);
    }

    /// Creates an accent-colored filled bar or arc spanning from {@code origin} to {@code value}.
    public static ScaleIndicator rangeBar(ReadableDoubleSignal value, double origin) {
        return new ScaleIndicator(value, Style.RANGE_BAR, null, Tone.ACCENT, 1f, origin);
    }

    /// Creates an explicitly colored filled bar or arc spanning from {@code origin} to {@code value}.
    public static ScaleIndicator rangeBar(ReadableDoubleSignal value, Color color, double origin) {
        return new ScaleIndicator(value, Style.RANGE_BAR, Objects.requireNonNull(color, "color"), null, 1f, origin);
    }
}
