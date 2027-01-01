package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.ThemeContrast.pickOnColor;
import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.tone;

/// Fluent 2 icon button rendering its centered vector glyph with elevation border and badge support.
@NotNullByDefault
final class Fluent2IconButtonSkin implements ControlSkin<IconButtonWidget> {
    @Override
    public LayoutMetrics measure(IconButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        float side = c.theme().height(c.size());
        return measureBox(c, limits, side, side);
    }

    @Override
    public void paint(IconButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean selected = !disabled && c.isSelected();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean filled = c.controlStyle() == ControlStyle.FILL;
        boolean outline = c.controlStyle() == ControlStyle.OUTLINE;
        boolean accent = c.variant() == ControlVariant.ACCENT;
        boolean negative = c.variant() == ControlVariant.NEGATIVE;
        float radius = c.shape() == IconButtonShape.CIRCLE
                ? Math.min(box.width(), box.height()) * 0.5f
                : theme.metrics().radiusSm();
        var shape = rounded(box, radius);

        if (filled || selected || hovered || pressed) {
            Color bg = disabled ? p.surfaceSubtle()
                    : (accent && filled) ? (pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent())
                    : (negative && filled) ? (pressed || hovered ? p.negativeHover() : p.negative())
                    : selected ? (pressed ? p.surfaceActive() : p.selectionFill())
                    : pressed ? p.surfaceActive()
                    : hovered ? p.surfaceHover()
                    : p.surface();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
        }

        if (!disabled && (filled || outline || hovered || pressed || hc && selected)) {
            paintElevationBorder(canvas, shape, dark, pressed, accent && filled, hc);
        }

        Color ink = disabled ? p.textDisabled()
                : accent && filled ? p.onAccent()
                : negative && filled ? p.onNegative()
                : selected || accent ? p.accent()
                : negative ? p.negative()
                : p.textPrimary();
        float iconEdge = Math.min(Math.min(box.width(), box.height()) * 0.52f, Math.max(14f, theme.fontSize(c.size()) + 2f));
        var iconBox = new Rect(box.centerX() - iconEdge * 0.5f, box.centerY() - iconEdge * 0.5f, iconEdge, iconEdge);
        c.painter().paint(canvas, iconBox, ink, 1.5f);

        if (c.hasBadgeDot()) {
            Color badgeColor = tone(c.badgeTone(), p);
            canvas.fillCircle(box.maxX() - 6f, box.y() + 6f, 4f, Brush.solid(badgeColor));
        } else if (c.badgeCount() > 0) {
            String text = c.badgeCount() > 99 ? "99+" : Integer.toString(c.badgeCount());
            Color badgeColor = tone(c.badgeTone(), p);
            var shaped = c.shapeText(text, 600, c.environment().get(org.glavo.oruto.core.environment.Environment.WRITING_MODE), 10f);
            float bw = Math.max(14f, (shaped == null ? text.length() * 6f : shaped.extent().width()) + 6f);
            var pill = new Rect(box.maxX() - bw + 2f, box.y() - 2f, bw, 14f);
            canvas.fillRoundedRect(rounded(pill, 7f), Brush.solid(badgeColor));
            if (shaped != null) {
                centered(canvas, pill, shaped, pickOnColor(badgeColor));
            }
        }
        focus(c, canvas, box, radius, null);
    }
}
