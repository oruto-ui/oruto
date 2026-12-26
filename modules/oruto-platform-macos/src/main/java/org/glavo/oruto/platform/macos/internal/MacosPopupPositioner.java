package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;

/// Converts flipped owner coordinates into AppKit screen points.
@NotNullByDefault
public final class MacosPopupPositioner {
    /// Static geometry only.
    private MacosPopupPositioner() {}
    /// Flips around the anchor before clamping to the screen work area.
    public static Rect position(PopupAnchor anchor, Size size, Rect owner, Rect screen) {
        var a = anchor.anchorRectLogical();
        var d = anchor.offsetLogical();
        var rule = anchor.flipRule();
        float w = Math.min(size.width(), screen.width()), h = Math.min(size.height(), screen.height());
        float x = owner.x() + a.x() + d.x(), y = owner.maxY() - a.maxY() - d.y() - h;
        if (x + w > screen.maxX() && (rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_HORIZONTAL))
            x = owner.x() + a.maxX() - d.x() - w;
        if (y < screen.y() && (rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_VERTICAL))
            y = owner.maxY() - a.y() + d.y();
        return new Rect(Math.clamp(x, screen.x(), screen.maxX() - w),
                Math.clamp(y, screen.y(), screen.maxY() - h), w, h);
    }
}
