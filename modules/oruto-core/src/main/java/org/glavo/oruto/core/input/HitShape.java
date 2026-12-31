package org.glavo.oruto.core.input;

import java.util.Arrays;
import java.util.Objects;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable, callback-free geometric hit mask evaluated in widget- or sub-part-local logical coordinates
/// relative to {@code (0, 0)} of the entry's {@code worldBounds}.
@NotNullByDefault
public sealed interface HitShape permits HitShape.RoundedRect, HitShape.Circle, HitShape.Annulus, HitShape.Polygon {
    /// Shared capsule shape clamped dynamically to {@code min(width, height) * 0.5f}.
    HitShape CAPSULE = new RoundedRect(CornerRadii.all(Float.MAX_VALUE));
    /// Shared circle/ellipse inscribed inside the entry's bounds.
    HitShape INSCRIBED_CIRCLE = new Circle(0f, 0f, 0f, true);

    /// Tests whether {@code (localX, localY)} falls inside this shape for an entry of {@code width x height}.
    boolean contains(float localX, float localY, float width, float height);

    /// Returns a capsule (pill) hit mask sized dynamically to the entry's bounds.
    static HitShape capsule() {
        return CAPSULE;
    }

    /// Returns a hit mask inscribed inside the entry's bounds (circle on squares, ellipse on rectangles).
    static HitShape inscribedCircle() {
        return INSCRIBED_CIRCLE;
    }

    /// Returns a rounded-rectangle hit mask using uniform corner {@code radius}.
    static HitShape roundedRect(float radius) {
        return radius == 0f ? new RoundedRect(CornerRadii.ZERO) : new RoundedRect(CornerRadii.all(radius));
    }

    /// Returns a rounded-rectangle hit mask using per-corner {@code radii}.
    static HitShape roundedRect(CornerRadii radii) {
        return new RoundedRect(Objects.requireNonNull(radii, "radii"));
    }

    /// Returns a circle hit mask in local logical coordinates.
    static HitShape circle(float centerX, float centerY, float radius) {
        return new Circle(centerX, centerY, radius, false);
    }

    /// Returns a full 360-degree annular ring hit mask in local logical coordinates.
    static HitShape annulus(float centerX, float centerY, float innerRadius, float outerRadius) {
        return new Annulus(centerX, centerY, innerRadius, outerRadius, 0f, (float) (Math.PI * 2.0));
    }

    /// Returns an annular arc-sector hit mask in local logical coordinates (angles in radians).
    static HitShape annulus(float centerX, float centerY, float innerRadius, float outerRadius,
                            float startAngleRadians, float sweepAngleRadians) {
        return new Annulus(centerX, centerY, innerRadius, outerRadius, startAngleRadians, sweepAngleRadians);
    }

    /// Returns an even-odd polygon hit mask from defensive copies of {@code xs} and {@code ys}.
    static HitShape polygon(float[] xs, float[] ys) {
        return new Polygon(xs, ys);
    }

    /// Rounded-rectangle mask subtracting circular corner cutouts with CSS overlap clamping.
    @NotNullByDefault
    record RoundedRect(CornerRadii radii) implements HitShape {
        /// Rejects null radii.
        public RoundedRect {
            Objects.requireNonNull(radii, "radii");
        }

        /// Evaluates containment inside {@code [0, width) x [0, height)} excluding corner cutouts.
        @Override
        public boolean contains(float localX, float localY, float width, float height) {
            if (localX < 0f || localY < 0f || localX >= width || localY >= height) return false;
            if (radii.isZero()) return true;
            float maxR = Math.min(width, height) * 0.5f;
            float tl = Math.min(radii.topLeft(), maxR);
            float tr = Math.min(radii.topRight(), maxR);
            float br = Math.min(radii.bottomRight(), maxR);
            float bl = Math.min(radii.bottomLeft(), maxR);
            float scale = 1f;
            float top = tl + tr;
            float bottom = bl + br;
            float left = tl + bl;
            float right = tr + br;
            if (top > 0f) scale = Math.min(scale, width / top);
            if (bottom > 0f) scale = Math.min(scale, width / bottom);
            if (left > 0f) scale = Math.min(scale, height / left);
            if (right > 0f) scale = Math.min(scale, height / right);
            if (scale < 1f) {
                tl *= scale;
                tr *= scale;
                br *= scale;
                bl *= scale;
            }
            if (localX < tl && localY < tl) {
                float dx = tl - localX, dy = tl - localY;
                return dx * dx + dy * dy <= tl * tl;
            }
            if (localX > width - tr && localY < tr) {
                float dx = localX - (width - tr), dy = tr - localY;
                return dx * dx + dy * dy <= tr * tr;
            }
            if (localX > width - br && localY > height - br) {
                float dx = localX - (width - br), dy = localY - (height - br);
                return dx * dx + dy * dy <= br * br;
            }
            if (localX < bl && localY > height - bl) {
                float dx = bl - localX, dy = localY - (height - bl);
                return dx * dx + dy * dy <= bl * bl;
            }
            return true;
        }
    }

    /// Circular mask in local coordinates, or inscribed circle/ellipse when {@code inscribed} is {@code true}.
    @NotNullByDefault
    record Circle(float centerX, float centerY, float radius, boolean inscribed) implements HitShape {
        /// Validates finite coordinates and a non-negative radius.
        public Circle {
            if (!Float.isFinite(centerX) || !Float.isFinite(centerY) || !Float.isFinite(radius) || radius < 0f) {
                throw new IllegalArgumentException(
                        "Invalid circle (cx=" + centerX + ", cy=" + centerY + ", r=" + radius + ")");
            }
        }

