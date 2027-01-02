package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Atmospheric distance fog blended in linear space prior to tone mapping.
@NotNullByDefault
public record Fog3D(Mode mode, Color color, float nearDistance, float farDistance, float density) {
    /// Fog attenuation curve.
    @NotNullByDefault
    public enum Mode {
        /// Fog disabled ({@link #factor(float)} always returns {@code 0}).
        NONE,
        /// Linear ramp from {@code nearDistance} (factor {@code 0}) to {@code farDistance} (factor {@code 1}).
        LINEAR,
        /// Exponential decay {@code 1 - exp(-density * distance)}.
        EXPONENTIAL
    }

    /// Disabled fog sentinel.
    public static final Fog3D NONE = new Fog3D(Mode.NONE, Color.BLACK, 0f, 100f, 0f);

    /// Validates non-null fields and clamps distance/density parameters to valid non-negative finite values.
    public Fog3D {
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(color, "color");
        if (!Float.isFinite(nearDistance) || nearDistance < 0f) {
            throw new IllegalArgumentException("nearDistance must be finite and >= 0");
        }
        if (!Float.isFinite(farDistance) || farDistance < 0f) {
            throw new IllegalArgumentException("farDistance must be finite and >= 0");
        }
        if (!Float.isFinite(density) || density < 0f) {
            throw new IllegalArgumentException("density must be finite and >= 0");
        }
    }

    /// Creates linear distance fog ramping between {@code nearDistance} and {@code farDistance}.
    public static Fog3D linear(Color color, float nearDistance, float farDistance) {
        return new Fog3D(Mode.LINEAR, color, nearDistance, farDistance, 0f);
    }

    /// Creates exponential distance fog controlled by {@code density}.
    public static Fog3D exponential(Color color, float density) {
        return new Fog3D(Mode.EXPONENTIAL, color, 0f, 1f, density);
    }

    /// Computes the fog blend weight in {@code [0, 1]} for a non-negative view distance.
    public float factor(float viewDistance) {
        if (mode == Mode.NONE || !Float.isFinite(viewDistance) || viewDistance <= 0f) {
            return 0f;
        }
        return switch (mode) {
            case NONE -> 0f;
            case LINEAR -> {
                if (farDistance <= nearDistance) {
                    yield viewDistance >= farDistance ? 1f : 0f;
                }
                yield Math.clamp((viewDistance - nearDistance) / (farDistance - nearDistance), 0f, 1f);
            }
            case EXPONENTIAL -> Math.clamp(1f - (float) Math.exp(-density * viewDistance), 0f, 1f);
        };
    }
}
