package org.glavo.oruto.scene3d.math;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 4D float vector.
@SuppressWarnings("exports")
@NotNullByDefault
public record Vec4(float x, float y, float z, float w) {
    /// Zero vector.
    public static final Vec4 ZERO = new Vec4(0f, 0f, 0f, 0f);

    /// Combines a 3D vector with a scalar {@code w}.
    public static Vec4 of(Vec3 v, float w) {
        return new Vec4(v.x(), v.y(), v.z(), w);
    }

    /// Extracts the {@code (x, y, z)} components.
    public Vec3 xyz() {
        return new Vec3(x, y, z);
    }

    /// Returns the 4-component dot product.
    public float dot(Vec4 other) {
        return x * other.x + y * other.y + z * other.z + w * other.w;
    }

    /// Scales all four components by {@code s}.
    public Vec4 scale(float s) {
        return new Vec4(x * s, y * s, z * s, w * s);
    }

    /// Adds {@code other} component-wise.
    public Vec4 add(Vec4 other) {
        return new Vec4(x + other.x, y + other.y, z + other.z, w + other.w);
    }

    /// Linearly interpolates between {@code this} and {@code target}.
    public Vec4 lerp(Vec4 target, float t) {
        return new Vec4(
                x + (target.x - x) * t,
                y + (target.y - y) * t,
                z + (target.z - z) * t,
                w + (target.w - w) * t);
    }
}
