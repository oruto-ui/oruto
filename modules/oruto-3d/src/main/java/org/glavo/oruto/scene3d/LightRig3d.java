package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.Vec3;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable lighting rig with one directional key light and a hemisphere sky/ground ambient fill.
@SuppressWarnings("exports")
@NotNullByDefault
public record LightRig3d(Vec3 keyDirection, Color keyColor, float keyIntensity,
                         Color ambientSky, Color ambientGround, float ambientIntensity) {
    /// Balanced studio three-quarter warm key light with cool sky and subtle warm ground bounce.
    public static final LightRig3d STUDIO_DEFAULT = new LightRig3d(
            new Vec3(0.55f, 0.72f, 0.42f).normalized(),
            Color.srgb(1.0f, 0.97f, 0.92f),
            1.15f,
            Color.srgb(0.62f, 0.72f, 0.90f),
            Color.srgb(0.28f, 0.25f, 0.23f),
            0.48f);

    /// Validates and normalizes {@code keyDirection} toward the light source.
    public LightRig3d {
        Objects.requireNonNull(keyDirection);
        Objects.requireNonNull(keyColor);
        Objects.requireNonNull(ambientSky);
        Objects.requireNonNull(ambientGround);
        Vec3 n = keyDirection.normalized();
        keyDirection = n.lengthSquared() < 0.5f ? Vec3.UNIT_Y : n;
        keyIntensity = Math.max(0f, keyIntensity);
        ambientIntensity = Math.max(0f, ambientIntensity);
    }
}
