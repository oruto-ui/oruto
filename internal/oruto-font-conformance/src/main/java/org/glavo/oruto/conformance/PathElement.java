package org.glavo.oruto.conformance;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable path command emitted by {@link RegularizingPen} for command-level comparison.
@NotNullByDefault
public sealed interface PathElement
        permits PathElement.MoveTo, PathElement.LineTo, PathElement.QuadTo, PathElement.CurveTo {
    /// Normalizes negative zero to positive zero so record equality matches floating-point equality.
    static float normalizeZero(float value) {
        return value == 0.0f ? 0.0f : value;
    }

    /// Starts a new contour at {@code (x, y)}.
    @NotNullByDefault
    record MoveTo(float x, float y) implements PathElement {
        /// Normalizes signed zero coordinates.
        public MoveTo {
            x = normalizeZero(x);
            y = normalizeZero(y);
        }

        /// Formats the command in upstream fauntlet style.
        @Override public String toString() {
            return "MoveTo { x: " + x + ", y: " + y + " }";
        }
    }

    /// Draws a straight line segment to {@code (x, y)}.
    @NotNullByDefault
    record LineTo(float x, float y) implements PathElement {
        /// Normalizes signed zero coordinates.
        public LineTo {
            x = normalizeZero(x);
            y = normalizeZero(y);
        }

        /// Formats the command in upstream fauntlet style.
        @Override public String toString() {
            return "LineTo { x: " + x + ", y: " + y + " }";
        }
    }

    /// Draws a quadratic Bezier curve with control point {@code (cx0, cy0)} to {@code (x, y)}.
    @NotNullByDefault
    record QuadTo(float cx0, float cy0, float x, float y) implements PathElement {
        /// Normalizes signed zero coordinates.
        public QuadTo {
            cx0 = normalizeZero(cx0);
            cy0 = normalizeZero(cy0);
            x = normalizeZero(x);
            y = normalizeZero(y);
        }

        /// Formats the command in upstream fauntlet style.
        @Override public String toString() {
            return "QuadTo { cx0: " + cx0 + ", cy0: " + cy0 + ", x: " + x + ", y: " + y + " }";
        }
    }

    /// Draws a cubic Bezier curve with control points {@code (cx0, cy0)} and {@code (cx1, cy1)} to {@code (x, y)}.
    @NotNullByDefault
    record CurveTo(float cx0, float cy0, float cx1, float cy1, float x, float y) implements PathElement {
        /// Normalizes signed zero coordinates.
        public CurveTo {
            cx0 = normalizeZero(cx0);
            cy0 = normalizeZero(cy0);
            cx1 = normalizeZero(cx1);
            cy1 = normalizeZero(cy1);
            x = normalizeZero(x);
            y = normalizeZero(y);
        }

        /// Formats the command in upstream fauntlet style.
        @Override public String toString() {
            return "CurveTo { cx0: " + cx0 + ", cy0: " + cy0 + ", cx1: " + cx1 + ", cy1: " + cy1
                    + ", x: " + x + ", y: " + y + " }";
        }
    }
}
