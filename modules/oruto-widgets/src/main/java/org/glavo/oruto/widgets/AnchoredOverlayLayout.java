package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared anchor resolution, viewport edge-flipping, and clamping math for anchored overlays.
@NotNullByDefault
final class AnchoredOverlayLayout {
    /// Resolved world anchor rectangle and effective enclosing clip bounds.
    @NotNullByDefault
    record AnchorAndClip(Rect anchor, Rect clip) {}

    /// Resolved placement outcome containing relative or absolute origin and effective placement.
    @NotNullByDefault
    record PlacementResult(float x, float y, PopoverPlacement resolvedPlacement, boolean flippedAbove) {}

    /// Static helpers only.
    private AnchoredOverlayLayout() {}

    /// Resolves {@code owner}'s live world anchor rectangle and effective clip across scroll boundaries.
    static AnchorAndClip resolveAnchorAndClip(Widget owner, @Nullable HitTestSnapshot snapshot,
                                              float anchorWidth, float anchorHeight) {
        var viewport = snapshot == null ? new Size(anchorWidth, anchorHeight) : snapshot.viewportSize();
        var clip = new Rect(0f, 0f, viewport.width(), viewport.height());
        @Nullable var geometry = owner.layoutGeometry();
        if (geometry == null) {
            @Nullable var hit = snapshot == null ? null : snapshot.entry(owner, null);
            var anchor = hit == null
                    ? new Rect(0f, 0f, anchorWidth, anchorHeight)
                    : new Rect(hit.worldBounds().x(), hit.worldBounds().y(), anchorWidth, anchorHeight);
            return new AnchorAndClip(anchor, hit == null ? clip : hit.clipBounds());
        }
        var own = geometry.snappedLogicalBounds();
        double x = own.x();
        double y = own.y();
        for (@Nullable Widget node = owner.parent(); node != null; node = node.parent()) {
            boolean isBoundary = node.isViewportClipBoundary();
            boolean isClipBox = node instanceof BoxWidget box && box.clipContent();
            if (!isBoundary && !isClipBox) continue;
            @Nullable var pg = node.layoutGeometry();
            if (pg == null) continue;
            var pb = pg.snappedLogicalBounds();
            if (isBoundary) {
                x += pb.x();
                y += pb.y();
                if (node instanceof ScrollViewWidget sv) {
                    x -= sv.scrollX();
                    y -= sv.scrollY();
                } else if (node instanceof VirtualListWidget<?> vl) {
                    y -= vl.localScrollOffset();
                }
            }
            double cx = pb.x();
            double cy = pb.y();
            for (@Nullable Widget ancestor = node.parent(); ancestor != null; ancestor = ancestor.parent()) {
                if (!ancestor.isViewportClipBoundary()) continue;
                @Nullable var ag = ancestor.layoutGeometry();
                if (ag == null) break;
                var ab = ag.snappedLogicalBounds();
                cx += ab.x();
                cy += ab.y();
                if (ancestor instanceof ScrollViewWidget sv) {
                    cx -= sv.scrollX();
                    cy -= sv.scrollY();
                } else if (ancestor instanceof VirtualListWidget<?> vl) {
                    cy -= vl.localScrollOffset();
                }
            }
            clip = clip.intersect(new Rect((float) cx, (float) cy, pb.width(), pb.height()));
        }
        return new AnchorAndClip(new Rect((float) x, (float) y, anchorWidth, anchorHeight), clip);
    }

    /// Computes relative offset for an overlay anchored to {@code anchor} inside {@code clip}.
    static float adjacentOffset(float start, float extent, float span, float min, float max,
                                float gap, float edgePad, boolean before) {
        float near = start - min - edgePad - gap;
        float far = max - start - extent - gap - edgePad;
        if (before ? near < span && far > near : far < span && near > far) before = !before;
        return before ? -span - gap : extent + gap;
    }

    /// Clamps a world-space overlay coordinate inside {@code [min + pad, max - span - pad]} and converts back to local offset.
    static float clampRelative(float world, float offset, float span, float min, float max, float edgePad) {
        float pad = Math.min(edgePad, Math.max(0f, (max - min) * 0.5f));
        return Math.clamp(world + offset, min + pad, Math.max(min + pad, max - span - pad)) - world;
    }

