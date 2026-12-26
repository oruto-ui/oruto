package org.glavo.oruto.base.geometry;

import org.jetbrains.annotations.NotNullByDefault;

/// Axis-aligned rectangle with exclusive right and bottom edges.
@SuppressWarnings("exports")
@NotNullByDefault
public record Rect(float x, float y, float width, float height) {
    /// Empty rectangle at the origin.
    public static final Rect EMPTY = new Rect(0, 0, 0, 0);

    /// Rejects invalid dimensions and unrepresentable edges.
    public Rect {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !(width >= 0 && height >= 0)
                || !Float.isFinite(x + width) || !Float.isFinite(y + height)) {
            throw new IllegalArgumentException("Invalid rectangle");
        }
    }

    /// Creates a rectangle from ordered edges.
    public static Rect ofLTRB(float left, float top, float right, float bottom) {
        return new Rect(left, top, right - left, bottom - top);
    }

    /// Left edge.
    public float minX() {
        return x;
    }

    /// Top edge.
    public float minY() {
        return y;
    }

    /// Horizontal midpoint.
    public float centerX() {
        return x + width / 2;
    }

    /// Vertical midpoint.
    public float centerY() {
        return y + height / 2;
    }

    /// Exclusive right edge.
    public float maxX() {
        return x + width;
    }

    /// Exclusive bottom edge.
    public float maxY() {
        return y + height;
    }

    /// Returns the dimensions.
    public Size size() {
        return new Size(width, height);
    }

    /// Returns whether the area is zero.
    public boolean isEmpty() {
        return width == 0 || height == 0;
    }

    /// Tests half-open containment.
    public boolean contains(float px, float py) {
        return px >= x && py >= y && px < maxX() && py < maxY();
    }

    /// Tests for positive-area overlap.
    public boolean intersects(Rect other) {
        return !isEmpty() && !other.isEmpty() && x < other.maxX() && other.x < maxX()
                && y < other.maxY() && other.y < maxY();
    }

    /// Returns the overlap or EMPTY.
    public Rect intersect(Rect other) {
        if (!intersects(other)) {
            return EMPTY;
        }
        float left = Math.max(x, other.x);
        float top = Math.max(y, other.y);
        return new Rect(left, top, Math.min(maxX(), other.maxX()) - left,
                Math.min(maxY(), other.maxY()) - top);
    }

    /// Returns the bounding rectangle, ignoring empty operands.
    public Rect union(Rect other) {
        if (isEmpty()) {
            return other;
        }
        if (other.isEmpty()) {
            return this;
        }
        float left = Math.min(x, other.x);
        float top = Math.min(y, other.y);
        return new Rect(left, top, Math.max(maxX(), other.maxX()) - left,
                Math.max(maxY(), other.maxY()) - top);
    }

    /// Moves edges inward, collapsing crossed edges at their midpoint.
    public Rect inset(float dx, float dy) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy)) {
            throw new IllegalArgumentException("Invalid inset");
        }
        dx = Math.min(dx, width / 2);
        dy = Math.min(dy, height / 2);
        // Clamp against subnormal half-rounding where width - 2 * dx can become negative.
        return new Rect(x + dx, y + dy, Math.max(0f, width - 2 * dx), Math.max(0f, height - 2 * dy));
    }

    /// Moves edges outward.
    public Rect outset(float dx, float dy) {
        return inset(-dx, -dy);
    }
}
