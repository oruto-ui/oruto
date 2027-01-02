package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;

/// Infinitely distant directional light with parallel rays.
///
/// Consistent with {@link LightRig3D#keyDirection()}, {@code direction} is normalized and points
/// <strong>from the shaded surface toward the light source</strong> (rays travel along {@code -direction}).
@NotNullByDefault
public record DirectionalLight3D(Vec3 direction, Color color, float intensity, boolean castShadow) implements Light3D {
    /// Normalizes {@code direction} (defaulting to {@link Vec3#UNIT_Y}) and validates {@code intensity >= 0}.
    public DirectionalLight3D {
        direction = Light3D.normalizeOrDefault(direction, Vec3.UNIT_Y);
        Objects.requireNonNull(color, "color");
        intensity = Light3D.requireNonNegativeFinite(intensity, "intensity");
    }

    /// Creates a non-shadow-casting directional light.
    public DirectionalLight3D(Vec3 direction, Color color, float intensity) {
        this(direction, color, intensity, false);
    }
}
