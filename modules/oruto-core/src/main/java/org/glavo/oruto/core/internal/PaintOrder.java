package org.glavo.oruto.core.internal;

import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.Nullable;

/// Stable overlay ordering shared by visual and input projections.
@NotNullByDefault
@SuppressWarnings("exports")
public final class PaintOrder {
    /// Shared order for trees without elevated content.
    public static final PaintOrder EMPTY = new PaintOrder();

    /// Indexes only paths to mounted overlays and modal barriers.
    public static PaintOrder fromRanked(Widget root, Map<Widget, Integer> rankedNodes) {
        if (rankedNodes.isEmpty()) return EMPTY;
        var order = new PaintOrder();
        rankedNodes.forEach((widget, rank) -> {
            if (!widget.isMounted() || rank <= 0) return;
            for (@Nullable Widget w = widget; w != null; w = w.parent()) {
                order.ranks.merge(w, rank, Math::max);
            }
            if (rankedNodes.size() == 1 && widget.isOverlay()) order.overlays.add(widget);
        });
        if (rankedNodes.size() > 1) order.collectOverlays(root);
        return order;
    }

    /// Preserves document order across independently elevated branches.
    private void collectOverlays(Widget node) {
        if (node.isOverlay()) overlays.add(node);
        for (var child : node.children()) if (ranks.containsKey(child)) collectOverlays(child);
    }

    /// Branches with overlays, ranked above ordinary siblings and below modal barriers.
    private final Map<Widget, Integer> ranks = new IdentityHashMap<>();
    /// Active overlays only.
    private final List<Widget> overlays = new ArrayList<>();

    /// Indexes each branch once without changing document order.
    public int index(Widget widget) {
        if (this == EMPTY) throw new UnsupportedOperationException("Immutable order");
        int rank = widget.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER ? 2 : 0;
        if (widget.isOverlay()) {
            overlays.add(widget);
            rank = Math.max(rank, 1);
        }
        var children = widget.children();
        for (int i = 0; i < children.size(); i++) rank = Math.max(rank, index(children.get(i)));
        if (rank > 0) ranks.put(widget, rank);
        return rank;
    }

    /// Projects overlays and modal barriers last while retaining ancestor transforms.
    public @Unmodifiable List<Widget> children(Widget widget) {
        var children = widget.children();
        if (children.size() < 2 || !ranks.containsKey(widget)) return children;
        var result = new ArrayList<Widget>(children.size());
        for (int layer = 0; layer <= 2; layer++) {
            for (var child : children) if (ranks.getOrDefault(child, 0) == layer) result.add(child);
        }
        return List.copyOf(result);
    }

    /// Captures the open subtrees for outside-press routing.
    public @Unmodifiable List<Widget> overlays() {
        return List.copyOf(overlays);
    }
}
