package org.glavo.oruto.scene3d.math;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 3D ray with unit-length direction.
@SuppressWarnings("exports")
@NotNullByDefault
public record Ray(Vec3 origin, Vec3 direction) {
    /// Normalizes the direction vector.
    public Ray {
        direction = direction.normalized();
    }

    /// Evaluates {@code origin + direction * t}.
    public Vec3 pointAt(float t) {
        return origin.add(direction.scale(t));
    }

    /// Slab intersection test returning the nearest non-negative hit distance, or {@link Float#NaN} on miss.
    public float intersectAabb(Aabb box) {
        if (box.isEmpty()) return Float.NaN;
        float tmin = 0f;
        float tmax = Float.POSITIVE_INFINITY;

        for (int axis = 0; axis < 3; axis++) {
            float orig = axis == 0 ? origin.x() : axis == 1 ? origin.y() : origin.z();
            float dir = axis == 0 ? direction.x() : axis == 1 ? direction.y() : direction.z();
            float lo = axis == 0 ? box.min().x() : axis == 1 ? box.min().y() : box.min().z();
            float hi = axis == 0 ? box.max().x() : axis == 1 ? box.max().y() : box.max().z();
            if (Math.abs(dir) < 1e-8f) {
                if (orig < lo || orig > hi) return Float.NaN;
            } else {
                float inv = 1f / dir;
                float t1 = (lo - orig) * inv;
                float t2 = (hi - orig) * inv;
                if (t1 > t2) {
                    float tmp = t1; t1 = t2; t2 = tmp;
                }
                if (t1 > tmin) tmin = t1;
                if (t2 < tmax) tmax = t2;
                if (tmin > tmax) return Float.NaN;
            }
        }
        return tmin;
    }

    /// Möller–Trumbore triangle intersection test returning hit distance {@code t > 0}, or {@link Float#NaN} on miss.
    /// Uses counter-clockwise ({@code CCW}) front-face winding when {@code cullBackFace} is {@code true}.
    public float intersectTriangle(Vec3 v0, Vec3 v1, Vec3 v2, boolean cullBackFace) {
        Vec3 e1 = v1.sub(v0);
        Vec3 e2 = v2.sub(v0);
        Vec3 pvec = direction.cross(e2);
        float det = e1.dot(pvec);
        if (cullBackFace) {
            if (det < 1e-7f) return Float.NaN;
        } else {
            if (Math.abs(det) < 1e-7f) return Float.NaN;
        }
        float invDet = 1f / det;
        Vec3 tvec = origin.sub(v0);
        float u = tvec.dot(pvec) * invDet;
        if (u < 0f || u > 1f) return Float.NaN;
        Vec3 qvec = tvec.cross(e1);
        float v = direction.dot(qvec) * invDet;
        if (v < 0f || u + v > 1f) return Float.NaN;
        float t = e2.dot(qvec) * invDet;
        return t > 1e-6f ? t : Float.NaN;
    }
}
