package org.glavo.oruto.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// Increment granularity supported by {@link RatingWidget} and {@link Rating}.
@NotNullByDefault
public enum RatingPrecision {
    /// Whole-star steps (`1.0`).
    FULL(1.0),
    /// Half-star steps (`0.5`).
    HALF(0.5);

    /// Numeric step size in star units.
    private final double step;

    /// Initializes precision granularity.
    RatingPrecision(double step) {
        this.step = step;
    }

    /// Returns the numeric increment (`1.0` or `0.5`).
    public double step() {
        return step;
    }
}
