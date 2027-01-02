package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Cone-restricted spot light emitting along {@code direction} with windowed inverse-square attenuation
/// and smooth inner-to-outer cone falloff.
///
/// Following the glTF {@code KHR_lights_punctual} convention, {@code direction} points along the emitted beam
/// (from the light position outward into the scene).
@NotNullByDefault
public record SpotLight3D(Vec3 position, Vec3 direction, Color color, float intensity, float range,
                          float innerConeRadians, float outerConeRadians) implements Light3D {
    /// Maximum valid half-cone angle ({@code PI / 2}).
    private static final float MAX_CONE_RADIANS = (float) (Math.PI * 0.5);

    /// Validates position, emission direction, intensity, range, and {@code 0 <= inner <= outer <= PI/2}.
    public SpotLight3D {
        Objects.requireNonNull(position, "position");
        if (!Float.isFinite(position.x()) || !Float.isFinite(position.y()) || !Float.isFinite(position.z())) {
            throw new IllegalArgumentException("position must be finite");
        }
        direction = Light3D.normalizeOrDefault(direction, new Vec3(0f, -1f, 0f));
        Objects.requireNonNull(color, "color");
        intensity = Light3D.requireNonNegativeFinite(intensity, "intensity");
        range = Light3D.requirePositiveFinite(range, "range");
        if (!Float.isFinite(innerConeRadians) || !Float.isFinite(outerConeRadians)
                || innerConeRadians < 0f || outerConeRadians < innerConeRadians
                || outerConeRadians > MAX_CONE_RADIANS) {
            throw new IllegalArgumentException(
                    "Require 0 <= innerConeRadians <= outerConeRadians <= PI/2, got inner="
                            + innerConeRadians + ", outer=" + outerConeRadians);
        }
    }

    /// Evaluates windowed inverse-square distance attenuation, returning {@code 0} when {@code distance >= range}.
    public float attenuation(float distance) {
        return Light3D.windowedAttenuation(distance, range);
    }

    /// Evaluates smooth cone angular attenuation for a unit vector pointing from the light toward a fragment.
    public float coneAttenuation(Vec3 toFragmentDirection) {
        float cosTheta = toFragmentDirection.dot(direction);
        float cosOuter = (float) Math.cos(outerConeRadians);
        float cosInner = (float) Math.cos(innerConeRadians);
        if (cosTheta <= cosOuter) {
            return 0f;
        }
        if (cosTheta >= cosInner) {
            return 1f;
        }
        float denom = Math.max(1e-4f, cosInner - cosOuter);
        float t = Math.clamp((cosTheta - cosOuter) / denom, 0f, 1f);
        return t * t * (3f - 2f * t);
    }
}
