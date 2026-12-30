package org.glavo.oruto.core.internal;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.scene.ClipShape;
import org.glavo.oruto.scene.RectClip;
import org.glavo.oruto.scene.RoundedRectClip;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestPolicy;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.Nullable;

/// Stable overlay ordering shared by visual and input projections.
@NotNullByDefault
public final class PaintOrder {
    /// Shared order for trees without elevated content.
    public static final PaintOrder EMPTY = new PaintOrder();

    /// Reports whether {@code widget} is reachable from {@code root} via {@link Widget#activeChildren()}.
    private static boolean isActiveFromRoot(Widget widget, Widget root) {
        Widget cur = widget;
        while (cur != root) {
            @Nullable Widget p = cur.parent();
            if (p == null || !p.activeChildren().contains(cur)) return false;
            cur = p;
        }
        return true;
    }

    /// Indexes only paths to mounted overlays and modal barriers.
    public static PaintOrder fromRanked(Widget root, Map<Widget, Integer> rankedNodes) {
        if (rankedNodes.isEmpty()) return EMPTY;
        var order = new PaintOrder();
        rankedNodes.forEach((widget, rank) -> {
            if (!widget.isMounted() || rank <= 0 || !isActiveFromRoot(widget, root)) return;
            order.ownRanks.put(widget, rank);
            for (@Nullable Widget w = widget; w != null; w = w.parent()) {
                order.ranks.merge(w, rank, Math::max);
            }
            if (rankedNodes.size() == 1 && widget.isOverlay()) order.overlays.add(widget);
        });
        if (order.ownRanks.isEmpty()) return EMPTY;
        if (rankedNodes.size() > 1) order.collectOverlays(root);
        return order;
    }

    /// Preserves document order across independently elevated branches.
    private void collectOverlays(Widget node) {
        if (node.isOverlay()) overlays.add(node);
        for (var child : node.activeChildren()) if (ranks.containsKey(child)) collectOverlays(child);
    }

    /// Direct stacking rank (`1` overlay, `2` high-priority overlay, `3` modal barrier) of elevated nodes.
    private final Map<Widget, Integer> ownRanks = new IdentityHashMap<>();
    /// Subtree maximum rank propagated to ancestors so projection skips empty overlay buckets.
    private final Map<Widget, Integer> ranks = new IdentityHashMap<>();
    /// Active overlays only.
    private final List<Widget> overlays = new ArrayList<>();

    /// Indexes each branch once without changing document order.
    public int index(Widget widget) {
        if (this == EMPTY) throw new UnsupportedOperationException("Immutable order");
        int own = widget.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER ? 3
                : widget.isOverlay() ? (widget.overlayPriority() > 0 ? 2 : 1) : 0;
        if (widget.isOverlay()) overlays.add(widget);
        if (own > 0) ownRanks.put(widget, own);
        int rank = own;
        var children = widget.activeChildren();
        for (int i = 0; i < children.size(); i++) rank = Math.max(rank, index(children.get(i)));
        if (rank > 0) ranks.put(widget, rank);
        return rank;
    }

    /// Direct overlay rank of `widget`, or `0` for ordinary content.
    public int ownRank(Widget widget) {
        return ownRanks.getOrDefault(widget, 0);
    }

    /// Whether `widget` or any descendant is an overlay or modal barrier.
    public boolean hasElevated(Widget widget) {
        return ranks.containsKey(widget);
    }

    /// Whether `widget` introduces a group opacity stacking context at `nowNanos`.
    public static boolean hasOpacityLayer(Widget widget, long nowNanos) {
        boolean reduced = widget.environment().get(Environment.REDUCED_MOTION);
        @Nullable var opacity = widget.offloadedMotion(StyleKey.OPACITY);
        if (!reduced && opacity != null && opacity.isActiveAt(nowNanos)) return true;
        float alpha = opacity == null ? widget.presented(StyleKey.OPACITY) : opacity.endpointValue();
        return alpha != 1f;
    }

    /// Preserve fractional origin compensation for locally elevated, independently clipped slots.
    /// Snapping their origin before the parent scroll translation would make pinned content jitter.
    public static Rect bounds(Widget widget) {
        var geometry = Objects.requireNonNull(widget.layoutGeometry(), "Missing layout");
        if (widget.isViewportClipBoundary()) {
            @Nullable Widget parent = widget.parent();
            if (parent != null && parent.hasLocalPaintPriority() && parent.localPaintPriority(widget) > 0) {
                return geometry.logicalBounds();
            }
        }
        return geometry.snappedLogicalBounds();
    }

    /// The child clip lies inside the box border and respects its rounded corners.
    public static ClipShape contentClip(BoxWidget box, Rect bounds, float scale) {
        float bw = box.borderWidth().toLogical(scale);
        var inner = bw > 0 ? bounds.inset(bw, bw) : bounds;
        var r = RoundedRect.of(bounds, box.resolvedCornerRadii(scale)).normalizedRadii();
        var radii = bw > 0 ? new CornerRadii(Math.max(0, r.topLeft() - bw), Math.max(0, r.topRight() - bw),
                Math.max(0, r.bottomRight() - bw), Math.max(0, r.bottomLeft() - bw)) : r;
        return radii.isZero() ? new RectClip(inner) : new RoundedRectClip(RoundedRect.of(inner, radii));
    }

    /// Returns children in local paint order without leaking overlay elevation onto unrelated siblings.
    public @Unmodifiable List<Widget> children(Widget widget) {
        var children = widget.activeChildren();
        if (children.size() < 2 || !widget.hasLocalPaintPriority()) return children;
        var ordered = new ArrayList<>(children);
        ordered.sort(Comparator.comparingInt(widget::localPaintPriority));
        return List.copyOf(ordered);
    }

    /// Captures the open subtrees for outside-press routing.
    public @Unmodifiable List<Widget> overlays() {
        return List.copyOf(overlays);
    }
}
