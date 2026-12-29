package org.glavo.oruto.theme.material3.color;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Lazily cached Material Design 3 tonal palette indexed by CIE L* tone (`0..100`).
@NotNullByDefault
public final class TonalPalette {
    /// Fixed CAM16 hue in degrees `[0, 360)`.
    private final double hue;
    /// Target CAM16 chroma.
    private final double chroma;
    /// Representative key color in HCT.
    private final Hct keyColor;
    /// Lazily populated tone-to-ARGB cache.
    private final ConcurrentHashMap<Integer, Integer> cache = new ConcurrentHashMap<>();

    /// Stores the palette coordinates and representative key color.
    private TonalPalette(double hue, double chroma, Hct keyColor) {
        this.hue = ColorMath.sanitizeDegreesDouble(hue);
        this.chroma = Math.max(0.0, chroma);
        this.keyColor = keyColor;
    }

    /// Builds a tonal palette from an opaque ARGB color.
    public static TonalPalette fromArgb(int argb) {
        return fromHct(Hct.fromArgb(argb));
    }

    /// Builds a tonal palette from an Oruto color.
    public static TonalPalette fromColor(Color color) {
        return fromHct(Hct.fromColor(color));
    }

    /// Builds a tonal palette anchored to an HCT color.
    public static TonalPalette fromHct(Hct hct) {
        return new TonalPalette(hct.hue(), hct.chroma(), hct);
    }

    /// Builds a tonal palette from explicit CAM16 hue and chroma, solving its representative key color.
    public static TonalPalette fromHueAndChroma(double hue, double chroma) {
        double sanitizedHue = ColorMath.sanitizeDegreesDouble(hue);
        double clampedChroma = Math.max(0.0, chroma);
        return new TonalPalette(sanitizedHue, clampedChroma, computeKeyColor(sanitizedHue, clampedChroma));
    }

    /// Resolves the representative key color closest to tone 50 that achieves `requestedChroma`,
    /// or the highest achievable chroma via binary search over integer tones `[0, 100]`.
    private static Hct computeKeyColor(double hue, double requestedChroma) {
        Map<Integer, Double> chromaCache = new HashMap<>();
        int pivotTone = 50;
        int toneStepSize = 1;
        double epsilon = 0.01;
        int lowerTone = 0;
        int upperTone = 100;
        while (lowerTone < upperTone) {
            int midTone = (lowerTone + upperTone) / 2;
            double midChroma = maxChroma(hue, midTone, chromaCache);
            boolean isAscending = midChroma < maxChroma(hue, midTone + toneStepSize, chromaCache);
            boolean sufficientChroma = midChroma >= requestedChroma - epsilon;
            if (sufficientChroma) {
                if (Math.abs(lowerTone - pivotTone) < Math.abs(upperTone - pivotTone)) {
                    upperTone = midTone;
                } else {
                    if (lowerTone == midTone) {
                        return Hct.from(hue, requestedChroma, lowerTone);
                    }
                    lowerTone = midTone;
                }
            } else {
                if (isAscending) {
                    lowerTone = midTone + toneStepSize;
                } else {
                    upperTone = midTone;
                }
            }
        }
        return Hct.from(hue, requestedChroma, lowerTone);
    }

    /// Computes and caches the maximum in-gamut CAM16 chroma at an integer tone.
    private static double maxChroma(double hue, int tone, Map<Integer, Double> cache) {
        return cache.computeIfAbsent(tone, t -> Hct.from(hue, 200.0, t).chroma());
    }

    /// Returns the packed opaque ARGB color at the requested integer tone (`0..100`).
    public int tone(int tone) {
        int clamped = Math.clamp(tone, 0, 100);
        return cache.computeIfAbsent(clamped, t -> Hct.from(hue, chroma, t).toArgb());
    }

    /// Returns the Oruto sRGB `Color` at the requested integer tone (`0..100`).
    public Color colorAtTone(int tone) {
        return Color.argb8(tone(tone));
    }

    /// Returns the palette's HCT color at an arbitrary tone (`0..100`).
    public Hct hctAtTone(double tone) {
        return Hct.from(hue, chroma, Math.clamp(tone, 0.0, 100.0));
    }

    /// Representative key color for this palette.
    public Hct keyColor() { return keyColor; }

    /// Palette hue in degrees `[0, 360)`.
    public double hue() { return hue; }

    /// Palette target chroma.
    public double chroma() { return chroma; }
}
