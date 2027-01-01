package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.ScrollBarWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Fluent 2 overlay scrollbar resting as a `2dp` hairline and expanding to a `6dp` pill on hover/drag.
@NotNullByDefault
final class Fluent2ScrollBarSkin implements ControlSkin<ScrollBarWidget> {
    @Override
    public LayoutMetrics measure(ScrollBarWidget c, LayoutContext cx, BoxConstraints limits) {
        float span = c.isVertical() ? limits.maxHeight() : limits.maxWidth();
        if (!Float.isFinite(span)) span = 160f;
        var size = limits.constrain(c.isVertical() ? new Size(12f, span) : new Size(span, 12f));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(ScrollBarWidget c, Canvas canvas, Rect b, float scale) {
        if (b.isEmpty()) return;
        var p = c.theme().palette();
        boolean active = !c.isEffectivelyDisabled() && (c.isDragging() || c.hasPseudoState(PseudoState.HOVERED));
        boolean vertical = c.isVertical();
        float span = vertical ? b.height() : b.width();
        double range = c.contentExtent() - c.viewportExtent();
        float thumbLen = range <= 0d ? span
                : Math.clamp((float) (span * c.viewportExtent() / c.contentExtent()), Math.min(span, 24f), span);
        float at = range <= 0d ? 0f : (span - thumbLen) * (float) Math.clamp(c.scrollOffset() / range, 0d, 1d);
        float thick = Math.min(active ? 6f : 2f, vertical ? b.width() : b.height());
        if (active) {
            canvas.fillRoundedRect(rounded(b, 6f), Brush.solid(withAlpha(p.surfaceSubtle(), 0.7f)));
        }
        var pill = vertical
                ? new Rect(b.centerX() - thick * 0.5f, b.y() + at, thick, thumbLen)
                : new Rect(b.x() + at, b.centerY() - thick * 0.5f, thumbLen, thick);
        var color = c.isEffectivelyDisabled() ? p.textDisabled()
                : c.isDragging() ? p.textPrimary()
                : active ? p.textSecondary()
                : p.borderStrong();
        canvas.fillRoundedRect(rounded(pill, thick * 0.5f), Brush.solid(color));
        focus(c, canvas, b, 6f, null);
    }
}
