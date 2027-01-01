package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.BadgeVariant;
import org.glavo.oruto.widgets.BadgeWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.pickOnColor;
import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;
import static org.glavo.oruto.widgets.SkinDrawing.tone;

/// Windows 11 `InfoBadge` pill or notification dot with semantic Fluent 2 status colors.
@NotNullByDefault
final class Fluent2BadgeSkin implements ControlSkin<BadgeWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public LayoutMetrics measure(BadgeWidget c, LayoutContext cx, BoxConstraints limits) {
        if (c.isDot()) return measureBox(c, limits, 8f, 8f);
        if (c.semanticRole() == null) return measureBox(c, limits, 0f, 0f);
        caption = label(c, c.label(), c.size(), 600);
        float w = span(advance(c, caption, c.label()), c.icon(), null, 12f, ICON_GAP);
        float h = Math.max(16f, c.theme().height(c.size()) - 6f);
        return measureBox(c, limits, Math.max(h, w + 12f), h);
    }

    @Override
    public void paint(BadgeWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || c.semanticRole() == null) return;
        var p = c.theme().palette();
        var tint = c.isEffectivelyDisabled() ? p.textDisabled() : tone(c.tone(), p);
        if (c.isDot()) {
            float r = Math.min(4f, Math.min(box.width(), box.height()) * 0.5f);
            canvas.fillCircle(box.centerX(), box.centerY(), r, Brush.solid(tint));
            return;
        }
        boolean numeric = !c.label().isEmpty()
                && c.label().chars().allMatch(ch -> Character.isDigit(ch) || ch == '+');
        float radius = numeric ? thickness(c, box) * 0.5f : 4f;
        boolean hc = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        var shape = rounded(box, radius);
        if (c.variant() == BadgeVariant.SOLID) {
            canvas.fillRoundedRect(shape, Brush.solid(tint));
        } else if (c.variant() == BadgeVariant.OUTLINE || hc) {
            border(canvas, box, radius, 1f, tint);
        } else {
            canvas.fillRoundedRect(shape, Brush.solid(p.surface().lerpOklab(tint, 0.14f)));
            border(canvas, box, radius, 1f, withAlpha(tint, 0.30f));
        }
        var ink = c.variant() == BadgeVariant.SOLID ? pickOnColor(tint) : tint;
        content(c, canvas, box, caption, c.icon(), null, 12f, ICON_GAP, ICON_STROKE, ink);
    }
}
