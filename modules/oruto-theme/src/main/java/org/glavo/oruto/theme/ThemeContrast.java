package org.glavo.oruto.theme;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared WCAG relative luminance, contrast ratio, accessible foreground selection, and alpha utilities.
@NotNullByDefault
public final class ThemeContrast {
    /// Utility class only.
    private ThemeContrast() {}

    /// Computes WCAG 2.1 relative luminance in `[0, 1]` for {@code color}.
    public static float relativeLuminance(Color color) {
        Objects.requireNonNull(color, "color");
        var linear = color.toLinearSRGB();
        float r = Math.max(0f, linear.c0());
        float g = Math.max(0f, linear.c1());
        float b = Math.max(0f, linear.c2());
        return 0.2126f * r + 0.7152f * g + 0.0722f * b;
    }

    /// Computes WCAG 2.1 contrast ratio in `[1, 21]` between two opaque colors.
    public static float contrastRatio(Color a, Color b) {
        float l1 = relativeLuminance(a);
        float l2 = relativeLuminance(b);
        float hi = Math.max(l1, l2);
        float lo = Math.min(l1, l2);
        return (hi + 0.05f) / (lo + 0.05f);
    }

    /// Computes WCAG 2.1 contrast ratio in `[1, 21]` between two luminance values scaled to `0..100`.
    public static double ratioOfYs(double y1, double y2) {
        double lighter = Math.max(y1, y2);
        double darker = lighter == y2 ? y1 : y2;
        return (lighter + 5.0) / (darker + 5.0);
    }

    /// Selects pure white or pure black foreground maximizing WCAG contrast on {@code fill}.
    public static Color pickOnColor(Color fill) {
        return contrastRatio(fill, Color.WHITE) >= contrastRatio(fill, Color.BLACK)
                ? Color.WHITE : Color.BLACK;
    }

    /// Returns a copy of {@code color} with straight alpha clamped to `[0, 1]`.
    public static Color withAlpha(Color color, float alpha) {
        Objects.requireNonNull(color, "color");
        return Color.of(color.space(), color.c0(), color.c1(), color.c2(), Math.clamp(alpha, 0f, 1f));
    }
}
