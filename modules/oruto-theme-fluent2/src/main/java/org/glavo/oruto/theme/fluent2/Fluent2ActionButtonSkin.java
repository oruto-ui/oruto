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
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;

/// Fluent 2 `4dp` button with 1px top-light gradient elevation border and RTL-aware leading/trailing icons.
@NotNullByDefault
final class Fluent2ActionButtonSkin implements ControlSkin<ActionButtonWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        var theme = c.theme();
        float h = theme.height(c.size());
        caption = label(c, c.label(), c.size(), c.variant() == ControlVariant.ACCENT ? 600 : 500);
        float textW = advance(c, caption, c.label());
        float iconEdge = Math.max(14f, theme.fontSize(c.size()));
        float contentW = span(textW, c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP);
        float pad = theme.padding(c.size());
        return measureBox(c, limits, Math.max(h, contentW + pad * 2f), h);
    }

    @Override
    public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean filled = c.controlStyle() == ControlStyle.FILL;
        boolean accent = c.variant() == ControlVariant.ACCENT;
        boolean negative = c.variant() == ControlVariant.NEGATIVE;
        boolean outline = c.controlStyle() == ControlStyle.OUTLINE;
        float r = theme.metrics().radiusSm();
        var shape = rounded(box, r);

        if (filled || hovered || pressed) {
            Color bg = disabled ? p.surfaceSubtle()
                    : accent && filled ? (pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent())
                    : negative && filled ? (pressed || hovered ? p.negativeHover() : p.negative())
                    : pressed ? p.surfaceActive()
                    : hovered ? p.surfaceHover()
                    : p.surface();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
        }

        if (!disabled && (filled || outline)) {
            if (negative && filled && !hc) {
                paintElevationBorder(canvas, shape, dark, pressed, true, false);
            } else {
                paintElevationBorder(canvas, shape, dark, pressed, accent && filled, hc);
            }
        } else if (disabled && (filled || outline)) {
            border(canvas, box, r, 1f, p.borderSubtle());
        }

        Color ink = disabled ? p.textDisabled()
                : accent && filled ? p.onAccent()
                : negative && filled ? p.onNegative()
                : negative ? p.negative()
                : accent ? p.accent()
                : p.textPrimary();
        float iconEdge = Math.max(14f, theme.fontSize(c.size()));
        content(c, canvas, box, caption, c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP, ICON_STROKE, ink);
        focus(c, canvas, box, r, null);
    }
}
