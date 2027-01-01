package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.RatingWidget;
import org.jetbrains.annotations.NotNullByDefault;

/// Material Design 3 star-rating skin using {@code primary} active stars and {@code outline} inactive stars.
@NotNullByDefault
final class M3RatingSkin implements ControlSkin<RatingWidget> {
    @Override
    public LayoutMetrics measure(RatingWidget c, LayoutContext cx, BoxConstraints limits) {
        float star = c.starSize();
        float gap = c.starGap();
        float w = c.maxRating() * star + Math.max(0, c.maxRating() - 1) * gap;
        if (c.caption() != null && !c.caption().isEmpty()) {
            var theme = Theme.from(c.environment());
            var shaped = c.shapeControlText(c.caption(), theme.metrics().fontSm(), 400f, 1.2f, 0f);
            w += 8f + (shaped == null ? c.caption().length() * 6.5f : shaped.extent().width());
        }
        var size = limits.constrain(new Size(w, Math.max(star + 4f, 24f)));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(RatingWidget c, Canvas canvas, Rect box, float scale) {
        var theme = Theme.from(c.environment());
        var scheme = Material3Tokens.from(c.environment()).colors();
        var p = theme.palette();
        boolean disabled = c.isEffectivelyDisabled();
        Color fill = disabled ? p.textDisabled() : scheme.primary();
        Color placeholder = disabled ? p.textDisabled() : scheme.onSurfaceVariant();
        Color outline = disabled ? p.borderSubtle() : scheme.outline();
        RatingWidget.paintStars(c, canvas, box, fill, placeholder, outline,
                disabled ? p.textDisabled() : scheme.onSurfaceVariant(), scheme.primary());
    }
}
