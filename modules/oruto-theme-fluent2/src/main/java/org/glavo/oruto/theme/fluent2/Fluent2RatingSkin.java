package org.glavo.oruto.theme.fluent2;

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

/// WinUI 3 Fluent 2 star-rating skin using Accent fill, subtle placeholder tint, and crisp outlines.
@NotNullByDefault
final class Fluent2RatingSkin implements ControlSkin<RatingWidget> {
    @Override
    public LayoutMetrics measure(RatingWidget c, LayoutContext cx, BoxConstraints limits) {
        float star = c.starSize();
        float gap = c.starGap();
        float w = c.maxRating() * star + Math.max(0, c.maxRating() - 1) * gap;
        if (c.caption() != null && !c.caption().isEmpty()) {
            var shaped = c.shapeControlText(c.caption(), Fluent2TypeScale.CAPTION.fontSize(), 400f,
                    Fluent2TypeScale.CAPTION.lineHeightRatio(), 0f);
            w += 8f + (shaped == null ? c.caption().length() * 6.5f : shaped.extent().width());
        }
        var size = limits.constrain(new Size(w, Math.max(star + 4f, 24f)));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(RatingWidget c, Canvas canvas, Rect box, float scale) {
        var p = Theme.from(c.environment()).palette();
        boolean disabled = c.isEffectivelyDisabled();
        Color fill = disabled ? p.textDisabled() : c.isHovering() ? p.accentHover() : p.accent();
        Color placeholder = disabled ? p.textDisabled() : p.textSecondary();
        Color outline = disabled ? p.borderSubtle() : p.borderStrong();
        RatingWidget.paintStars(c, canvas, box, fill, placeholder, outline,
                disabled ? p.textDisabled() : p.textSecondary(), p.focusRing());
    }
}
