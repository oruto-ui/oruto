package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.*;

/// Compositor-positioned transient.
@NotNullByDefault
public final class WaylandPopupSurface extends WaylandSurface implements PopupSurface {
    /// Shell parent.
    final WaylandWindowSurface owner;
    /// Current placement request.
    private PopupAnchor anchor;
    /// Reposition request identity.
    private int token;

    /// Creates the anchored role and waits for its initial size.
    WaylandPopupSurface(WaylandWindowSurface owner, PopupAnchor anchor, Size size) {
        super(owner.host, size, owner.metrics().scaleFactor());
        this.owner = owner;
        this.anchor = anchor;
        reposition(anchor, size);
        visible(true);
    }

    /// Wayland `xdg_positioner.constraint_adjustment` bitmask allowing slide after requested flips.
    public static int constraints(PopupFlipRule rule) {
        return 3 | switch (rule) {
            case NONE -> 0;
            case FLIP_HORIZONTAL -> 4;
            case FLIP_VERTICAL -> 8;
            case FLIP_BOTH -> 12;
        };
    }

    /// Last requested placement.
    @Override public PopupAnchor anchor() { return anchor; }

    /// Uses bottom-left anchor and bottom-right gravity.
    @Override public void reposition(PopupAnchor next, Size size) {
        anchor = next;
        var p = host.create(host.global("xdg_wm_base"), 1, "xdg_positioner");
        var r = next.anchorRectLogical();
        host.request(p, 1, Math.max(1, Math.round(size.width())), Math.max(1, Math.round(size.height())));
        host.request(p, 2, Math.round(r.x()), Math.round(r.y()), Math.max(1, Math.round(r.width())), Math.max(1, Math.round(r.height())));
        host.request(p, 3, 6);
        host.request(p, 4, 8);
        host.request(p, 5, constraints(next.flipRule()));
        host.request(p, 6, Math.round(next.offsetLogical().x()), Math.round(next.offsetLogical().y()));
        if (role.address() == 0) {
            role = host.create(shell, 2, "xdg_popup", owner.shell, p);
            host.listen(role, (op, a) -> {
                if (op == 0) pending = new Size(WaylandHost.number(a, 2), WaylandHost.number(a, 3));
                if (op == 1) events().onCloseRequested();
            });
            configure();
        } else if (host.version(role) >= 3) host.request(role, 2, p, ++token);
        else apply(size, metrics().scaleFactor());
        host.destroy(p, 0);
    }
}