        /// Creates an explicit local-coordinate circle mask.
        public Circle(float centerX, float centerY, float radius) {
            this(centerX, centerY, radius, false);
        }

        /// Tests point membership against the circle or inscribed ellipse.
        @Override
        public boolean contains(float localX, float localY, float width, float height) {
            if (inscribed) {
                float rx = width * 0.5f;
                float ry = height * 0.5f;
                if (rx <= 0f || ry <= 0f) return false;
                float dx = (localX - rx) / rx;
                float dy = (localY - ry) / ry;
                return dx * dx + dy * dy <= 1f;
            }
            float dx = localX - centerX;
            float dy = localY - centerY;
            return dx * dx + dy * dy <= radius * radius;
        }
    }

    /// Ring or arc-sector mask excluding its hollow inner circle and outside angles (handles {@code 2π} wrap-around).
    @NotNullByDefault
    record Annulus(float centerX, float centerY, float innerRadius, float outerRadius,
                   float startAngleRadians, float sweepAngleRadians) implements HitShape {
        /// Validates finite geometry and {@code 0 <= innerRadius <= outerRadius}.
        public Annulus {
            if (!Float.isFinite(centerX) || !Float.isFinite(centerY)
                    || !Float.isFinite(innerRadius) || !Float.isFinite(outerRadius)
                    || innerRadius < 0f || outerRadius < innerRadius
                    || !Float.isFinite(startAngleRadians) || !Float.isFinite(sweepAngleRadians)) {
                throw new IllegalArgumentException("Invalid annulus parameters");
            }
        }

        /// Tests radial band containment and normalized angular sector membership.
        @Override
        public boolean contains(float localX, float localY, float width, float height) {
            if (sweepAngleRadians == 0f) return false;
            float dx = localX - centerX;
            float dy = localY - centerY;
            double r2 = (double) dx * dx + (double) dy * dy;
            double minR = innerRadius;
            double maxR = outerRadius;
            if (r2 < minR * minR || r2 > maxR * maxR) return false;
            double twoPi = Math.PI * 2.0;
            double absSweep = Math.abs(sweepAngleRadians);
            if (absSweep >= twoPi - 1e-6) return true;
            double angle = Math.atan2(dy, dx);
            double rel = sweepAngleRadians >= 0f ? angle - startAngleRadians : startAngleRadians - angle;
            double norm = ((rel % twoPi) + twoPi) % twoPi;
            return norm <= absSweep + 1e-6;
        }
    }

    /// Simple or concave polygon mask evaluated with an AABB fast reject and even-odd ray casting.
    @NotNullByDefault
    record Polygon(float @Unmodifiable [] xs, float @Unmodifiable [] ys,
                   float minX, float minY, float maxX, float maxY) implements HitShape {
        /// Copies coordinate arrays defensively and validates vertex count and bounds.
        public Polygon {
            Objects.requireNonNull(xs, "xs");
            Objects.requireNonNull(ys, "ys");
            if (xs.length != ys.length || xs.length < 3) {
                throw new IllegalArgumentException("Polygon requires equal-length arrays with at least 3 vertices");
            }
            xs = xs.clone();
            ys = ys.clone();
            float loX = Float.POSITIVE_INFINITY, loY = Float.POSITIVE_INFINITY;
            float hiX = Float.NEGATIVE_INFINITY, hiY = Float.NEGATIVE_INFINITY;
            for (int i = 0; i < xs.length; i++) {
                float x = xs[i], y = ys[i];
                if (!Float.isFinite(x) || !Float.isFinite(y)) {
                    throw new IllegalArgumentException("Polygon coordinates must be finite");
                }
                if (x < loX) loX = x;
                if (x > hiX) hiX = x;
                if (y < loY) loY = y;
                if (y > hiY) hiY = y;
            }
            minX = loX;
            minY = loY;
            maxX = hiX;
            maxY = hiY;
        }

        /// Creates a polygon mask from vertex arrays, precomputing its local bounding box.
        public Polygon(float[] xs, float[] ys) {
            this(xs, ys, 0f, 0f, 0f, 0f);
        }

        /// Tests point membership using the precomputed AABB followed by even-odd ray casting.
        @Override
        public boolean contains(float localX, float localY, float width, float height) {
            if (localX < minX || localX > maxX || localY < minY || localY > maxY) return false;
            boolean inside = false;
            int n = xs.length;
            for (int i = 0, j = n - 1; i < n; j = i++) {
                float xi = xs[i], yi = ys[i];
                float xj = xs[j], yj = ys[j];
                boolean crosses = (yi > localY) != (yj > localY);
                if (crosses && localX < (xj - xi) * (localY - yi) / (yj - yi) + xi) {
                    inside = !inside;
                }
            }
            return inside;
        }

        /// Compares vertex coordinates by value rather than array identity.
        @Override
        public boolean equals(@Nullable Object other) {
            return other instanceof Polygon p
                    && Arrays.equals(xs, p.xs)
                    && Arrays.equals(ys, p.ys);
        }

        /// Hashes vertex coordinates consistently with {@link #equals(Object)}.
        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(xs) + Arrays.hashCode(ys);
        }

        /// Formats vertex count and bounds compactly.
        @Override
        public String toString() {
            return "Polygon[vertices=" + xs.length + ", bounds=("
                    + minX + "," + minY + "," + maxX + "," + maxY + ")]";
        }
    }
}
