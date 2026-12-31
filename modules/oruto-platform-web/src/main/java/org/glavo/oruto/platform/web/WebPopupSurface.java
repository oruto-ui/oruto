package org.glavo.oruto.platform.web;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.platform.web.internal.WebPopupPositioner;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Child canvas using owner-relative logical placement.
@NotNullByDefault
final class WebPopupSurface extends WebSurface implements PopupSurface {
    /// Window supplying the viewport and pixel density.
    private final WebWindowSurface owner;
    /// Anchor in owner-relative logical coordinates.
    private PopupAnchor anchor;
    /// Preferred size before viewport clamping.
    private Size requested;

    /// Places the popup within its owner at the current scale.
    WebPopupSurface(WebWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host, size, owner.metrics().scaleFactor());
        this.owner = owner;
        this.anchor = anchor;
        requested = size;
        reflow();
    }

    /// Returns the current placement anchor.
    @Override public PopupAnchor anchor() { return anchor; }

    /// Updates placement and preferred size for every viewer.
    @Override public void reposition(PopupAnchor anchor, Size size) {
        this.anchor = anchor;
        requested = size;
        reflow();
    }

    /// Returns the flipped and clamped logical bounds.
    private Rect bounds() {
        return WebPopupPositioner.position(anchor, requested, owner.metrics().logicalSize());
    }

    /// Encodes the current child canvas geometry.
    private String placement(String type) {
        Rect r = bounds();
        return Wire.message(type, id, "x", r.x(), "y", r.y(), "width", r.width(), "height", r.height());
    }

    /// Recomputes placement and pixel dimensions after owner changes.
    void reflow() {
        Rect r = bounds();
        broadcast(placement("popup_reposition"));
        resize(new Size(r.width(), r.height()), owner.metrics().scaleFactor());
    }

    /// Creates the canvas before sending any retained pixels.
    @Override void join(Connection peer) {
        peer.text(placement("popup_open"));
        super.join(peer);
    }

    /// Removes the popup from its owner and all mirrored tabs.
    @Override public void close() {
        owner.popups.remove(id);
        broadcast(Wire.message("popup_close", id));
        super.close();
    }
}
