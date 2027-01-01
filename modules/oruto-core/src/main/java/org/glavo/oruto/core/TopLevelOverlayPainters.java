package org.glavo.oruto.core;

import java.util.function.Consumer;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.input.AccessKeyManager;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.KeyTipEntry;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Paints non-hit-testable top-level focus rings (primary + device navigation groups) and KeyTip badges.
@NotNullByDefault
final class TopLevelOverlayPainters {
    /// Utility class only.
    private TopLevelOverlayPainters() {}

    /// Builds a top-level dual-ring focus overlay painter covering primary focus and device groups.
    static @Nullable Consumer<Canvas> focusOverlay(FocusManager focus, @Nullable HitTestSnapshot hits,
                                                   @Nullable EvaluatedPose pose, Size viewport) {
        @Nullable FocusTarget primaryTarget = focus.isFocusVisible() ? focus.currentFocus() : null;
        var groupRings = focus.activeGroupOverlays();
        boolean hasPrimary = primaryTarget != null
                && primaryTarget.widget().isMounted()
                && primaryTarget.widget().usesOverlayFocusRing();
        if (!hasPrimary && groupRings.isEmpty()) return null;
        @Nullable FocusVisualStyle primaryStyle = hasPrimary
                ? primaryTarget.widget().environment().get(Environment.FOCUS_VISUAL_STYLE)
                : null;
        boolean drawPrimary = hasPrimary && primaryStyle != null
                && (primaryStyle.primaryWidth() > 0f || primaryStyle.secondaryWidth() > 0f);
        if (!drawPrimary && groupRings.isEmpty()) return null;
        return canvas -> {
            if (drawPrimary) {
                paintDualRing(canvas, hits, pose, primaryTarget, primaryStyle, viewport);
            }
            for (int i = 0; i < groupRings.size(); i++) {
                var ring = groupRings.get(i);
                var target = ring.target();
                Widget widget = target.widget();
                if (!widget.isMounted()) continue;
                @Nullable FocusVisualStyle style = ring.style() != null
                        ? ring.style()
                        : widget.environment().get(Environment.FOCUS_VISUAL_STYLE);
                if (style == null || (style.primaryWidth() <= 0f && style.secondaryWidth() <= 0f)) continue;
                // Avoid drawing an identical duplicate ring directly over the primary focus ring.
                if (drawPrimary && target.equals(primaryTarget) && style.equals(primaryStyle)) continue;
                if (ring.style() == null && !widget.usesOverlayFocusRing()) continue;
                paintDualRing(canvas, hits, pose, target, style, viewport);
            }
        };
    }

