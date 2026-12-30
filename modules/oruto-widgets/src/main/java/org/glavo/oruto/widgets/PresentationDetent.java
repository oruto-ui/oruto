package org.glavo.oruto.widgets;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Resting height stop for a bottom {@link SheetWidget}.
@NotNullByDefault
public sealed interface PresentationDetent
        permits PresentationDetent.Fraction, PresentationDetent.Height, PresentationDetent.FitContent {
    /// Half-height resting peek detent (`0.5` of viewport height).
    PresentationDetent MEDIUM = fraction(0.5f);
    /// Full-height expanded detent (`0.92` of viewport height).
    PresentationDetent LARGE = fraction(0.92f);
    /// Content-wrapping detent capped at `0.92` of viewport height.
    PresentationDetent FIT_CONTENT = fitContent(0.92f);
    /// Default damping factor applied when dragging past a blocked boundary.
    float RUBBER_BAND_FACTOR = 0.25f;

    /// Resolves target sheet height in logical units for the supplied viewport and content heights.
    float resolveHeight(float viewportHeight, float contentHeight);

    /// Creates a proportional viewport-height detent in `(0, 1]`.
    static PresentationDetent fraction(float value) {
        return new Fraction(value);
    }

    /// Creates a fixed logical-height detent (`> 0`), clamped to the viewport height.
    static PresentationDetent height(float logicalHeight) {
        return new Height(logicalHeight);
    }

    /// Creates a content-fitting detent capped at `0.92` of viewport height.
    static PresentationDetent fitContent() {
        return FIT_CONTENT;
    }

    /// Creates a content-fitting detent capped at `maxFraction` of viewport height.
    static PresentationDetent fitContent(float maxFraction) {
        return new FitContent(maxFraction);
    }

    /// Applies damped rubber-band resistance beyond `[minValue, maxValue]`.
    static float applyRubberBand(float value, float minValue, float maxValue,
                                 boolean dampBelowMin, boolean dampAboveMax) {
        if (dampBelowMin && value < minValue) {
            return minValue + (value - minValue) * RUBBER_BAND_FACTOR;
        }
        if (dampAboveMax && value > maxValue) {
            return maxValue + (value - maxValue) * RUBBER_BAND_FACTOR;
        }
        return value;
    }

    /// Proportional height detent relative to the enclosing viewport height.
    @NotNullByDefault
    record Fraction(float value) implements PresentationDetent {
        /// Validates that `value` lies in `(0, 1]`.
        public Fraction {
            if (!Float.isFinite(value) || value <= 0f || value > 1f) {
                throw new IllegalArgumentException("Fraction detent must be in (0, 1]: " + value);
            }
        }

        /// Resolves to `viewportHeight * value`.
        @Override
        public float resolveHeight(float viewportHeight, float contentHeight) {
            return Math.max(0f, viewportHeight) * value;
        }
    }

    /// Fixed logical-height detent clamped to the enclosing viewport height.
    @NotNullByDefault
    record Height(float logicalHeight) implements PresentationDetent {
        /// Validates that `logicalHeight` is finite and positive.
        public Height {
            if (!Float.isFinite(logicalHeight) || logicalHeight <= 0f) {
                throw new IllegalArgumentException("Height detent must be positive: " + logicalHeight);
            }
        }

        /// Resolves to `min(viewportHeight, logicalHeight)`.
        @Override
        public float resolveHeight(float viewportHeight, float contentHeight) {
            return Math.min(Math.max(0f, viewportHeight), logicalHeight);
        }
    }

    /// Wraps measured sheet content height up to `viewportHeight * maxFraction`.
    @NotNullByDefault
    record FitContent(float maxFraction) implements PresentationDetent {
        /// Validates that `maxFraction` lies in `(0, 1]`.
        public FitContent {
            if (!Float.isFinite(maxFraction) || maxFraction <= 0f || maxFraction > 1f) {
                throw new IllegalArgumentException("FitContent maxFraction must be in (0, 1]: " + maxFraction);
            }
        }

        /// Resolves to `min(contentHeight, viewportHeight * maxFraction)`.
        @Override
        public float resolveHeight(float viewportHeight, float contentHeight) {
            float limit = Math.max(0f, viewportHeight) * maxFraction;
            return Math.min(Math.max(0f, contentHeight), limit);
        }
    }
}
