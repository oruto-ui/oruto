package org.glavo.oruto.core.layout;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Independent inclusive physical limits. Only maxima can be infinite.
@SuppressWarnings("exports")
@NotNullByDefault
public record BoxConstraints(float minWidth, float maxWidth, float minHeight, float maxHeight) {
    /// Rejects negative, inverted or indeterminate intervals.
    public BoxConstraints {
        if (!(minWidth >= 0 && minHeight >= 0 && maxWidth >= minWidth && maxHeight >= minHeight)
                || !Float.isFinite(minWidth) || !Float.isFinite(minHeight)) {
            throw new IllegalArgumentException("Invalid box constraints");
        }
    }

    /// Fixes both dimensions.
    public static BoxConstraints tight(Size size) {
        return tightFor(size.width(), size.height());
    }

    /// Fixes both dimensions in logical units.
    public static BoxConstraints tightFor(float width, float height) {
        return new BoxConstraints(width, width, height, height);
    }

    /// Allows any size up to the supplied extent.
    public static BoxConstraints loose(Size size) {
        return new BoxConstraints(0, size.width(), 0, size.height());
    }

    /// Allows all finite sizes.
    public static BoxConstraints unbounded() {
        return new BoxConstraints(0, Float.POSITIVE_INFINITY, 0, Float.POSITIVE_INFINITY);
    }

    /// Whether width is fixed.
    public boolean isTightWidth() {
        return minWidth == maxWidth;
    }

    /// Whether height is fixed.
    public boolean isTightHeight() {
        return minHeight == maxHeight;
    }

    /// Whether both dimensions are fixed.
    public boolean isTight() {
        return isTightWidth() && isTightHeight();
    }

    /// Clamps each dimension independently.
    public Size constrain(Size size) {
        return new Size(Math.clamp(size.width(), minWidth, maxWidth), Math.clamp(size.height(), minHeight, maxHeight));
    }

    /// Subtracts the total horizontal and vertical insets without inverting either interval.
    public BoxConstraints deflate(float horizontal, float vertical) {
        if (!(horizontal >= 0 && vertical >= 0) || !Float.isFinite(horizontal) || !Float.isFinite(vertical)) {
            throw new IllegalArgumentException("Invalid insets");
        }
        return new BoxConstraints(Math.max(0, minWidth - horizontal), Math.max(0, maxWidth - horizontal),
                Math.max(0, minHeight - vertical), Math.max(0, maxHeight - vertical));
    }

    /// Drops the lower limits.
    public BoxConstraints loosen() {
        return new BoxConstraints(0, maxWidth, 0, maxHeight);
    }

    /// Lower limit along the text flow.
    public float minInline(WritingMode mode) {
        return mode.isVertical() ? minHeight : minWidth;
    }

    /// Upper limit along the text flow.
    public float maxInline(WritingMode mode) {
        return mode.isVertical() ? maxHeight : maxWidth;
    }

    /// Lower limit along the line stacking axis.
    public float minBlock(WritingMode mode) {
        return mode.isVertical() ? minWidth : minHeight;
    }

    /// Upper limit along the line stacking axis.
    public float maxBlock(WritingMode mode) {
        return mode.isVertical() ? maxWidth : maxHeight;
    }

    /// Returns physical limits corresponding to the local writing axes.
    public static BoxConstraints fromLogical(WritingMode mode, float minInline, float maxInline,
                                             float minBlock, float maxBlock) {
        return mode.isVertical() ? new BoxConstraints(minBlock, maxBlock, minInline, maxInline)
                : new BoxConstraints(minInline, maxInline, minBlock, maxBlock);
    }
}
