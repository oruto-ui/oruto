package org.glavo.oruto.scene.composition;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Bounded, strongly typed, zero-reflection expression evaluated purely on primitive stack values.
///
/// Depth is strictly capped at {@value #MAX_DEPTH} so evaluation is bounded and AOT-safe with zero
/// heap allocations per frame.
@NotNullByDefault
public sealed interface ScrollExpression {
    /// Maximum allowed expression tree depth.
    int MAX_DEPTH = 32;

    /// Evaluates this expression against {@code lookup} without allocating.
    float evaluate(ScrollStateLookup lookup);

    /// Depth of this expression tree (`1` for leaves).
    int depth();

    /// Creates a constant expression.
    static ScrollExpression constant(float value) {
        requireFinite(value, "value");
        return new Constant(value);
    }

    /// Reads horizontal scroll offset from the given {@link org.glavo.oruto.scene.tree.ScrollNode} ID.
    static ScrollExpression scrollOffsetX(long scrollNodeId) {
        return new Source(scrollNodeId, ScrollSourceField.OFFSET_X, 0f);
    }

    /// Reads vertical scroll offset from the given {@link org.glavo.oruto.scene.tree.ScrollNode} ID.
    static ScrollExpression scrollOffsetY(long scrollNodeId) {
        return new Source(scrollNodeId, ScrollSourceField.OFFSET_Y, 0f);
    }

    /// Reads normalized horizontal progress in `[0, 1]` over `[0, maxExtent]`.
    static ScrollExpression scrollProgressX(long scrollNodeId, float maxExtent) {
        requirePositiveFinite(maxExtent, "maxExtent");
        return new Source(scrollNodeId, ScrollSourceField.PROGRESS_X, maxExtent);
    }

    /// Reads normalized vertical progress in `[0, 1]` over `[0, maxExtent]`.
    static ScrollExpression scrollProgressY(long scrollNodeId, float maxExtent) {
        requirePositiveFinite(maxExtent, "maxExtent");
        return new Source(scrollNodeId, ScrollSourceField.PROGRESS_Y, maxExtent);
    }

    /// Returns `this + other`.
    default ScrollExpression add(ScrollExpression other) {
        Objects.requireNonNull(other, "other");
        return checkDepth(new Binary(BinaryOp.ADD, this, other));
    }

    /// Returns `this + delta`.
    default ScrollExpression add(float delta) {
        return add(constant(delta));
    }

    /// Returns `this - other`.
    default ScrollExpression subtract(ScrollExpression other) {
        Objects.requireNonNull(other, "other");
        return checkDepth(new Binary(BinaryOp.SUB, this, other));
    }

    /// Returns `this * other`.
    default ScrollExpression multiply(ScrollExpression other) {
        Objects.requireNonNull(other, "other");
        return checkDepth(new Binary(BinaryOp.MUL, this, other));
    }

    /// Returns `this * factor`.
    default ScrollExpression multiply(float factor) {
        return multiply(constant(factor));
    }

    /// Clamps this expression into `[min, max]`.
    default ScrollExpression clamp(float min, float max) {
        requireFinite(min, "min");
        requireFinite(max, "max");
        if (min > max) throw new IllegalArgumentException("min > max: " + min + " > " + max);
        return checkDepth(new Clamp(this, min, max));
    }

    /// Returns `|this|`.
    default ScrollExpression abs() {
        return checkDepth(new Abs(this));
    }

    /// Clamped linear remap from `[inMin, inMax]` to `[outMin, outMax]`.
    default ScrollExpression remap(float inMin, float inMax, float outMin, float outMax) {
        requireFinite(inMin, "inMin");
        requireFinite(inMax, "inMax");
        requireFinite(outMin, "outMin");
        requireFinite(outMax, "outMax");
        if (inMin == inMax) throw new IllegalArgumentException("Degenerate remap domain");
        return checkDepth(new Remap(this, inMin, inMax, outMin, outMax));
    }

