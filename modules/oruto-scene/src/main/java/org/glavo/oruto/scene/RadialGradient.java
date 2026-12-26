package org.glavo.oruto.scene;

import org.glavo.oruto.base.geometry.Point;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// A radial gradient with ordered stops, including coincident stops for hard edges.
@SuppressWarnings("exports")
@NotNullByDefault
public record RadialGradient(Point center, float radius, @Unmodifiable List<ColorStop> stops,
                             GradientSpread spread, GradientInterpolation interpolation) implements Brush {
    /// Validates geometry and snapshots the stops.
    public RadialGradient {
        Objects.requireNonNull(center);
        if (!Float.isFinite(radius) || radius < 0) {
            throw new IllegalArgumentException("Invalid radius");
        }
        stops = Gradient.checkedStops(stops);
        Objects.requireNonNull(spread);
        Objects.requireNonNull(interpolation);
    }
}
