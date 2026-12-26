package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// A position in two dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record Point(float x, float y) {
    /// The origin.
    public static final Point ZERO = new Point(0, 0);

    /// Rejects nonfinite coordinates.
    public Point {
        if (!Float.isFinite(x) || !Float.isFinite(y)) {
            throw new IllegalArgumentException("Invalid point");
        }
    }

    /// Adds coordinates.
    public Point add(Point other) {
        return new Point(x + other.x, y + other.y);
    }

    /// Subtracts coordinates.
    public Point subtract(Point other) {
        return new Point(x - other.x, y - other.y);
    }

    /// Scales about the origin.
    public Point scale(float factor) {
        return new Point(x * factor, y * factor);
    }

    /// Returns Euclidean distance.
    public float distanceTo(Point other) {
        return (float) Math.hypot((double) x - other.x, (double) y - other.y);
    }

    /// Interpolates from this point at zero to other at one.
    public Point lerp(Point other, float t) {
        return new Point((float) ((1.0 - t) * x + t * other.x()),
                (float) ((1.0 - t) * y + t * other.y()));
    }
}
