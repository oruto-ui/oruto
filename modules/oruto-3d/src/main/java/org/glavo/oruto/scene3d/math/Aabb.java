package org.glavo.oruto.scene3d.math;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable axis-aligned 3D bounding box.
@SuppressWarnings("exports")
@NotNullByDefault
public record Aabb(Vec3 min, Vec3 max) {
    /// Sentinel empty bounding box.
    public static final Aabb EMPTY = new Aabb(
            new Vec3(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY),
            new Vec3(Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY));

    /// Single-point bounding box, or {@link #EMPTY} when any coordinate is non-finite.
    public static Aabb ofPoint(Vec3 p) {
        return isFinite(p) ? new Aabb(p, p) : EMPTY;
    }

    /// Returns true when the box contains no finite volume/point (including {@code NaN} bounds).
    public boolean isEmpty() {
        return !(min.x() <= max.x() && min.y() <= max.y() && min.z() <= max.z());
    }

    /// Returns a box enclosing both {@code this} and {@code other}.
    public Aabb union(Aabb other) {
        if (isEmpty()) return other;
        if (other.isEmpty()) return this;
        return new Aabb(min.min(other.min), max.max(other.max));
    }

    /// Returns a box expanded to contain {@code p}, ignoring non-finite coordinates.
    public Aabb include(Vec3 p) {
        if (!isFinite(p)) return this;
        if (isEmpty()) return new Aabb(p, p);
        return new Aabb(min.min(p), max.max(p));
    }

    /// Returns true when all three vector components are finite.
    private static boolean isFinite(Vec3 p) {
        return Float.isFinite(p.x()) && Float.isFinite(p.y()) && Float.isFinite(p.z());
    }

    /// Returns the center point, or {@link Vec3#ZERO} when empty.
    public Vec3 center() {
        if (isEmpty()) return Vec3.ZERO;
        return new Vec3(
                (min.x() + max.x()) * 0.5f,
                (min.y() + max.y()) * 0.5f,
                (min.z() + max.z()) * 0.5f);
    }

    /// Returns the side lengths {@code max - min}, or {@link Vec3#ZERO} when empty.
    public Vec3 extents() {
        if (isEmpty()) return Vec3.ZERO;
        return max.sub(min);
    }

    /// Returns the bounding-sphere radius centered at {@link #center()}.
    public float radius() {
        return isEmpty() ? 0f : extents().length() * 0.5f;
    }

    /// Returns an axis-aligned box enclosing all 8 transformed corners.
    public Aabb transformed(Mat4 m) {
        if (isEmpty()) return EMPTY;
        Aabb out = EMPTY;
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? min.x() : max.x();
            float y = (i & 2) == 0 ? min.y() : max.y();
            float z = (i & 4) == 0 ? min.z() : max.z();
            out = out.include(m.transformPoint(new Vec3(x, y, z)));
        }
        return out;
    }
}
