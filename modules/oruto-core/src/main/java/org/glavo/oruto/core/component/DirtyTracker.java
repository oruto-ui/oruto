package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.layout.LayoutEngine;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Tracks dirty widget queues, subtree paint flags, overlay stacking ranks, and hit-geometry invalidation.
@NotNullByDefault
final class DirtyTracker {
    /// Mounts with pending domain bits.
    private final ArrayList<Widget> dirtyNodes = new ArrayList<>();
    /// Paths requiring projection.
    private final ArrayList<Widget> paintDirtyNodes = new ArrayList<>();
    /// Elevated branches, excluding ordinary content.
    private final Map<Widget, Integer> rankedOverlayNodes = new IdentityHashMap<>();
    /// Paint invalidations that also affect input geometry.
    boolean hitGeometryDirty = true;

    /// Records pending domain bits and queues affected layout, style, paint, and overlay tracking.
    void mark(Widget node, int mask, StyleResolutionPass styles, LayoutEngine engine) {
        if (node.isViewportClipBoundary()
                || node instanceof Control<?, ?> control && control.hasDynamicHitGeometry()) {
            hitGeometryDirty = true;
        }
        if (!node.queuedDirty) {
            node.queuedDirty = true;
            dirtyNodes.add(node);
        }
        if ((mask & DirtyDomain.STYLE.mask()) != 0) {
            styles.enqueue(node);
        }
        if ((mask & (DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask())) != 0) {
            engine.markNeedsLayout(node);
        }
        if ((mask & (DirtyDomain.PAINT.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask())) != 0) {
            markSubtreePaintDirty(node);
        }
        syncOverlayRank(node);
        node.dirtyMask |= mask;
    }

    /// Marks each affected ancestor once for scene projection.
    void markSubtreePaintDirty(Widget node) {
        for (@Nullable Widget w = node; w != null && !w.subtreePaintDirty; w = w.parent) {
            w.subtreePaintDirty = true;
            paintDirtyNodes.add(w);
        }
    }

    /// Computes the direct overlay stacking rank (`0` normal, `1` overlay, `2` high overlay, `3` modal).
    private static int ownOverlayRank(Widget node) {
        if (node.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER) return 3;
        if (!node.isOverlay()) return 0;
        return node.overlayPriority() > 0 ? 2 : 1;
    }

    /// Keeps visual and input elevation synchronized for one widget.
    void syncOverlayRank(Widget node) {
        if (!node.isMounted()) {
            if (rankedOverlayNodes.remove(node) != null) hitGeometryDirty = true;
            return;
        }
        boolean overlay = node.isOverlay();
        int rank = ownOverlayRank(node);
        if (rank == rankedOverlayNodes.getOrDefault(node, 0) && node.overlay == overlay) return;
        node.overlay = overlay;
        if (rank == 0) rankedOverlayNodes.remove(node);
        else rankedOverlayNodes.put(node, rank);
        hitGeometryDirty = true;
        markSubtreePaintDirty(node);
    }

    /// Removes a disposed widget from the overlay ranking map.
    void removeOverlay(Widget node) {
        if (rankedOverlayNodes.remove(node) != null) hitGeometryDirty = true;
    }

    /// Captures elevation once per projection attempt after refreshing dirty ancestor chains.
    PaintOrder buildPaintOrder(@Nullable Widget root) {
        for (int i = 0; i < paintDirtyNodes.size(); i++) {
            syncOverlayRank(paintDirtyNodes.get(i));
        }
        return root == null ? PaintOrder.EMPTY : PaintOrder.fromRanked(root, rankedOverlayNodes);
    }

    /// Clears dirty flags and queues upon atomic publication.
    void publish() {
        for (var node : dirtyNodes) {
            node.dirtyMask = 0;
            node.queuedDirty = node.queuedStyle = false;
        }
        dirtyNodes.clear();
        for (var node : paintDirtyNodes) {
            if (node.isMounted()) node.subtreePaintDirty = false;
        }
        paintDirtyNodes.clear();
    }

    /// Drops queues belonging to a discarded tree or failed attempt.
    void reset() {
        dirtyNodes.clear();
        paintDirtyNodes.clear();
        rankedOverlayNodes.clear();
        hitGeometryDirty = true;
    }

    /// Reconstructs tracking queues during the exceptional rollback path.
    void restore(Widget node, StyleResolutionPass styles) {
        if (node instanceof ScrollableViewport viewport) {
            if (viewport.horizontalScrollPosition() instanceof AxisScrollPosition axis) axis.resetPendingPublication();
            if (viewport.verticalScrollPosition() instanceof AxisScrollPosition axis) axis.resetPendingPublication();
        }
        node.queuedDirty = node.queuedStyle = true;
        dirtyNodes.add(node);
        styles.restore(node);
        node.subtreePaintDirty = true;
        paintDirtyNodes.add(node);
        syncOverlayRank(node);
        for (var child : node.children) restore(child, styles);
    }

    /// Aggregates pending dirty bits across the restored tree.
    static int outstanding(Widget node) {
        int mask = node.dirtyMask;
        for (int ci = 0, count = node.children.size(); ci < count; ci++) {
            mask |= outstanding(node.children.get(ci));
        }
        return mask;
    }
}
