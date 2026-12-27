package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.*;
import java.awt.GraphicsEnvironment;
import java.awt.event.HierarchyBoundsAdapter;
import java.awt.event.HierarchyEvent;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Non-activating child window anchored in the panel's logical coordinate space.
@NotNullByDefault
final class SwingPopupSurface extends SwingSurface implements PopupSurface {
    /// Logical coordinate origin.
    private final SwingWindowSurface owner;
    /// Native shell, absent for offscreen panels.
    private final @Nullable JWindow shell;
    /// Placement requested by the owner.
    private PopupAnchor anchor;
    /// Follows movement of the containing Swing frame.
    private final HierarchyBoundsAdapter movement = new HierarchyBoundsAdapter() {
        /// Keeps the anchor stable during a frame drag.
        @Override public void ancestorMoved(HierarchyEvent event) { place(); }
    };

    /// Creates a shell only for a showing owner.
    SwingPopupSurface(SwingWindowSurface owner, long id, PopupAnchor anchor, Size size) {
        super(owner.loop, id, size, owner.panels, false);
        this.owner = owner;
        this.anchor = anchor;
        if (!GraphicsEnvironment.isHeadless() && owner.panel().isShowing()) {
            shell = new JWindow(SwingUtilities.getWindowAncestor(owner.panel()));
            shell.setFocusableWindowState(false);
            shell.setAutoRequestFocus(false);
            shell.setContentPane(panel());
            owner.panel().addHierarchyBoundsListener(movement);
        } else shell = null;
        reposition(anchor, size);
        if (shell != null) shell.setVisible(true);
    }

    /// Current owner-relative anchor.
    @Override public PopupAnchor anchor() { return anchor; }

    /// Updates the popup extent and immediately re-evaluates edge constraints.
    @Override public void reposition(PopupAnchor anchor, Size size) {
        SwingEventLoop.check();
        this.anchor = anchor;
        panel().setSize(Math.max(1, Math.round(size.width())), Math.max(1, Math.round(size.height())));
        place();
        resize();
    }

    /// Flips when requested and clips placement to the owner's monitor.
    private void place() {
        if (shell == null || !owner.panel().isShowing()) return;
        var screen = owner.panel().getGraphicsConfiguration().getBounds();
        var origin = owner.panel().getLocationOnScreen();
        var rect = anchor.anchorRectLogical();
        var offset = anchor.offsetLogical();
        int w = Math.min(panel().getWidth(), screen.width);
        int h = Math.min(panel().getHeight(), screen.height);
        int x = origin.x + Math.round(rect.x() + offset.x());
        int y = origin.y + Math.round(rect.maxY() + offset.y());
        var flip = anchor.flipRule();
        if (x + w > screen.x + screen.width && (flip == PopupFlipRule.FLIP_HORIZONTAL || flip == PopupFlipRule.FLIP_BOTH)) {
            x = origin.x + Math.round(rect.maxX() - offset.x()) - w;
        }
        if (y + h > screen.y + screen.height && (flip == PopupFlipRule.FLIP_VERTICAL || flip == PopupFlipRule.FLIP_BOTH)) {
            y = origin.y + Math.round(rect.y() - offset.y()) - h;
        }
        shell.setBounds(Math.clamp(x, screen.x, screen.x + screen.width - w),
                Math.clamp(y, screen.y, screen.y + screen.height - h), w, h);
    }

    /// Releases the native shell and its owner listener.
    @Override public void close() {
        SwingEventLoop.check();
        if (lifecycleState() == SurfaceLifecycleState.CLOSED) return;
        owner.children.remove(this);
        owner.panel().removeHierarchyBoundsListener(movement);
        try {
            super.close();
        } finally {
            if (shell != null) shell.dispose();
        }
    }
}
