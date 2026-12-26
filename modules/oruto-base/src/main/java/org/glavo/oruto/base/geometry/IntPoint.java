package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// A position in two dimensions.
@SuppressWarnings("exports")
@NotNullByDefault
public record IntPoint(int x, int y) {
    /// The origin.
    public static final IntPoint ZERO = new IntPoint(0, 0);

    /// Translates exactly, throwing ArithmeticException on overflow.
    public IntPoint translate(int dx, int dy) {
        return new IntPoint(Math.addExact(x, dx), Math.addExact(y, dy));
    }
}
