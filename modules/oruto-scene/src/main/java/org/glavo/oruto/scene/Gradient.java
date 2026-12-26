package org.glavo.oruto.scene;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Point;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Gradient factories. Two-color overloads clamp outside the unit interval.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Gradient {
    /// No instances.
    private Gradient() {
    }

    /// Accepts two or more stops in nondecreasing order.
    static @Unmodifiable List<ColorStop> checkedStops(List<ColorStop> stops) {
        @Unmodifiable List<ColorStop> copy = List.copyOf(stops);
        if (copy.size() < 2) {
            throw new IllegalArgumentException("At least two gradient stops required");
        }
        for (int i = 1; i < copy.size(); i++) {
            if (copy.get(i).offset() < copy.get(i - 1).offset()) {
                throw new IllegalArgumentException("Unordered gradient stops");
            }
        }
        return copy;
    }

    /// Places colors at offsets zero and one.
    private static @Unmodifiable List<ColorStop> endpoints(Color first, Color last) {
        return List.of(new ColorStop(0, first), new ColorStop(1, last));
    }

    /// Creates a clamped linear gradient in sRGB.
    public static LinearGradient linear(float x0, float y0, float x1, float y1,
                                        Color startColor, Color endColor) {
        return linear(new Point(x0, y0), new Point(x1, y1), endpoints(startColor, endColor),
                GradientSpread.CLAMP, GradientInterpolation.SRGB);
    }

    /// Creates a clamped linear gradient in OKLab.
    public static LinearGradient linearOklab(float x0, float y0, float x1, float y1,
                                             Color startColor, Color endColor) {
        return linear(new Point(x0, y0), new Point(x1, y1), endpoints(startColor, endColor),
                GradientSpread.CLAMP, GradientInterpolation.OKLAB);
    }

    /// Creates a linear gradient with explicit interpolation and boundary behavior.
    public static LinearGradient linear(Point start, Point end, List<ColorStop> stops,
                                         GradientSpread spread, GradientInterpolation interpolation) {
        return new LinearGradient(start, end, stops, spread, interpolation);
    }

    /// Creates a clamped radial gradient in sRGB.
    public static RadialGradient radial(float cx, float cy, float radius,
                                        Color innerColor, Color outerColor) {
        return radial(new Point(cx, cy), radius, endpoints(innerColor, outerColor),
                GradientSpread.CLAMP, GradientInterpolation.SRGB);
    }

    /// Creates a clamped radial gradient in OKLab.
    public static RadialGradient radialOklab(float cx, float cy, float radius,
                                             Color innerColor, Color outerColor) {
        return radial(new Point(cx, cy), radius, endpoints(innerColor, outerColor),
                GradientSpread.CLAMP, GradientInterpolation.OKLAB);
    }

    /// Creates a radial gradient with explicit interpolation and boundary behavior.
    public static RadialGradient radial(Point center, float radius, List<ColorStop> stops,
                                         GradientSpread spread, GradientInterpolation interpolation) {
        return new RadialGradient(center, radius, stops, spread, interpolation);
    }
}
