package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.ScrollBarWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Overlay scrollbar expanding on pointer interaction.
@NotNullByDefault
final class S2ScrollBarSkin implements ControlSkin<ScrollBarWidget> {
    /// Keeps the full hit region independent of the visible thumb thickness.
    @Override public LayoutMetrics measure(ScrollBarWidget c, LayoutContext cx, BoxConstraints limits) {
        float span = c.isVertical() ? limits.maxHeight() : limits.maxWidth();
        if (!Float.isFinite(span)) span = 160;
        var size = limits.constrain(c.isVertical() ? new Size(10, span) : new Size(span, 10));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Matches the physical scroll axis and minimum drag length of the behavior.
    @Override public void paint(ScrollBarWidget c, Canvas canvas, Rect b, float scale) {
        if (b.isEmpty()) return;
        var p = c.theme().palette();
        boolean active = !c.isEffectivelyDisabled() && (c.isDragging() || c.hasPseudoState(PseudoState.HOVERED));
        boolean vertical = c.isVertical();
        float span = vertical ? b.height() : b.width();
        double range = c.contentExtent() - c.viewportExtent();
        float thumb = range <= 0 ? span : Math.clamp((float) (span * c.viewportExtent() / c.contentExtent()),
                Math.min(span, 24), span);
        float at = range <= 0 ? 0 : (span - thumb) * (float) Math.clamp(c.scrollOffset() / range, 0, 1);
        float width = Math.min(active ? 7 : 4, vertical ? b.width() : b.height());
        if (active) {
            var ink = p.textPrimary();
            canvas.fillRoundedRect(rounded(b, 5), Brush.solid(Color.of(ink.space(), ink.c0(), ink.c1(), ink.c2(), .08f)));
        }
        var pill = vertical ? new Rect(b.centerX() - width / 2, b.y() + at, width, thumb)
                : new Rect(b.x() + at, b.centerY() - width / 2, thumb, width);
        var color = c.isEffectivelyDisabled() ? p.textDisabled() : c.isDragging() ? p.textPrimary()
                : active ? p.textSecondary() : p.borderStrong();
        canvas.fillRoundedRect(rounded(pill, width / 2), Brush.solid(color));
        focus(c, canvas, b, b, 5, null);
    }
}
