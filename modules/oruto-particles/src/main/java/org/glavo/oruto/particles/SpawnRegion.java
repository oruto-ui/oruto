package org.glavo.oruto.particles;

import org.jetbrains.annotations.NotNullByDefault;

/// Geometric region in widget-local coordinates from which particles are spawned.
@NotNullByDefault
public sealed interface SpawnRegion
        permits SpawnRegion.Point, SpawnRegion.NormalizedPoint, SpawnRegion.Rect,
                SpawnRegion.NormalizedRect, SpawnRegion.Line, SpawnRegion.Circle {
    /// Two-pi constant used for angular sampling.
    float TWO_PI = (float) (Math.PI * 2.0);

    /// Writes a sampled {@code (x, y)} position into {@code outXY[0..1]} without allocating.
    default void sample(float viewportWidth, float viewportHeight, ParticleRandom rng, float[] outXY) {
        switch (this) {
            case Point p -> {
                outXY[0] = p.x();
                outXY[1] = p.y();
            }
            case NormalizedPoint p -> {
                outXY[0] = p.nx() * viewportWidth;
                outXY[1] = p.ny() * viewportHeight;
            }
            case Rect r -> {
                outXY[0] = r.x() + rng.nextFloat() * r.width();
                outXY[1] = r.y() + rng.nextFloat() * r.height();
            }
            case NormalizedRect r -> {
                outXY[0] = (r.nx() + rng.nextFloat() * r.nw()) * viewportWidth;
                outXY[1] = (r.ny() + rng.nextFloat() * r.nh()) * viewportHeight;
            }
            case Line l -> {
                float t = rng.nextFloat();
                outXY[0] = l.x0() + (l.x1() - l.x0()) * t;
                outXY[1] = l.y0() + (l.y1() - l.y0()) * t;
            }
            case Circle c -> {
                float angle = rng.nextFloat() * TWO_PI;
                float radius = c.edgeOnly() ? c.radius() : c.radius() * (float) Math.sqrt(rng.nextFloat());
                outXY[0] = c.cx() + (float) Math.cos(angle) * radius;
                outXY[1] = c.cy() + (float) Math.sin(angle) * radius;
            }
        }
    }

    /// Fixed logical-pixel point.
    @NotNullByDefault
    record Point(float x, float y) implements SpawnRegion {
        /// Validates finite coordinates.
        public Point {
            requireFinite(x, "x");
            requireFinite(y, "y");
        }
    }

    /// Point normalized against the attached widget's width and height.
    @NotNullByDefault
    record NormalizedPoint(float nx, float ny) implements SpawnRegion {
        /// Validates finite normalized coordinates.
        public NormalizedPoint {
            requireFinite(nx, "nx");
            requireFinite(ny, "ny");
        }
    }

    /// Axis-aligned rectangle in logical pixels.
    @NotNullByDefault
    record Rect(float x, float y, float width, float height) implements SpawnRegion {
        /// Validates finite coordinates and non-negative dimensions.
        public Rect {
            requireFinite(x, "x");
            requireFinite(y, "y");
            requireNonNegative(width, "width");
            requireNonNegative(height, "height");
        }
    }

    /// Rectangle normalized against the attached widget's width and height.
    @NotNullByDefault
    record NormalizedRect(float nx, float ny, float nw, float nh) implements SpawnRegion {
        /// Validates finite coordinates and non-negative normalized dimensions.
        public NormalizedRect {
            requireFinite(nx, "nx");
            requireFinite(ny, "ny");
            requireNonNegative(nw, "nw");
            requireNonNegative(nh, "nh");
        }
    }

    /// Line segment between {@code (x0, y0)} and {@code (x1, y1)}.
    @NotNullByDefault
    record Line(float x0, float y0, float x1, float y1) implements SpawnRegion {
        /// Validates finite segment endpoints.
        public Line {
            requireFinite(x0, "x0");
            requireFinite(y0, "y0");
            requireFinite(x1, "x1");
            requireFinite(y1, "y1");
        }
    }

    /// Circle centered at {@code (cx, cy)} sampling either the perimeter or filled interior.
    @NotNullByDefault
    record Circle(float cx, float cy, float radius, boolean edgeOnly) implements SpawnRegion {
        /// Validates finite center and non-negative radius.
        public Circle {
            requireFinite(cx, "cx");
            requireFinite(cy, "cy");
            requireNonNegative(radius, "radius");
        }
    }

    /// Ensures a scalar parameter is finite.
    private static void requireFinite(float value, String name) {
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    /// Ensures a scalar parameter is finite and non-negative.
    private static void requireNonNegative(float value, String name) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException(name + " must be finite and >= 0: " + value);
        }
    }
}
