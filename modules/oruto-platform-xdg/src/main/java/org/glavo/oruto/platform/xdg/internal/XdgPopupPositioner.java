package org.glavo.oruto.platform.xdg.internal;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.jetbrains.annotations.NotNullByDefault;

/// Popup placement relative to an owner or screen work area.
@NotNullByDefault
public final class XdgPopupPositioner {
    /// Static geometry only.
    private XdgPopupPositioner() {}

    /// Always permits sliding after any requested axis flips.
    public static int constraints(PopupFlipRule rule) {
        return 3 | switch (rule) {
            case NONE -> 0;
            case FLIP_HORIZONTAL -> 4;
            case FLIP_VERTICAL -> 8;
            case FLIP_BOTH -> 12;
        };
    }

    /// Anchors below the leading edge, preserving offsets on the opposite side.
    public static Rect position(PopupAnchor anchor, Size size, Size owner) {
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        int adjustments = constraints(anchor.flipRule());
        float w = Math.min(size.width(), owner.width());
        float h = Math.min(size.height(), owner.height());
        float maxX = owner.width() - w;
        float maxY = owner.height() - h;
        float x = box.x() + offset.x();
        float y = box.maxY() + offset.y();
        if (x > maxX && (adjustments & 4) != 0) x = box.maxX() - offset.x() - w;
        if (y > maxY && (adjustments & 8) != 0) y = box.y() - offset.y() - h;
        return new Rect(Math.clamp(x, 0, maxX), Math.clamp(y, 0, maxY), w, h);
    }
}
