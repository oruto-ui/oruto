package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Column-vector mapping with `x' = m00 * x + m01 * y + m02`
/// and `y' = m10 * x + m11 * y + m12`.
@SuppressWarnings("exports")
@NotNullByDefault
public record Affine(float m00, float m01, float m02, float m10, float m11, float m12) {
    /// Leaves all coordinates unchanged.
    public static final Affine IDENTITY = new Affine(1, 0, 0, 0, 1, 0);

    /// Requires six finite coefficients.
    public Affine {
        if (!Float.isFinite(m00) || !Float.isFinite(m01) || !Float.isFinite(m02)
                || !Float.isFinite(m10) || !Float.isFinite(m11) || !Float.isFinite(m12)) {
            throw new IllegalArgumentException("Invalid transform");
        }
    }

    /// Translates along both axes.
    public static Affine translate(float tx, float ty) {
        return new Affine(1, 0, tx, 0, 1, ty);
    }

    /// Scales about the origin.
    public static Affine scale(float sx, float sy) {
        return new Affine(sx, 0, 0, 0, sy, 0);
    }

    /// Rotates about the origin in radians.
    public static Affine rotate(float radians) {
        float c = (float) Math.cos(radians);
        float s = (float) Math.sin(radians);
        return new Affine(c, -s, 0, s, c, 0);
    }

    /// Shears by horizontal and vertical factors.
    public static Affine skew(float kx, float ky) {
        return new Affine(1, kx, 0, ky, 1, 0);
    }

    /// Applies other first and this transform second.
    public Affine multiply(Affine other) {
        return new Affine(
                m00 * other.m00 + m01 * other.m10, m00 * other.m01 + m01 * other.m11,
                m00 * other.m02 + m01 * other.m12 + m02,
                m10 * other.m00 + m11 * other.m10, m10 * other.m01 + m11 * other.m11,
                m10 * other.m02 + m11 * other.m12 + m12);
    }

    /// Returns the signed area scale.
    public double determinant() {
        return (double) m00 * m11 - (double) m01 * m10;
    }

    /// Returns null for singular or unrepresentable inverses.
    public @Nullable Affine invert() {
        double d = determinant();
        if (d == 0) {
            return null;
        }
        try {
            return new Affine((float) (m11 / d), (float) (-m01 / d),
                    (float) (((double) m01 * m12 - (double) m11 * m02) / d),
                    (float) (-m10 / d), (float) (m00 / d),
                    (float) (((double) m10 * m02 - (double) m00 * m12) / d));
        } catch (IllegalArgumentException overflow) {
            return null;
        }
    }

    /// Maps a position.
    public Point transform(Point p) {
        return new Point(m00 * p.x() + m01 * p.y() + m02, m10 * p.x() + m11 * p.y() + m12);
    }

    /// Bounds the four transformed corners without intermediate point allocations.
    public Rect transformBounds(Rect rect) {
        float x0 = rect.x(), y0 = rect.y(), x1 = rect.maxX(), y1 = rect.maxY();
        float ax = m00 * x0 + m01 * y0 + m02, ay = m10 * x0 + m11 * y0 + m12;
        float bx = m00 * x1 + m01 * y0 + m02, by = m10 * x1 + m11 * y0 + m12;
        float cx = m00 * x0 + m01 * y1 + m02, cy = m10 * x0 + m11 * y1 + m12;
        float dx = m00 * x1 + m01 * y1 + m02, dy = m10 * x1 + m11 * y1 + m12;
        return Rect.ofLTRB(
                Math.min(Math.min(ax, bx), Math.min(cx, dx)),
                Math.min(Math.min(ay, by), Math.min(cy, dy)),
                Math.max(Math.max(ax, bx), Math.max(cx, dx)),
                Math.max(Math.max(ay, by), Math.max(cy, dy)));
    }

    /// Tests for an unchanged coordinate system.
    public boolean isIdentity() {
        return isTranslationOnly() && m02 == 0 && m12 == 0;
    }

    /// Tests for an identity linear part.
    public boolean isTranslationOnly() {
        return m00 == 1 && m11 == 1 && m01 == 0 && m10 == 0;
    }

    /// Tests exact axis preservation, including axis swaps.
    public boolean isAxisAligned() {
        return (m01 == 0 && m10 == 0) || (m00 == 0 && m11 == 0);
    }
}
