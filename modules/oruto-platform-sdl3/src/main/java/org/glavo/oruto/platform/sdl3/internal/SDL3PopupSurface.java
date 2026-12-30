package org.glavo.oruto.platform.sdl3.internal;

import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.host.WindowInitialPlacement;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// A native popup or a screen-positioned utility window.
@NotNullByDefault
final class SDL3PopupSurface extends SDL3Surface implements PopupSurface {
    /// Parent whose origin defines the anchor.
    final SDL3WindowSurface parent;
    /// Whether SDL expects screen coordinates.
    private final boolean utility;
    /// Most recent placement request.
    private PopupAnchor anchor;

    /// Claims the selected popup implementation.
    private SDL3PopupSurface(SDL3WindowSurface parent, MemorySegment handle, PopupAnchor anchor, boolean utility) {
        super(parent.host, handle);
        this.parent = parent;
        this.anchor = anchor;
        this.utility = utility;
    }

    /// Tries native popup types before falling back to an undecorated window.
    static SDL3PopupSurface open(SDL3WindowSurface parent, PopupAnchor anchor, Size size) {
        var pos = position(parent, anchor, size, false);
        var handle = NULL;
        for (long type : new long[]{WINDOW_POPUP_MENU, WINDOW_TOOLTIP}) {
            handle = parent.sdl.createPopupWindow(parent.window, Math.round(pos.x()), Math.round(pos.y()),
                    Math.max(1, Math.round(size.width())), Math.max(1, Math.round(size.height())),
                    type | WINDOW_HIGH_PIXEL_DENSITY);
            if (handle.address() != 0) break;
        }
        boolean utility = handle.address() == 0;
        if (utility) {
            var placement = WindowInitialPlacement.at(position(parent, anchor, size, true));
            handle = SDL3WindowSurface.create(parent.sdl, new WindowDescriptor("", size, false, false, placement), true);
        }
        var result = new SDL3PopupSurface(parent, handle, anchor, utility);
        try {
            result.visible(true);
            return result;
        } catch (Throwable error) {
            result.close();
            throw error;
        }
    }

    /// Applies the requested flips at the usable display edges.
    private static Point position(SDL3WindowSurface parent, PopupAnchor anchor, Size size, boolean screen) {
        var box = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        float x = box.x() + offset.x(), y = box.y() + box.height() + offset.y();
        var rule = anchor.flipRule();
        if (!screen && rule == PopupFlipRule.NONE) return new Point(x, y);
        var origin = parent.screenBounds();
        try (var arena = Arena.ofConfined()) {
            var r = arena.allocate(SDL3Layouts.NATIVE.rect);
            if (parent.sdl.getDisplayUsableBounds(parent.sdl.getDisplayForWindow(parent.window), r)) {
                if ((rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_HORIZONTAL)
                        && origin.x() + x + size.width() > r.get(JAVA_INT, 0) + r.get(JAVA_INT, 8)) {
                    x = box.x() + box.width() - size.width() - offset.x();
                }
                if ((rule == PopupFlipRule.FLIP_BOTH || rule == PopupFlipRule.FLIP_VERTICAL)
                        && origin.y() + y + size.height() > r.get(JAVA_INT, 4) + r.get(JAVA_INT, 12)) {
                    y = box.y() - size.height() - offset.y();
                }
            }
        }
        return screen ? new Point(x + origin.x(), y + origin.y()) : new Point(x, y);
    }

    /// Returns the last anchor.
    @Override public PopupAnchor anchor() { return anchor; }

    /// Repositions in the coordinate system expected by the driver.
    @Override public void reposition(PopupAnchor anchor, Size size) {
        checkOpen();
        var point = position(parent, anchor, size, utility);
        sdl.check(sdl.setWindowSize(window, Math.max(1, Math.round(size.width())), Math.max(1, Math.round(size.height()))));
        sdl.check(sdl.setWindowPosition(window, Math.round(point.x()), Math.round(point.y())));
        this.anchor = anchor;
    }
}
