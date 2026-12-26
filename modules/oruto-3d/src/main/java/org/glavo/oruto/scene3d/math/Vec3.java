package org.glavo.oruto.scene3d.math;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 3D float vector.
@SuppressWarnings("exports")
@NotNullByDefault
public record Vec3(float x, float y, float z) {
    /// Zero vector {@code (0, 0, 0)}.
    public static final Vec3 ZERO = new Vec3(0f, 0f, 0f);
    /// Unit vector {@code (1, 1, 1)}.
    public static final Vec3 ONE = new Vec3(1f, 1f, 1f);
    /// Positive X basis vector.
    public static final Vec3 UNIT_X = new Vec3(1f, 0f, 0f);
    /// Positive Y basis vector.
    public static final Vec3 UNIT_Y = new Vec3(0f, 1f, 0f);
    /// Positive Z basis vector.
    public static final Vec3 UNIT_Z = new Vec3(0f, 0f, 1f);

    /// Returns {@code this + other}.
    public Vec3 add(Vec3 other) {
        return new Vec3(x + other.x, y + other.y, z + other.z);
    }

    /// Returns {@code this - other}.
    public Vec3 sub(Vec3 other) {
        return new Vec3(x - other.x, y - other.y, z - other.z);
    }

    /// Returns {@code this * s}.
    public Vec3 scale(float s) {
        return new Vec3(x * s, y * s, z * s);
    }

    /// Returns {@code -this}.
    public Vec3 negate() {
        return new Vec3(-x, -y, -z);
    }

    /// Returns the dot product with {@code other}.
    public float dot(Vec3 other) {
        return x * other.x + y * other.y + z * other.z;
    }

    /// Returns the right-handed cross product {@code this x other}.
    public Vec3 cross(Vec3 other) {
        return new Vec3(
                y * other.z - z * other.y,
                z * other.x - x * other.z,
                x * other.y - y * other.x);
    }

    /// Returns the squared Euclidean length.
    public float lengthSquared() {
        return x * x + y * y + z * z;
    }

    /// Returns the Euclidean length.
    public float length() {
        return (float) Math.sqrt(lengthSquared());
    }

    /// Returns a unit vector, or {@link #ZERO} when degenerate.
    public Vec3 normalized() {
        float lenSq = lengthSquared();
        if (lenSq < 1e-12f || !Float.isFinite(lenSq)) return ZERO;
        float inv = 1f / (float) Math.sqrt(lenSq);
        return new Vec3(x * inv, y * inv, z * inv);
    }

    /// Linearly interpolates between {@code this} and {@code target}.
    public Vec3 lerp(Vec3 target, float t) {
        return new Vec3(x + (target.x - x) * t, y + (target.y - y) * t, z + (target.z - z) * t);
    }

    /// Component-wise minimum.
    public Vec3 min(Vec3 other) {
        return new Vec3(Math.min(x, other.x), Math.min(y, other.y), Math.min(z, other.z));
    }

    /// Component-wise maximum.
    public Vec3 max(Vec3 other) {
        return new Vec3(Math.max(x, other.x), Math.max(y, other.y), Math.max(z, other.z));
    }

    /// Euclidean distance to {@code other}.
    public float distanceTo(Vec3 other) {
        float dx = x - other.x, dy = y - other.y, dz = z - other.z;
        return (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    }
}