    /// Places a popover/tip relative to an anchor widget in the active writing mode and direction.
    static PlacementResult placeRelative(Rect anchor, Rect clip, float panelW, float panelH,
                                         PopoverPlacement preferred, WritingMode mode, boolean rtl,
                                         float gap, float edgePad) {
        boolean vertical = mode.isVertical();
        boolean reverse = mode == WritingMode.VERTICAL_RL;
        float ai = vertical ? anchor.height() : anchor.width();
        float ab = vertical ? anchor.width() : anchor.height();
        float pi = vertical ? panelH : panelW;
        float pb = vertical ? panelW : panelH;
        float i = vertical ? anchor.y() : anchor.x();
        float b = vertical ? anchor.x() : anchor.y();
        float x;
        float y;
        boolean flippedAbove = false;
        PopoverPlacement resolved = preferred;
        if (preferred == PopoverPlacement.START || preferred == PopoverPlacement.END) {
            boolean before = (preferred == PopoverPlacement.START) != rtl;
            float min = vertical ? clip.y() : clip.x();
            float max = vertical ? clip.maxY() : clip.maxX();
            float raw = adjacentOffset(i, ai, pi, min, max, gap, edgePad, before);
            if (raw < 0f != before) {
                resolved = preferred == PopoverPlacement.START ? PopoverPlacement.END : PopoverPlacement.START;
            }
            x = raw;
            y = (ab - pb) * 0.5f;
        } else {
            boolean above = preferred == PopoverPlacement.TOP_START
                    || preferred == PopoverPlacement.TOP
                    || preferred == PopoverPlacement.TOP_END;
            x = switch (preferred) {
                case TOP, BOTTOM -> (ai - pi) * 0.5f;
                case TOP_START, BOTTOM_START -> rtl ? ai - pi : 0f;
                default -> rtl ? 0f : ai - pi;
            };
            float min = vertical ? clip.x() : clip.y();
            float max = vertical ? clip.maxX() : clip.maxY();
            boolean before = above != reverse;
            y = adjacentOffset(b, ab, pb, min, max, gap, edgePad, before);
            flippedAbove = y < 0f;
            if (y < 0f != before) {
                resolved = flipVertical(preferred);
            }
        }
        float relX = clampRelative(anchor.x(), vertical ? y : x, panelW, clip.x(), clip.maxX(), edgePad);
        float relY = clampRelative(anchor.y(), vertical ? x : y, panelH, clip.y(), clip.maxY(), edgePad);
        return new PlacementResult(relX, relY, resolved, flippedAbove);
    }

    /// Places a viewport-coordinate overlay (such as {@link TeachingTipWidget} or {@link CommandBarFlyoutWidget})
    /// anchored to {@code anchor}, flipping across edges when needed and clamping within {@code viewport}.
    static PlacementResult placeAbsolute(Rect anchor, Size viewport, float panelW, float panelH,
                                         PopoverPlacement preferred, float gap) {
        var clip = new Rect(0f, 0f, viewport.width(), viewport.height());
        var rel = placeRelative(anchor, clip, panelW, panelH, preferred, WritingMode.HORIZONTAL_TB, false, gap, 0f);
        return new PlacementResult(anchor.x() + rel.x(), anchor.y() + rel.y(), rel.resolvedPlacement(), rel.flippedAbove());
    }

    /// Maps a {@link TooltipPlacement} to the unified {@link PopoverPlacement}.
    static PopoverPlacement fromTooltip(TooltipPlacement placement) {
        return switch (placement) {
            case AUTO, TOP -> PopoverPlacement.TOP;
            case BOTTOM -> PopoverPlacement.BOTTOM;
            case LEFT -> PopoverPlacement.START;
            case RIGHT -> PopoverPlacement.END;
        };
    }

    /// Flips a vertical placement to the opposite side of the anchor.
    static PopoverPlacement flipVertical(PopoverPlacement p) {
        return switch (p) {
            case BOTTOM -> PopoverPlacement.TOP;
            case BOTTOM_START -> PopoverPlacement.TOP_START;
            case BOTTOM_END -> PopoverPlacement.TOP_END;
            case TOP -> PopoverPlacement.BOTTOM;
            case TOP_START -> PopoverPlacement.BOTTOM_START;
            case TOP_END -> PopoverPlacement.BOTTOM_END;
            default -> p;
        };
    }
}
