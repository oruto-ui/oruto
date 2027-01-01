package org.glavo.oruto.widgets.collection;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.scroll.BringIntoViewEvent;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.BringIntoViewParticipant;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.scroll.ScrollBehavior;
import org.glavo.oruto.core.scroll.ScrollDriver;
import org.glavo.oruto.core.scroll.ScrollPhysics;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared motion policy for virtual lists, grids and tables.
@NotNullByDefault
abstract class VirtualViewport extends ContainerWidget implements ScrollableViewport, BringIntoViewParticipant {
    /// Whether to limit a gesture to one adjacent stop.
    private boolean scrollOne;

    /// Motion driver configured for the available axes.
    abstract ScrollDriver scrollDriver();

    /// Input, boundary and chaining policy for this viewport.
    public final ScrollBehavior behavior() { return scrollDriver().behavior(); }

    /// Current boundary and coasting response.
    public final ScrollPhysics physics() { return behavior().physics(); }

    /// A disabled viewport leaves all chained travel for its ancestors.
    @Override public final boolean canAcceptChainedScroll(ScrollAxis axis, double delta) {
        return behavior().userScrollEnabled() && ScrollableViewport.super.canAcceptChainedScroll(axis, delta);
    }

    /// Accepts only the bounded part of a descendant's remaining drag.
    @Override public final double consumeChainedScroll(ScrollAxis axis, double delta) {
        return behavior().userScrollEnabled() ? ScrollableViewport.super.consumeChainedScroll(axis, delta) : delta;
    }

    /// Whether gestures are limited to one stop.
    public final boolean scrollOne() { return scrollOne; }

    /// Whether unused travel may reach enclosing viewports.
    @Override public final boolean scrollChaining() { return behavior().scrollChaining(); }

    /// Whether touch drags may scroll.
    public final boolean touchDragEnabled() { return behavior().touchDragEnabled(); }

    /// Whether mouse and pen drags may scroll.
    public final boolean pointerDragEnabled() { return behavior().pointerDragEnabled(); }

    /// Signed vertical stretch beyond the logical boundary.
    public final double overscrollY() { return scrollDriver().overscrollY(); }

    /// Limits snapped gestures to the nearest neighboring stop.
    final void setScrollOne(boolean value) {
        checkMutation();
        scrollOne = value;
    }

    /// Virtualized content is clipped to the viewport.
    @Override public final boolean isViewportClipBoundary() { return true; }

    /// Reveals a descendant rect by scrolling this viewport along its active axes and forwarding remaining geometry.
    @Override public void handleBringIntoView(BringIntoViewEvent event) {
        @Nullable var geo = layoutGeometry();
        if (geo == null) return;
        Rect bounds = geo.logicalBounds();
        Rect rect = event.targetRect();
        BringIntoViewOptions options = event.options();
        double rawDx = BringIntoViewOptions.computeAxisDelta(rect.x(), rect.width(), bounds.width(),
                options.horizontalAlignmentRatio());
        double rawDy = BringIntoViewOptions.computeAxisDelta(rect.y(), rect.height(), bounds.height(),
                options.verticalAlignmentRatio());
        if (rawDx == 0d && rawDy == 0d) return;
        @Nullable var hx = horizontalScrollPosition();
        @Nullable var vy = verticalScrollPosition();
        double beforeX = hx == null ? 0d : hx.offset();
        double beforeY = vy == null ? 0d : vy.offset();
        scrollByClamped(rawDx, rawDy);
        double appliedDx = hx == null ? 0d : hx.offset() - beforeX;
        double appliedDy = vy == null ? 0d : vy.offset() - beforeY;
        if (appliedDx != 0d || appliedDy != 0d) {
            event.setTargetRect(new Rect(rect.x() - (float) appliedDx, rect.y() - (float) appliedDy,
                    rect.width(), rect.height()));
            event.markRevealed();
        }
    }
}
