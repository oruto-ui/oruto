package org.glavo.oruto.scene3d.math;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable unit quaternion representing a 3D rotation.
@SuppressWarnings("exports")
@NotNullByDefault
public record Quat(float x, float y, float z, float w) {
    /// Identity rotation.
    public static final Quat IDENTITY = new Quat(0f, 0f, 0f, 1f);

    /// Constructs a rotation of {@code radians} around the given axis.
    public static Quat fromAxisAngle(Vec3 axis, float radians) {
        Vec3 n = axis.normalized();
        if (n.lengthSquared() < 0.5f) return IDENTITY;
        float half = radians * 0.5f;
        float s = (float) Math.sin(half);
        float c = (float) Math.cos(half);
        return new Quat(n.x() * s, n.y() * s, n.z() * s, c);
    }

    /// Constructs a rotation from Euler angles applied in Y (yaw), X (pitch), Z (roll) order.
    public static Quat fromEulerYXZ(float yaw, float pitch, float roll) {
        Quat qy = fromAxisAngle(Vec3.UNIT_Y, yaw);
        Quat qx = fromAxisAngle(Vec3.UNIT_X, pitch);
        Quat qz = fromAxisAngle(Vec3.UNIT_Z, roll);
        return qy.multiply(qx).multiply(qz).normalized();
    }

    /// Returns the Hamilton product {@code this * other}.
    public Quat multiply(Quat other) {
        return new Quat(
                w * other.x + x * other.w + y * other.z - z * other.y,
                w * other.y - x * other.z + y * other.w + z * other.x,
                w * other.z + x * other.y - y * other.x + z * other.w,
                w * other.w - x * other.x - y * other.y - z * other.z);
    }

    /// Returns a unit quaternion, falling back to {@link #IDENTITY} if degenerate.
    public Quat normalized() {
        float lenSq = x * x + y * y + z * z + w * w;
        if (lenSq < 1e-12f || !Float.isFinite(lenSq)) return IDENTITY;
        float inv = 1f / (float) Math.sqrt(lenSq);
        return new Quat(x * inv, y * inv, z * inv, w * inv);
    }

    /// Returns the conjugate quaternion (inverse for unit quaternions).
    public Quat conjugate() {
        return new Quat(-x, -y, -z, w);
    }

    /// Rotates {@code v} by this quaternion (assumed unit length).
    public Vec3 rotate(Vec3 v) {
        Vec3 qv = new Vec3(x, y, z);
        Vec3 uv = qv.cross(v);
        Vec3 uuv = qv.cross(uv);
        return v.add(uv.scale(2f * w)).add(uuv.scale(2f));
    }

    /// Spherical linear interpolation along the shortest arc.
    public Quat slerp(Quat target, float t) {
        float dot = x * target.x + y * target.y + z * target.z + w * target.w;
        float tx = target.x, ty = target.y, tz = target.z, tw = target.w;
        if (dot < 0f) {
            dot = -dot;
            tx = -tx; ty = -ty; tz = -tz; tw = -tw;
        }
        if (dot > 0.9995f) {
            return new Quat(
                    x + (tx - x) * t,
                    y + (ty - y) * t,
                    z + (tz - z) * t,
                    w + (tw - w) * t).normalized();
        }
        double theta0 = Math.acos(Math.clamp(dot, -1f, 1f));
        double theta = theta0 * t;
        double sinTheta = Math.sin(theta);
        double sinTheta0 = Math.sin(theta0);
        float s0 = (float) (Math.cos(theta) - dot * sinTheta / sinTheta0);
        float s1 = (float) (sinTheta / sinTheta0);
        return new Quat(
                s0 * x + s1 * tx,
                s0 * y + s1 * ty,
                s0 * z + s1 * tz,
                s0 * w + s1 * tw).normalized();
    }
}
