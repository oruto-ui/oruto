package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Point;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// A linear gradient with ordered stops, including coincident stops for hard edges.
@SuppressWarnings("exports")
@NotNullByDefault
public record LinearGradient(Point start, Point end, @Unmodifiable List<ColorStop> stops,
                             GradientSpread spread, GradientInterpolation interpolation) implements Brush {
    /// Validates geometry and snapshots the stops.
    public LinearGradient {
        Objects.requireNonNull(start);
        Objects.requireNonNull(end);
        stops = Gradient.checkedStops(stops);
        Objects.requireNonNull(spread);
        Objects.requireNonNull(interpolation);
    }
}
