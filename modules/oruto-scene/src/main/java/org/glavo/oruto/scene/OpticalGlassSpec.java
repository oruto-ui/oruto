package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import java.util.Objects;

/// Backdrop lens parameters in logical pixels with a unit rim intensity.
@NotNullByDefault
@SuppressWarnings("exports")
public record OpticalGlassSpec(float blurRadius, float refractionStrength, float dispersion, float rimHighlight, Color tint) {
    /// Two-pass optical glass blur weights for small radii.
    private static final float @Unmodifiable [] GLASS_BLUR_2 = {0.28f, 0.49f};
    /// Three-pass optical glass blur weights for medium-small radii.
    private static final float @Unmodifiable [] GLASS_BLUR_3 = {0.13f, 0.27f, 0.48f};
    /// Four-pass optical glass blur weights for medium radii.
    private static final float @Unmodifiable [] GLASS_BLUR_4 = {0.065f, 0.145f, 0.27f, 0.47f};
    /// Five-pass optical glass blur weights for large radii.
    private static final float @Unmodifiable [] GLASS_BLUR_5 = {0.035f, 0.075f, 0.15f, 0.27f, 0.47f};
    /// Six-pass optical glass blur weights for very large radii.
    private static final float @Unmodifiable [] GLASS_BLUR_6 = {0.02f, 0.04f, 0.08f, 0.14f, 0.25f, 0.47f};

    /// Rejects non-finite and out-of-domain values.
    public OpticalGlassSpec {
        if (blurRadius < 0 || refractionStrength < 0 || dispersion < 0
                || !Float.isFinite(blurRadius + refractionStrength + dispersion)
                || !(rimHighlight >= 0 && rimHighlight <= 1)) throw new IllegalArgumentException("Invalid lens");
        Objects.requireNonNull(tint);
    }

    /// Selects the shared CPU/GPU optical glass blur weight schedule for a physical radius.
    public static float @Unmodifiable [] glassBlurSchedule(float blurPx) {
        if (blurPx <= 2.5f) return GLASS_BLUR_2;
        if (blurPx <= 7.0f) return GLASS_BLUR_3;
        if (blurPx <= 18.0f) return GLASS_BLUR_4;
        if (blurPx <= 36.0f) return GLASS_BLUR_5;
        return GLASS_BLUR_6;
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