    /// Hermite smoothstep (`3t² - 2t³`) over `[edge0, edge1]`, clamped to `[0, 1]`.
    default ScrollExpression smoothstep(float edge0, float edge1) {
        requireFinite(edge0, "edge0");
        requireFinite(edge1, "edge1");
        if (edge0 == edge1) throw new IllegalArgumentException("Degenerate smoothstep edges");
        return checkDepth(new Smoothstep(this, edge0, edge1));
    }

    /// Linearly interpolates `start + (end - start) * clamp(this, 0, 1)`.
    default ScrollExpression lerp(float start, float end) {
        requireFinite(start, "start");
        requireFinite(end, "end");
        return checkDepth(new Lerp(this, start, end));
    }

    /// Validates depth does not exceed {@link #MAX_DEPTH}.
    private static ScrollExpression checkDepth(ScrollExpression expr) {
        if (expr.depth() > MAX_DEPTH) {
            throw new IllegalArgumentException("ScrollExpression depth exceeds maximum " + MAX_DEPTH);
        }
        return expr;
    }

    /// Validates a finite scalar.
    private static void requireFinite(float value, String name) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException("Nonfinite " + name + ": " + value);
    }

    /// Validates a strictly positive finite scalar.
    private static void requirePositiveFinite(float value, String name) {
        if (!Float.isFinite(value) || value <= 0f) {
            throw new IllegalArgumentException(name + " must be positive finite: " + value);
        }
    }

    /// Binary arithmetic operator tag.
    @NotNullByDefault
    enum BinaryOp { ADD, SUB, MUL }

    /// Constant leaf node.
    @NotNullByDefault
    record Constant(float value) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) { return value; }
        @Override public int depth() { return 1; }
    }

    /// Scroll-node source leaf node.
    @NotNullByDefault
    record Source(long scrollNodeId, ScrollSourceField field, float maxExtent) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) {
            float raw = lookup.get(scrollNodeId, field);
            return switch (field) {
                case OFFSET_X, OFFSET_Y -> raw;
                case PROGRESS_X, PROGRESS_Y -> Math.clamp(raw / maxExtent, 0f, 1f);
            };
        }

        @Override public int depth() { return 1; }
    }

    /// Binary combination node.
    @NotNullByDefault
    record Binary(BinaryOp op, ScrollExpression left, ScrollExpression right) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) {
            float l = left.evaluate(lookup);
            float r = right.evaluate(lookup);
            return switch (op) {
                case ADD -> l + r;
                case SUB -> l - r;
                case MUL -> l * r;
            };
        }

        @Override public int depth() { return 1 + Math.max(left.depth(), right.depth()); }
    }

    /// Absolute value unary node.
    @NotNullByDefault
    record Abs(ScrollExpression input) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) { return Math.abs(input.evaluate(lookup)); }
        @Override public int depth() { return 1 + input.depth(); }
    }

    /// Clamping unary node.
    @NotNullByDefault
    record Clamp(ScrollExpression input, float min, float max) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) {
            return Math.clamp(input.evaluate(lookup), min, max);
        }

        @Override public int depth() { return 1 + input.depth(); }
    }

    /// Clamped linear remap node.
    @NotNullByDefault
    record Remap(ScrollExpression input, float inMin, float inMax, float outMin, float outMax) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) {
            float t = Math.clamp((input.evaluate(lookup) - inMin) / (inMax - inMin), 0f, 1f);
            return outMin + (outMax - outMin) * t;
        }

        @Override public int depth() { return 1 + input.depth(); }
    }

    /// Hermite smoothstep node.
    @NotNullByDefault
    record Smoothstep(ScrollExpression input, float edge0, float edge1) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) {
            float t = Math.clamp((input.evaluate(lookup) - edge0) / (edge1 - edge0), 0f, 1f);
            return t * t * (3f - 2f * t);
        }

        @Override public int depth() { return 1 + input.depth(); }
    }

    /// Normalized linear interpolation node.
    @NotNullByDefault
    record Lerp(ScrollExpression input, float start, float end) implements ScrollExpression {
        @Override public float evaluate(ScrollStateLookup lookup) {
            float t = Math.clamp(input.evaluate(lookup), 0f, 1f);
            return start + (end - start) * t;
        }

        @Override public int depth() { return 1 + input.depth(); }
    }
}
