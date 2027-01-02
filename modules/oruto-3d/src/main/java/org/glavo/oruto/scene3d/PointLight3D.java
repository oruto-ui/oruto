package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Omnidirectional point light with physically-based windowed inverse-square distance attenuation.
@NotNullByDefault
public record PointLight3D(Vec3 position, Color color, float intensity, float range) implements Light3D {
    /// Validates finite position, non-null color, {@code intensity >= 0}, and {@code range > 0}.
    public PointLight3D {
        Objects.requireNonNull(position, "position");
        if (!Float.isFinite(position.x()) || !Float.isFinite(position.y()) || !Float.isFinite(position.z())) {
            throw new IllegalArgumentException("position must be finite");
        }
        Objects.requireNonNull(color, "color");
        intensity = Light3D.requireNonNegativeFinite(intensity, "intensity");
        range = Light3D.requirePositiveFinite(range, "range");
    }

    /// Evaluates {@code (1 - (d / range)^4)^2 / (d^2 + 1)}, returning {@code 0} when {@code distance >= range}.
    public float attenuation(float distance) {
        return Light3D.windowedAttenuation(distance, range);
    }
}
