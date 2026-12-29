package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.ScrollBar;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Minimal Material Design 3 pill scrollbar darkening from `outlineVariant` to `onSurfaceVariant` on interaction.
@NotNullByDefault
final class M3ScrollBarSkin implements ControlSkin<ScrollBar> {
    /// Reserves an unobtrusive hit region without shifting content layout.
    @Override
    public LayoutMetrics measure(ScrollBar c, LayoutContext cx, BoxConstraints limits) {
        float span = c.isVertical() ? limits.maxHeight() : limits.maxWidth();
        if (!Float.isFinite(span)) span = 160f;
        var size = limits.constrain(c.isVertical() ? new Size(10f, span) : new Size(span, 10f));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Paints the full-pill thumb along the active scroll axis.
    @Override
    public void paint(ScrollBar c, Canvas canvas, Rect b, float scale) {
        if (b.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean active = !disabled && (c.isDragging() || c.hasPseudoState(PseudoState.HOVERED));
        boolean vertical = c.isVertical();
        float span = vertical ? b.height() : b.width();
        double range = c.contentExtent() - c.viewportExtent();
        float thumbLen = range <= 0 ? span : Math.clamp(
                (float) (span * c.viewportExtent() / c.contentExtent()), Math.min(span, 24f), span);
        float at = range <= 0 ? 0f : (span - thumbLen) * (float) Math.clamp(c.scrollOffset() / range, 0.0, 1.0);
        float width = Math.min(active ? 6f : 4f, vertical ? b.width() : b.height());
        var pill = vertical
                ? new Rect(b.centerX() - width / 2f, b.y() + at, width, thumbLen)
                : new Rect(b.x() + at, b.centerY() - width / 2f, thumbLen, width);
        var fill = disabled ? withAlpha(colors.onSurface(), 0.2f)
                : active ? colors.onSurfaceVariant() : colors.outlineVariant();
        canvas.fillRoundedRect(rounded(pill, width / 2f), Brush.solid(fill));
        focusRing(c, canvas, b, b, 5f, null, tokens);
    }
}
