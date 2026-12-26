package org.glavo.oruto.scene;

import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable stroke style with lengths in local units.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Stroke {
    /// Full stroke width.
    private final float width;
    /// Open endpoint treatment.
    private final LineCap cap;
    /// Corner treatment.
    private final LineJoin join;
    /// Maximum miter ratio.
    private final float miterLimit;
    /// Alternating dash and gap lengths.
    private final float @Unmodifiable [] pattern;
    /// Starting phase in local units.
    private final float dashOffset;

    /// Shares validated internal dash data between derived styles.
    private Stroke(float width, LineCap cap, LineJoin join, float miterLimit, float[] pattern, float dashOffset) {
        if (!(width > 0) || !Float.isFinite(width) || !(miterLimit >= 1)
                || !Float.isFinite(miterLimit) || !Float.isFinite(dashOffset)) {
            throw new IllegalArgumentException("Invalid stroke dimensions");
        }
        this.width = width;
        this.cap = Objects.requireNonNull(cap);
        this.join = Objects.requireNonNull(join);
        this.miterLimit = miterLimit;
        this.pattern = pattern;
        this.dashOffset = dashOffset;
    }

    /// Creates a solid stroke with butt caps and miter joins.
    public static Stroke width(float width) {
        return new Stroke(width, LineCap.BUTT, LineJoin.MITER, 4, new float[0], 0);
    }

    /// Full stroke width.
    public float width() {
        return width;
    }

    /// Current cap style.
    public LineCap cap() {
        return cap;
    }

    /// Replaces the cap style.
    public Stroke cap(LineCap value) {
        return new Stroke(width, value, join, miterLimit, pattern, dashOffset);
    }

    /// Uses butt caps.
    public Stroke capButt() {
        return cap(LineCap.BUTT);
    }

    /// Uses round caps.
    public Stroke capRound() {
        return cap(LineCap.ROUND);
    }

    /// Uses square caps.
    public Stroke capSquare() {
        return cap(LineCap.SQUARE);
    }

    /// Current join style.
    public LineJoin join() {
        return join;
    }

    /// Replaces the join style.
    public Stroke join(LineJoin value) {
        return new Stroke(width, cap, value, miterLimit, pattern, dashOffset);
    }

    /// Uses miter joins.
    public Stroke joinMiter() {
        return join(LineJoin.MITER);
    }

    /// Uses round joins.
    public Stroke joinRound() {
        return join(LineJoin.ROUND);
    }

    /// Uses bevel joins.
    public Stroke joinBevel() {
        return join(LineJoin.BEVEL);
    }

    /// Current miter ratio limit.
    public float miterLimit() {
        return miterLimit;
    }

    /// Sets a finite miter limit of at least one.
    public Stroke miterLimit(float value) {
        return new Stroke(width, cap, join, value, pattern, dashOffset);
    }

    /// Copies nonnegative lengths with a positive sum. An empty pattern restores a solid stroke.
    public Stroke dashed(float... pattern) {
        float[] copy = pattern.clone();
        boolean positive = false;
        for (float length : copy) {
            if (!Float.isFinite(length) || length < 0) {
                throw new IllegalArgumentException("Invalid dash length");
            }
            positive |= length > 0;
        }
        if (copy.length > 0 && !positive) {
            throw new IllegalArgumentException("Zero dash period");
        }
        return new Stroke(width, cap, join, miterLimit, copy, dashOffset);
    }

    /// Starting dash phase.
    public float dashOffset() {
        return dashOffset;
    }

    /// Sets the starting phase.
    public Stroke dashOffset(float value) {
        return new Stroke(width, cap, join, miterLimit, pattern, value);
    }

    /// Whether a dash pattern is active.
    public boolean isDashed() {
        return pattern.length != 0;
    }

    /// Number of dash and gap lengths.
    public int dashCount() {
        return pattern.length;
    }

    /// Length at a zero-based pattern index.
    public float dashLength(int index) {
        return pattern[index];
    }

    /// Maximum local reach of the selected cap and join.
    public float conservativeOutset() {
        float factor = cap == LineCap.SQUARE ? (float) Math.sqrt(2) : 1;
        return width * 0.5f * (join == LineJoin.MITER ? Math.max(factor, miterLimit) : factor);
    }

    /// Compares the complete style by value.
    @Override
    public boolean equals(@Nullable Object other) {
        return this == other || other instanceof Stroke s && width == s.width && cap == s.cap && join == s.join
                && miterLimit == s.miterLimit && Float.compare(dashOffset, s.dashOffset) == 0
                && Arrays.equals(pattern, s.pattern);
    }

    /// Hashes all style parameters.
    @Override
    public int hashCode() {
        return 31 * Objects.hash(width, cap, join, miterLimit, dashOffset) + Arrays.hashCode(pattern);
    }
}
