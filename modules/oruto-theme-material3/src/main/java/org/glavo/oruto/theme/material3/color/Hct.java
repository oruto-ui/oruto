package org.glavo.oruto.theme.material3.color;

import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable Material Design 3 HCT (Hue, Chroma, Tone) perceptual color.
@NotNullByDefault
public final class Hct {
    /// CAM16 hue angle in degrees `[0, 360)`.
    private final double hue;
    /// CAM16 chroma (clamped to the sRGB gamut at the resolved tone).
    private final double chroma;
    /// CIE L* perceptual tone `[0, 100]`.
    private final double tone;
    /// Packed opaque sRGB ARGB representation.
    private final int argb;

    /// Decodes an ARGB color into its exact CAM16 hue/chroma and CIE L* tone.
    private Hct(int argb) {
        this.argb = argb | 0xFF000000;
        Cam16 cam = Cam16.fromArgb(this.argb);
        this.hue = cam.hue();
        this.chroma = cam.chroma();
        this.tone = ColorMath.lstarFromArgb(this.argb);
    }

    /// Creates the closest in-gamut sRGB HCT color matching `(hue, chroma, tone)`.
    public static Hct from(double hue, double chroma, double tone) {
        return new Hct(HctSolver.solveToInt(hue, Math.max(0.0, chroma), Math.clamp(tone, 0.0, 100.0)));
    }

    /// Converts an opaque or alpha-bearing ARGB integer to HCT.
    public static Hct fromArgb(int argb) {
        return new Hct(argb);
    }

    /// Converts an Oruto color value to HCT in sRGB.
    public static Hct fromColor(Color color) {
        return new Hct(color.toArgb8());
    }

    /// CAM16 hue angle in degrees `[0, 360)`.
    public double hue() { return hue; }

    /// CAM16 chroma.
    public double chroma() { return chroma; }

    /// CIE L* tone `[0, 100]`.
    public double tone() { return tone; }

    /// Packed opaque sRGB ARGB integer.
    public int toArgb() { return argb; }

    /// Converts this HCT color to an opaque sRGB Oruto `Color`.
    public Color toColor() { return Color.argb8(argb); }

    /// Returns a new HCT color with the requested hue and existing chroma/tone.
    public Hct withHue(double newHue) {
        return from(newHue, chroma, tone);
    }

    /// Returns a new HCT color with the requested chroma and existing hue/tone.
    public Hct withChroma(double newChroma) {
        return from(hue, newChroma, tone);
    }

    /// Returns a new HCT color with the requested tone and existing hue/chroma.
    public Hct withTone(double newTone) {
        return from(hue, chroma, newTone);
    }

    /// Whether a hue angle lies in the perceptual blue range.
    public static boolean isBlue(double hue) {
        double h = ColorMath.sanitizeDegreesDouble(hue);
        return h >= 250.0 && h < 270.0;
    }

    /// Whether a hue angle lies in the perceptual yellow range.
    public static boolean isYellow(double hue) {
        double h = ColorMath.sanitizeDegreesDouble(hue);
        return h >= 105.0 && h < 125.0;
    }

    /// Whether a hue angle lies in the perceptual cyan range.
    public static boolean isCyan(double hue) {
        double h = ColorMath.sanitizeDegreesDouble(hue);
        return h >= 170.0 && h < 207.0;
    }

    /// Translates this color into `vc` while preserving its CAM16 appearance.
    public Hct inViewingConditions(ViewingConditions vc) {
        Cam16 cam16 = Cam16.fromArgb(toArgb());
        double[] viewedInVc = cam16.xyzInViewingConditions(vc);
        Cam16 recastInVc = Cam16.fromXyzInViewingConditions(
                viewedInVc[0], viewedInVc[1], viewedInVc[2], ViewingConditions.DEFAULT);
        return from(recastInVc.hue(), recastInVc.chroma(), ColorMath.lstarFromY(viewedInVc[1]));
    }

    /// Detects dark yellow-green olive colors considered visually unpleasant in Material 3.
    public static boolean isDisliked(Hct hct) {
        boolean huePasses = Math.round(hct.hue) >= 90.0 && Math.round(hct.hue) <= 111.0;
        boolean chromaPasses = Math.round(hct.chroma) > 16.0;
        boolean tonePasses = Math.round(hct.tone) < 65.0;
        return huePasses && chromaPasses && tonePasses;
    }

    /// Brightens disliked dark olive-yellow hues to tone 70 while preserving hue and chroma.
    public static Hct fixIfDisliked(Hct hct) {
        return isDisliked(hct) ? from(hct.hue, hct.chroma, 70.0) : hct;
    }

    /// Compares packed ARGB equality.
    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof Hct h && h.argb == argb;
    }

    /// Hashes the packed ARGB value.
    @Override
    public int hashCode() {
        return Integer.hashCode(argb);
    }

    /// Formats rounded HCT coordinates for diagnostics.
    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "Hct(H=%.1f, C=%.1f, T=%.1f, #%06X)",
                hue, chroma, tone, argb & 0xFFFFFF);
    }
}