    /// Strokes a single dual-ring focus indicator aligned to the target's exact transformed geometry.
    private static void paintDualRing(Canvas canvas, @Nullable HitTestSnapshot hits, @Nullable EvaluatedPose pose,
                                      FocusTarget target, FocusVisualStyle style, Size viewport) {
        Widget widget = target.widget();
        if (!widget.isMounted() || widget.layoutGeometry() == null) return;
        @Nullable Rect local = hits != null ? hits.targetLocalBounds(widget, target.partId()) : null;
        @Nullable Affine localToWorld = hits != null ? hits.visualTransform(widget, target.partId(), pose) : null;
        if (local == null || localToWorld == null) {
            Rect widgetBounds = PaintOrder.bounds(widget);
            local = new Rect(0f, 0f, widgetBounds.width(), widgetBounds.height());
            if (target.partId() != null && hits != null) {
                @Nullable var part = hits.part(widget, target.partId());
                if (part != null) local = part.localBounds();
            }
            float wx = 0f, wy = 0f;
            for (@Nullable Widget cur = widget; cur != null; cur = cur.parent()) {
                if (cur.layoutGeometry() != null) {
                    Rect b = PaintOrder.bounds(cur);
                    wx += b.x();
                    wy += b.y();
                }
                @Nullable Widget p = cur.parent();
                if (p instanceof ScrollableViewport vp) {
                    wx -= (float) vp.scrollTranslationX();
                    wy -= (float) vp.scrollTranslationY();
                }
            }
            localToWorld = Affine.translate(wx, wy);
        }
        @Nullable RoundedRect custom = widget.focusVisualBounds(local);
        RoundedRect localShape = custom != null ? custom : RoundedRect.of(local, style.defaultRadii());
        CornerRadii baseRadii = localShape.radii();
        if (localToWorld.isTranslationOnly()) {
            Rect worldBounds = new Rect(
                    localShape.bounds().x() + localToWorld.m02(),
                    localShape.bounds().y() + localToWorld.m12(),
                    localShape.bounds().width(),
                    localShape.bounds().height());
            if (style.secondaryWidth() > 0f) {
                float off = style.outset() + style.secondaryWidth() * 0.5f;
                Rect r = clampRingRect(worldBounds.outset(off, off), style.secondaryWidth(), viewport);
                canvas.strokeRoundedRect(RoundedRect.of(r, expandRadii(baseRadii, off)),
                        style.secondaryWidth(), Brush.solid(style.secondaryColor()));
            }
            if (style.primaryWidth() > 0f) {
                float off = style.outset() + style.secondaryWidth() + style.primaryWidth() * 0.5f;
                Rect r = clampRingRect(worldBounds.outset(off, off), style.primaryWidth(), viewport);
                canvas.strokeRoundedRect(RoundedRect.of(r, expandRadii(baseRadii, off)),
                        style.primaryWidth(), Brush.solid(style.primaryColor()));
            }
        } else {
            canvas.withTransform(localToWorld, c -> {
                Rect lb = localShape.bounds();
                if (style.secondaryWidth() > 0f) {
                    float off = style.outset() + style.secondaryWidth() * 0.5f;
                    c.strokeRoundedRect(RoundedRect.of(lb.outset(off, off), expandRadii(baseRadii, off)),
                            style.secondaryWidth(), Brush.solid(style.secondaryColor()));
                }
                if (style.primaryWidth() > 0f) {
                    float off = style.outset() + style.secondaryWidth() + style.primaryWidth() * 0.5f;
                    c.strokeRoundedRect(RoundedRect.of(lb.outset(off, off), expandRadii(baseRadii, off)),
                            style.primaryWidth(), Brush.solid(style.primaryColor()));
                }
            });
        }
    }

    /// Clamps a focus ring centerline rectangle so the entire stroke stays inside the viewport.
    private static Rect clampRingRect(Rect rect, float strokeWidth, Size viewport) {
        float half = strokeWidth * 0.5f;
        float x0 = Math.max(half, rect.x());
        float y0 = Math.max(half, rect.y());
        float x1 = Math.min(Math.max(x0, viewport.width() - half), rect.maxX());
        float y1 = Math.min(Math.max(y0, viewport.height() - half), rect.maxY());
        return new Rect(x0, y0, Math.max(0f, x1 - x0), Math.max(0f, y1 - y0));
    }

    /// Expands corner radii outward while clamping negative results to zero.
    private static CornerRadii expandRadii(CornerRadii radii, float delta) {
        return new CornerRadii(
                Math.max(0f, radii.topLeft() + delta),
                Math.max(0f, radii.topRight() + delta),
                Math.max(0f, radii.bottomRight() + delta),
                Math.max(0f, radii.bottomLeft() + delta));
    }

    /// Renders collision-avoided KeyTip badges aligned to transformed anchors when access-key mode is active.
    static @Nullable Consumer<Canvas> keyTipOverlay(AccessKeyManager accessKeys,
                                                    @Nullable HitTestSnapshot hits,
                                                    @Nullable EvaluatedPose pose) {
        if (!accessKeys.isActive()) return null;
        accessKeys.refreshTips(hits, pose);
        var tips = accessKeys.activeTips();
        if (tips.isEmpty()) return null;
        return canvas -> {
            var bg = Brush.solid(Color.srgb(0.10f, 0.12f, 0.16f, 0.96f));
            var border = Brush.solid(Color.WHITE);
            for (KeyTipEntry entry : tips) {
                if (entry.badgeBounds().isEmpty()) continue;
                var pill = RoundedRect.of(entry.badgeBounds(), CornerRadii.all(4f));
                canvas.fillRoundedRect(pill, bg);
                canvas.strokeRoundedRect(pill, 1f, border);
            }
        };
    }

    /// Combines two optional overlay painters without allocating when either side is null.
    static @Nullable Consumer<Canvas> combine(@Nullable Consumer<Canvas> first,
                                              @Nullable Consumer<Canvas> second) {
        if (first == null) return second;
        if (second == null) return first;
        return canvas -> {
            first.accept(canvas);
            second.accept(canvas);
        };
    }
}
