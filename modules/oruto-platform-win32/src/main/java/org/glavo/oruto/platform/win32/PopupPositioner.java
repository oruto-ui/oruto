package org.glavo.oruto.platform.win32;

import org.glavo.oruto.base.geometry.IntPoint;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;

/// Places an owned popup in the monitor's physical work area.
@SuppressWarnings("exports")
@NotNullByDefault
public final class PopupPositioner {
    /// No instances.
    private PopupPositioner() {}

    /// Starts below the anchor at its left edge. Flipping preserves the gap on the opposite side.
    public static IntRect position(PopupAnchor anchor, Size logicalSize, float scaleFactor,
                                   IntPoint clientOrigin, IntRect workArea) {
        if (!Float.isFinite(scaleFactor) || scaleFactor <= 0) {
            throw new IllegalArgumentException("Expected a finite positive scale");
        }
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        int width = Math.min(workArea.width(), Math.round(logicalSize.width() * scaleFactor));
        int height = Math.min(workArea.height(), Math.round(logicalSize.height() * scaleFactor));
        long x = (long) clientOrigin.x() + Math.round((box.x() + offset.x()) * scaleFactor);
        long y = (long) clientOrigin.y() + Math.round((box.maxY() + offset.y()) * scaleFactor);
        var flip = anchor.flipRule();
        if (x + width > workArea.right() && (flip == PopupFlipRule.FLIP_HORIZONTAL || flip == PopupFlipRule.FLIP_BOTH)) {
            x = (long) clientOrigin.x() + Math.round((box.maxX() - offset.x()) * scaleFactor) - width;
        }
        if (y + height > workArea.bottom() && (flip == PopupFlipRule.FLIP_VERTICAL || flip == PopupFlipRule.FLIP_BOTH)) {
            y = (long) clientOrigin.y() + Math.round((box.y() - offset.y()) * scaleFactor) - height;
        }
        return new IntRect(Math.clamp(x, workArea.x(), workArea.right() - width),
                Math.clamp(y, workArea.y(), workArea.bottom() - height), width, height);
    }
}
