package org.glavo.oruto.widgets;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.ColorStop;
import org.glavo.oruto.scene.GradientInterpolation;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java gradient stop color sampler supporting all {@link GradientInterpolation} working spaces.
@NotNullByDefault
final class GradientStopSampler {
    /// Utility class only.
    private GradientStopSampler() {}

    /// Evaluates the interpolated color at normalized {@code offset} inside ordered {@code stops}.
    static Color sample(@Unmodifiable List<ColorStop> stops, float offset, GradientInterpolation space) {
        float t = Math.clamp(offset, 0f, 1f);
        if (stops.isEmpty()) return Color.BLACK;
        var first = stops.getFirst();
        if (t <= first.offset()) return first.color().toSRGB();
        var last = stops.getLast();
        if (t >= last.offset()) return last.color().toSRGB();

        for (int i = 0; i < stops.size() - 1; i++) {
            var a = stops.get(i);
            var b = stops.get(i + 1);
            if (t >= a.offset() && t <= b.offset()) {
                float span = b.offset() - a.offset();
                if (span <= 1e-6f) {
                    return b.color().toSRGB();
                }
                float local = Math.clamp((t - a.offset()) / span, 0f, 1f);
                return lerp(a.color(), b.color(), local, space);
            }
        }
        return last.color().toSRGB();
    }

    /// Interpolates two colors in the specified working space and returns an sRGB result with clamped alpha.
    static Color lerp(Color from, Color to, float t, GradientInterpolation space) {
        float u = Math.clamp(t, 0f, 1f);
        return switch (space) {
            case SRGB -> {
                Color a = from.toSRGB();
                Color b = to.toSRGB();
                yield Color.srgb(
                        Math.clamp(a.c0() + (b.c0() - a.c0()) * u, 0f, 1f),
                        Math.clamp(a.c1() + (b.c1() - a.c1()) * u, 0f, 1f),
                        Math.clamp(a.c2() + (b.c2() - a.c2()) * u, 0f, 1f),
                        Math.clamp(a.alpha() + (b.alpha() - a.alpha()) * u, 0f, 1f));
            }
            case LINEAR_SRGB -> {
                Color a = from.toLinearSRGB();
                Color b = to.toLinearSRGB();
                yield Color.linearSRGB(
                        Math.clamp(a.c0() + (b.c0() - a.c0()) * u, 0f, 1f),
                        Math.clamp(a.c1() + (b.c1() - a.c1()) * u, 0f, 1f),
                        Math.clamp(a.c2() + (b.c2() - a.c2()) * u, 0f, 1f),
                        Math.clamp(a.alpha() + (b.alpha() - a.alpha()) * u, 0f, 1f)).toSRGB();
            }
            case OKLAB -> {
                Color mixed = from.lerpOklab(to, u).toSRGB();
                yield Color.srgb(
                        Math.clamp(mixed.c0(), 0f, 1f),
                        Math.clamp(mixed.c1(), 0f, 1f),
                        Math.clamp(mixed.c2(), 0f, 1f),
                        Math.clamp(mixed.alpha(), 0f, 1f));
            }
        };
    }

    /// Formats a stop color as an uppercase/canonical hex string for semantics and tooltips.
    static String formatHex(Color color, boolean showAlpha) {
        return ColorPickerFormatCodec.formatColor(color, ColorFormat.HEX, showAlpha);
    }
}
