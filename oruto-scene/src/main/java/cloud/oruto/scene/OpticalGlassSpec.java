package cloud.oruto.scene;

import org.jetbrains.annotations.*;
import cloud.oruto.base.color.Color;
import java.util.Objects;

/// Backdrop lens parameters in logical pixels with a unit rim intensity.
@NotNullByDefault
@SuppressWarnings("exports")
public record OpticalGlassSpec(float blurRadius, float refractionStrength, float dispersion, float rimHighlight, Color tint) {
    /// Rejects non-finite and out-of-domain values.
    public OpticalGlassSpec {
        if (blurRadius < 0 || refractionStrength < 0 || dispersion < 0
                || !Float.isFinite(blurRadius + refractionStrength + dispersion)
                || !(rimHighlight >= 0 && rimHighlight <= 1)) throw new IllegalArgumentException("Invalid lens");
        Objects.requireNonNull(tint);
    }

    /// Conservative sample reach.
    public float halo() { return blurRadius + refractionStrength + dispersion; }

    /// Soft material without displacement.
    public static OpticalGlassSpec frosted(float blur, Color tint) { return liquid(blur, 0, 0, 0.15f, tint); }

    /// Dispersive lens.
    public static OpticalGlassSpec liquid(float blur, float bend, float dispersion, float rim, Color tint) {
        return new OpticalGlassSpec(blur, bend, dispersion, rim, tint);
    }
}
