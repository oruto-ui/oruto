package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntPoint;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.jetbrains.annotations.NotNullByDefault;

/// Pure geometry helper placing anchored popups with axis-independent flip and work-area clamping.
@NotNullByDefault
public final class PopupPositioner {
    /// Static geometry only.
    private PopupPositioner() {}

    /// Places an anchored popup inside a physical monitor work area using top-down coordinates.
    public static IntRect position(
            PopupAnchor anchor,
            Size logicalSize,
            float scaleFactor,
            IntPoint clientOrigin,
            IntRect workArea
    ) {
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0f) {
            throw new IllegalArgumentException("Expected a finite positive scale");
        }
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        int width = Math.min(workArea.width(), Math.round(logicalSize.width() * scaleFactor));
        int height = Math.min(workArea.height(), Math.round(logicalSize.height() * scaleFactor));
        long x = (long) clientOrigin.x() + Math.round((box.x() + offset.x()) * scaleFactor);
        long y = (long) clientOrigin.y() + Math.round((box.maxY() + offset.y()) * scaleFactor);
        var flip = anchor.flipRule();
        if (x + width > workArea.right()
                && (flip == PopupFlipRule.FLIP_HORIZONTAL || flip == PopupFlipRule.FLIP_BOTH)) {
            x = (long) clientOrigin.x() + Math.round((box.maxX() - offset.x()) * scaleFactor) - width;
        }
        if (y + height > workArea.bottom()
                && (flip == PopupFlipRule.FLIP_VERTICAL || flip == PopupFlipRule.FLIP_BOTH)) {
            y = (long) clientOrigin.y() + Math.round((box.y() - offset.y()) * scaleFactor) - height;
        }
        return new IntRect(
                Math.clamp(x, workArea.x(), workArea.right() - width),
                Math.clamp(y, workArea.y(), workArea.bottom() - height),
                width,
                height);
    }

    /// Places an anchored popup inside logical bounds relative to {@code (0, 0)}.
    public static Rect position(PopupAnchor anchor, Size logicalSize, Size bounds) {
        return position(anchor, logicalSize, new Rect(0f, 0f, bounds.width(), bounds.height()),
                new Rect(0f, 0f, bounds.width(), bounds.height()), false);
    }

    /// Places an anchored popup inside a logical work area relative to {@code ownerBounds}.
    /// Set {@code bottomUpOrigin} to {@code true} for bottom-left coordinate systems such as AppKit.
    public static Rect position(
            PopupAnchor anchor,
            Size logicalSize,
            Rect ownerBounds,
            Rect workArea,
            boolean bottomUpOrigin
    ) {
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        var flip = anchor.flipRule();
        float w = Math.min(logicalSize.width(), workArea.width());
        float h = Math.min(logicalSize.height(), workArea.height());
        float x = ownerBounds.x() + box.x() + offset.x();
        if (x + w > workArea.maxX()
                && (flip == PopupFlipRule.FLIP_HORIZONTAL || flip == PopupFlipRule.FLIP_BOTH)) {
            x = ownerBounds.x() + box.maxX() - offset.x() - w;
        }
        float y;
        if (bottomUpOrigin) {
            y = ownerBounds.maxY() - box.maxY() - offset.y() - h;
            if (y < workArea.y()
                    && (flip == PopupFlipRule.FLIP_VERTICAL || flip == PopupFlipRule.FLIP_BOTH)) {
                y = ownerBounds.maxY() - box.y() + offset.y();
            }
        } else {
            y = ownerBounds.y() + box.maxY() + offset.y();
            if (y + h > workArea.maxY()
                    && (flip == PopupFlipRule.FLIP_VERTICAL || flip == PopupFlipRule.FLIP_BOTH)) {
                y = ownerBounds.y() + box.y() - offset.y() - h;
            }
        }
        return new Rect(
                Math.clamp(x, workArea.x(), workArea.maxX() - w),
                Math.clamp(y, workArea.y(), workArea.maxY() - h),
                w,
                h);
    }
}
