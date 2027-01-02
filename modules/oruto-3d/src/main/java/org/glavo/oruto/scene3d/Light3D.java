package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Sealed hierarchy of light descriptors supported by {@link LightRig3D} and physically-based 3D shading.
@NotNullByDefault
public sealed interface Light3D permits DirectionalLight3D, PointLight3D, SpotLight3D, HemisphereLight3D {
    /// Non-negative linear intensity multiplier for this light source.
    float intensity();

    /// Normalizes {@code v}, falling back to {@code fallback} when degenerate or non-finite.
    static Vec3 normalizeOrDefault(Vec3 v, Vec3 fallback) {
        Objects.requireNonNull(v, "direction");
        Vec3 n = v.normalized();
        if (n.lengthSquared() < 0.5f || !Float.isFinite(n.x()) || !Float.isFinite(n.y()) || !Float.isFinite(n.z())) {
            return fallback;
        }
        return n;
    }

    /// Validates that {@code value} is finite and non-negative.
    static float requireNonNegativeFinite(float value, String name) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, got " + value);
        }
        return value;
    }

    /// Validates that {@code value} is finite and strictly positive.
    static float requirePositiveFinite(float value, String name) {
        if (!Float.isFinite(value) || value <= 0f) {
            throw new IllegalArgumentException(name + " must be finite and > 0, got " + value);
        }
        return value;
    }

    /// Computes physically-based windowed inverse-square attenuation returning {@code 0} at or beyond {@code range}.
    static float windowedAttenuation(float distance, float range) {
        if (!(distance >= 0f) || !(range > 0f) || distance >= range) {
            return 0f;
        }
        float ratio = distance / range;
        float r2 = ratio * ratio;
        float window = Math.max(0f, 1f - r2 * r2);
        return (window * window) / (distance * distance + 1f);
    }
}
