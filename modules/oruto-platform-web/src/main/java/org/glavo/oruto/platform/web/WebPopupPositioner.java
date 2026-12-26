package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;

/// Computes popup placement in owner-local logical units.
@NotNullByDefault
@SuppressWarnings("exports")
public final class WebPopupPositioner {
    /// Static geometry only.
    private WebPopupPositioner() {}

    /// Starts below the anchor and preserves the gap when flipping.
    public static Rect position(PopupAnchor anchor, Size size, Size owner) {
        var r = anchor.anchorRectLogical();
        var gap = anchor.offsetLogical();
        var flip = anchor.flipRule();
        float w = Math.min(size.width(), owner.width()), h = Math.min(size.height(), owner.height());
        float x = r.x() + gap.x(), y = r.maxY() + gap.y();
        if (x + w > owner.width() && (flip == PopupFlipRule.FLIP_BOTH || flip == PopupFlipRule.FLIP_HORIZONTAL)) {
            x = r.maxX() - gap.x() - w;
        }
        if (y + h > owner.height() && (flip == PopupFlipRule.FLIP_BOTH || flip == PopupFlipRule.FLIP_VERTICAL)) {
            y = r.y() - gap.y() - h;
        }
        return new Rect(Math.clamp(x, 0, owner.width() - w), Math.clamp(y, 0, owner.height() - h), w, h);
    }
}
