package org.glavo.oruto.core.animation;

import org.glavo.oruto.scene.composition.CompositionCurve;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Maps normalized time to progress. Curves can overshoot the target.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface Easing {
    /// Constant speed.
    Easing LINEAR = fromCurve(new CompositionCurve.Linear());
    /// Accelerates from rest.
    Easing EASE_IN = cubicBezier(0.42f, 0, 1, 1);
    /// Slows down to rest.
    Easing EASE_OUT = cubicBezier(0, 0, 0.58f, 1);
    /// Accelerates and then decelerates.
    Easing EASE_IN_OUT = cubicBezier(0.42f, 0, 0.58f, 1);

    /// Evaluates the curve at a time fraction in [0, 1].
    float apply(float fraction);

    /// Returns an immutable equivalent for independent composition, or null for UI-only easings.
    default @Nullable CompositionCurve toCompositionCurve() {
        return null;
    }

    /// Defines a unit cubic with monotonic time and unrestricted finite progress controls.
    static Easing cubicBezier(float x1, float y1, float x2, float y2) {
        return fromCurve(new CompositionCurve.CubicBezier(x1, y1, x2, y2));
    }

    /// Shares a single curve implementation between UI and render samples.
    private static Easing fromCurve(CompositionCurve curve) {
        /// A built-in easing backed by pure composition data.
        @NotNullByDefault
        record BuiltIn(CompositionCurve curve) implements Easing {
            /// Evaluates the same curve on the UI thread.
            @Override public float apply(float fraction) { return curve.sample(fraction); }

            /// Exposes the backing descriptor.
            @Override public CompositionCurve toCompositionCurve() { return curve; }
        }
        return new BuiltIn(curve);
    }
}
