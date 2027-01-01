package org.glavo.oruto.core.style;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.jetbrains.annotations.NotNullByDefault;

/// Interpolates style values. Spring motion can extrapolate outside the unit interval.
@FunctionalInterface
@NotNullByDefault
public interface ValueInterpolator<T> {
    /// Linear scalar interpolation.
    ValueInterpolator<Float> FLOAT = (a, b, t) -> mix(a, b, t);

    /// Perceptual color interpolation with bounded alpha.
    ValueInterpolator<Color> COLOR = (a, b, t) -> a.lerpOklab(b, Math.clamp(t, 0f, 1f));

    /// Interpolates each radius independently, preserving nonnegative geometry.
    ValueInterpolator<CornerRadii> RADII = (a, b, t) -> new CornerRadii(
            Math.max(0, mix(a.topLeft(), b.topLeft(), t)),
            Math.max(0, mix(a.topRight(), b.topRight(), t)),
            Math.max(0, mix(a.bottomRight(), b.bottomRight(), t)),
            Math.max(0, mix(a.bottomLeft(), b.bottomLeft(), t)));

    /// Linearly interpolates normalized or logical 2D coordinates.
    ValueInterpolator<Point> POINT = (a, b, t) -> new Point(
            mix(a.x(), b.x(), t),
            mix(a.y(), b.y(), t));

    /// Returns the presented value at the supplied fraction.
    T interpolate(T from, T to, float fraction);

    /// Mixes scalar components with a common weight.
    private static float mix(float a, float b, float t) {
        return Math.fma(b - a, t, a);
    }
}
