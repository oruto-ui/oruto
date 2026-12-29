package org.glavo.oruto.theme.material3.color;

import org.jetbrains.annotations.NotNullByDefault;

/// WCAG relative luminance and CIE L* tone contrast solver.
@NotNullByDefault
public final class Contrast {
    /// Static contrast helpers only.
    private Contrast() {}

    /// Converts CIE L* tone (`0..100`) to relative luminance Y (`0..100`).
    public static double yFromLstar(double lstar) {
        return ColorMath.yFromLstar(lstar);
    }

    /// Converts relative luminance Y (`0..100`) to CIE L* tone (`0..100`).
    public static double lstarFromY(double y) {
        return ColorMath.lstarFromY(y);
    }

    /// Computes the WCAG contrast ratio (`1..21`) between two relative luminance values in `0..100`.
    public static double ratioOfYs(double y1, double y2) {
        double lighter = Math.max(y1, y2);
        double darker = lighter == y2 ? y1 : y2;
        return (lighter + 5.0) / (darker + 5.0);
    }

    /// Computes the WCAG contrast ratio (`1..21`) between two CIE L* tones clamped to `0..100`.
    public static double ratioOfTones(double t1, double t2) {
        return ratioOfYs(yFromLstar(Math.clamp(t1, 0.0, 100.0)), yFromLstar(Math.clamp(t2, 0.0, 100.0)));
    }

    /// Returns a lighter tone meeting `ratio` against `tone`, or `-1.0` if impossible.
    public static double lighter(double tone, double ratio) {
        if (tone < 0.0 || tone > 100.0) return -1.0;
        double darkY = yFromLstar(tone);
        double lightY = ratio * (darkY + 5.0) - 5.0;
        if (lightY < 0.0 || lightY > 100.0) return -1.0;
        double realContrast = ratioOfYs(lightY, darkY);
        if (realContrast < ratio && Math.abs(realContrast - ratio) > 0.04) return -1.0;
        double result = lstarFromY(lightY) + 0.4;
        return result < 0.0 || result > 100.0 ? -1.0 : result;
    }

    /// Returns a lighter tone meeting `ratio` against `tone`, clamping to `100.0` when unattainable.
    public static double lighterUnsafe(double tone, double ratio) {
        double lighterSafe = lighter(tone, ratio);
        return lighterSafe < 0.0 ? 100.0 : lighterSafe;
    }

    /// Returns a darker tone meeting `ratio` against `tone`, or `-1.0` if impossible.
    public static double darker(double tone, double ratio) {
        if (tone < 0.0 || tone > 100.0) return -1.0;
        double lightY = yFromLstar(tone);
        double darkY = ((lightY + 5.0) / ratio) - 5.0;
        if (darkY < 0.0 || darkY > 100.0) return -1.0;
        double realContrast = ratioOfYs(lightY, darkY);
        if (realContrast < ratio && Math.abs(realContrast - ratio) > 0.04) return -1.0;
        double result = lstarFromY(darkY) - 0.4;
        return result < 0.0 || result > 100.0 ? -1.0 : result;
    }

    /// Returns a darker tone meeting `ratio` against `tone`, clamping to `0.0` when unattainable.
    public static double darkerUnsafe(double tone, double ratio) {
        double darkerSafe = darker(tone, ratio);
        return darkerSafe < 0.0 ? 0.0 : darkerSafe;
    }
}
