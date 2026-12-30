package org.glavo.oruto.text;

import org.jetbrains.annotations.NotNullByDefault;

/// Rectangular obstacle in paragraph-local coordinates excluded from soft-wrapped line bands.
///
/// @param inlineStart leading edge offset along the inline axis
/// @param blockStart  top/start edge offset along the block axis
/// @param inlineSize  non-negative width/extent along the inline axis
/// @param blockSize   non-negative height/extent along the block axis
@NotNullByDefault
public record LineExclusion(float inlineStart, float blockStart, float inlineSize, float blockSize) {
    /// Validates finite coordinates and non-negative dimensions.
    public LineExclusion {
        if (!Float.isFinite(inlineStart) || !Float.isFinite(blockStart)) {
            throw new IllegalArgumentException("Exclusion origin must be finite: (" + inlineStart + ", " + blockStart + ")");
        }
        if (!(inlineSize >= 0f && Float.isFinite(inlineSize)) || !(blockSize >= 0f && Float.isFinite(blockSize))) {
            throw new IllegalArgumentException("Exclusion size must be finite and non-negative: (" + inlineSize + ", " + blockSize + ")");
        }
    }

    /// Exclusive ending coordinate along the inline axis.
    public float inlineEnd() {
        return inlineStart + inlineSize;
    }

    /// Exclusive ending coordinate along the block axis.
    public float blockEnd() {
        return blockStart + blockSize;
    }

    /// Returns whether this exclusion overlaps the half-open block interval {@code [blockTop, blockBottom)}.
    public boolean intersectsBlockRange(float blockTop, float blockBottom) {
        return inlineSize > 0f && blockSize > 0f
                && blockStart < blockBottom
                && blockEnd() > blockTop;
    }
}
