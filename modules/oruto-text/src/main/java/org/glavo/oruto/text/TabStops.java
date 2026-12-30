package org.glavo.oruto.text;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Tab stop specification supporting explicit sorted stops and/or uniform repeating intervals.
///
/// @param defaultInterval repeating tab interval in logical units, or {@code 0} to use {@code 8} space advances
/// @param positions       strictly increasing explicit tab stop positions in logical units
@NotNullByDefault
public record TabStops(float defaultInterval, @Unmodifiable List<Float> positions) {
    /// Default 8-space repeating tab interval with no explicit stops.
    public static final TabStops DEFAULT = new TabStops(0f, List.of());

    /// Validates that interval and positions are finite, non-negative, and strictly increasing.
    public TabStops {
        if (!(defaultInterval >= 0f) || !Float.isFinite(defaultInterval)) {
            throw new IllegalArgumentException("Tab interval must be finite and non-negative: " + defaultInterval);
        }
        positions = List.copyOf(Objects.requireNonNull(positions, "positions"));
        float previous = -1f;
        for (float pos : positions) {
            if (!(pos >= 0f) || !Float.isFinite(pos)) {
                throw new IllegalArgumentException("Tab stop position must be finite and non-negative: " + pos);
            }
            if (pos <= previous) {
                throw new IllegalArgumentException("Tab stop positions must be strictly increasing: " + positions);
            }
            previous = pos;
        }
    }

    /// Creates uniform repeating tab stops separated by {@code interval} logical units.
    public static TabStops ofInterval(float interval) {
        if (!(interval > 0f) || !Float.isFinite(interval)) {
            throw new IllegalArgumentException("Tab interval must be finite and positive: " + interval);
        }
        return new TabStops(interval, List.of());
    }

    /// Creates explicit tab stops with default 8-space repeating fallback beyond the last stop.
    public static TabStops ofPositions(float... positions) {
        var list = new java.util.ArrayList<Float>(positions.length);
        for (float pos : positions) {
            list.add(pos);
        }
        return new TabStops(0f, list);
    }

    /// Creates explicit tab stops with a custom repeating fallback interval beyond the last stop.
    public static TabStops ofPositions(List<Float> positions, float repeatingInterval) {
        return new TabStops(repeatingInterval, positions);
    }

    /// Computes the next tab stop coordinate strictly after {@code currentPen}.
    public float nextStop(float currentPen, float spaceAdvance) {
        float epsilon = 1e-3f;
        for (float stop : positions) {
            if (stop > currentPen + epsilon) {
                return stop;
            }
        }
        float interval = defaultInterval > 0f ? defaultInterval : Math.max(1f, 8f * Math.max(0f, spaceAdvance));
        if (!(interval > 0f) || !Float.isFinite(interval)) {
            return currentPen;
        }
        float base = positions.isEmpty() ? 0f : positions.getLast();
        double steps = Math.floor((currentPen - base + epsilon) / interval) + 1.0;
        return base + (float) (steps * interval);
    }
}
