package org.glavo.oruto.scene;

import java.util.Objects;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable 9-patch border-slice specification referencing a full image or atlas sub-rectangle.
@NotNullByDefault
public record NinePatch(
        ImageResourceId imageId,
        Rect sourceRect,
        float left,
        float top,
        float right,
        float bottom,
        float sliceScale,
        NinePatchRepeatMode edgeMode,
        NinePatchRepeatMode centerMode,
        boolean drawCenter
) {
    /// Validates non-empty source geometry, non-overlapping insets, and positive finite scale.
    public NinePatch {
        Objects.requireNonNull(imageId, "imageId");
        Objects.requireNonNull(sourceRect, "sourceRect");
        Objects.requireNonNull(edgeMode, "edgeMode");
        Objects.requireNonNull(centerMode, "centerMode");
        if (sourceRect.isEmpty()) {
            throw new IllegalArgumentException("sourceRect must not be empty");
        }
        validateInset(left, "left");
        validateInset(top, "top");
        validateInset(right, "right");
        validateInset(bottom, "bottom");
        if (left + right > sourceRect.width()) {
            throw new IllegalArgumentException("Horizontal insets exceed sourceRect width");
        }
        if (top + bottom > sourceRect.height()) {
            throw new IllegalArgumentException("Vertical insets exceed sourceRect height");
        }
        if (!Float.isFinite(sliceScale) || sliceScale <= 0f) {
            throw new IllegalArgumentException("sliceScale must be positive and finite");
        }
    }

    /// Creates a stretched 9-patch with uniform border insets over the full image.
    public static NinePatch of(ImageResourceId imageId, Size sourceSize, float inset) {
        return of(imageId, sourceSize, inset, inset, inset, inset);
    }

    /// Creates a stretched 9-patch with explicit border insets over the full image.
    public static NinePatch of(ImageResourceId imageId, Size sourceSize,
                               float left, float top, float right, float bottom) {
        Objects.requireNonNull(sourceSize, "sourceSize");
        return ofRegion(imageId, new Rect(0f, 0f, sourceSize.width(), sourceSize.height()),
                left, top, right, bottom);
    }

    /// Creates a stretched 9-patch over a sub-rectangle within a sprite atlas.
    public static NinePatch ofRegion(ImageResourceId imageId, Rect sourceRect,
                                     float left, float top, float right, float bottom) {
        return new NinePatch(imageId, sourceRect, left, top, right, bottom,
                1f, NinePatchRepeatMode.STRETCH, NinePatchRepeatMode.STRETCH, true);
    }

    /// Returns a copy with an adjusted logical scale factor (for example `0.5f` for `@2x` assets).
    public NinePatch withSliceScale(float sliceScale) {
        return new NinePatch(imageId, sourceRect, left, top, right, bottom,
                sliceScale, edgeMode, centerMode, drawCenter);
    }

    /// Returns a copy with updated repeat modes for edge bands and the center region.
    public NinePatch withRepeat(NinePatchRepeatMode edgeMode, NinePatchRepeatMode centerMode) {
        return new NinePatch(imageId, sourceRect, left, top, right, bottom,
                sliceScale, edgeMode, centerMode, drawCenter);
    }

    /// Returns a copy controlling whether the center slice is painted.
    public NinePatch withDrawCenter(boolean drawCenter) {
        return new NinePatch(imageId, sourceRect, left, top, right, bottom,
                sliceScale, edgeMode, centerMode, drawCenter);
    }

    /// Unstretched logical size corresponding to the scaled source region.
    public Size intrinsicLogicalSize() {
        return new Size(sourceRect.width() * sliceScale, sourceRect.height() * sliceScale);
    }

    /// Rejects negative or non-finite border insets.
    private static void validateInset(float value, String name) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException(name + " inset must be finite and non-negative");
        }
    }
}
