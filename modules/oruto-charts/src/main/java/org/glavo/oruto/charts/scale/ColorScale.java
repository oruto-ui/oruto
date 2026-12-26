package org.glavo.oruto.charts.scale;

import org.glavo.oruto.base.color.Color;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Continuous perceptually uniform color scale mapping {@code t in [0, 1]} to an sRGB {@link Color}.
@NotNullByDefault
public final class ColorScale {
    /// Viridis perceptually uniform sequential scale.
    public static final ColorScale VIRIDIS = linear(
            Color.argb8(0xff440154), Color.argb8(0xff3b528b), Color.argb8(0xff21918c),
            Color.argb8(0xff5ec962), Color.argb8(0xfffde725));

    /// Plasma perceptually uniform sequential scale.
    public static final ColorScale PLASMA = linear(
            Color.argb8(0xff0d0887), Color.argb8(0xff7e03a8), Color.argb8(0xffcc4778),
            Color.argb8(0xfff89540), Color.argb8(0xfff0f921));

    /// Inferno perceptually uniform sequential scale.
    public static final ColorScale INFERNO = linear(
            Color.argb8(0xff000004), Color.argb8(0xff57106e), Color.argb8(0xffbb3754),
            Color.argb8(0xfff98e09), Color.argb8(0xfffcffa4));

    /// Cividis colorblind-optimized sequential scale.
    public static final ColorScale CIVIDIS = linear(
            Color.argb8(0xff002051), Color.argb8(0xff3a4c6b), Color.argb8(0xff7c7b78),
            Color.argb8(0xffbbaf6f), Color.argb8(0xfffdea45));

    /// RdBu diverging scale (red -> neutral light -> blue).
    public static final ColorScale RDBU = linear(
            Color.argb8(0xffb2182b), Color.argb8(0xffef8a62), Color.argb8(0xfff7f7f7),
            Color.argb8(0xff67a9cf), Color.argb8(0xff2166ac));

    /// Ordered sRGB stops sampled uniformly across {@code [0, 1]}.
    private final Color @Unmodifiable [] stops;

    /// Validates at least two color stops.
    private ColorScale(Color[] stops) {
        if (stops.length < 2) {
            throw new IllegalArgumentException("ColorScale requires at least two stops");
        }
        this.stops = stops;
    }

    /// Creates a continuous scale interpolating across evenly spaced {@code stops} in sRGB.
    public static ColorScale linear(Color... stops) {
        Objects.requireNonNull(stops, "stops");
        Color[] copy = new Color[stops.length];
        for (int i = 0; i < stops.length; i++) {
            copy[i] = Objects.requireNonNull(stops[i], "stop").toSrgb();
        }
        return new ColorScale(copy);
    }

    /// Samples the scale at normalized parameter {@code t} (clamped to {@code [0, 1]}).
    public Color sample(double t) {
        if (!Double.isFinite(t)) return stops[0];
        double clamped = Math.max(0.0, Math.min(1.0, t));
        double pos = clamped * (stops.length - 1);
        int idx = Math.min(stops.length - 2, (int) Math.floor(pos));
        float f = (float) (pos - idx);
        Color a = stops[idx];
        Color b = stops[idx + 1];
        return Color.srgb(
                a.c0() + (b.c0() - a.c0()) * f,
                a.c1() + (b.c1() - a.c1()) * f,
                a.c2() + (b.c2() - a.c2()) * f,
                a.alpha() + (b.alpha() - a.alpha()) * f);
    }
}
