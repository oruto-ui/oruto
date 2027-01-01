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
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.measureContentSlot;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;

/// WinUI 3 / Fluent 2 toggle button switching from `controlFillDefault` with elevation border
/// to `accentFillDefault` when checked or indeterminate.
@NotNullByDefault
final class Fluent2ToggleButtonSkin
        implements ControlSkin<ToggleButtonWidget>, ToggleButtonWidget.ContentSkin {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public Color contentInk(ToggleButtonWidget c) {
        var p = c.theme().palette();
        if (c.isEffectivelyDisabled()) return p.textDisabled();
        boolean engaged = c.checkState() != CheckState.UNCHECKED;
        boolean negative = c.variant() == ControlVariant.NEGATIVE;
        if (engaged) return negative ? p.onNegative() : p.onAccent();
        if (c.controlStyle() == ControlStyle.FILL) {
            return switch (c.variant()) {
                case ACCENT -> p.onAccent();
                case NEGATIVE -> p.onNegative();
                default -> p.textPrimary();
            };
        }
        return negative ? p.negative() : p.textPrimary();
    }

    @Override
    public float contentCornerRadius(ToggleButtonWidget c, Rect box) {
        return c.theme().metrics().radiusSm();
    }

    @Override
    public LayoutMetrics measure(ToggleButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        var theme = c.theme();
        float h = theme.height(c.size());
        float pad = theme.padding(c.size());
        if (c.contentSlot() != null) {
            caption = null;
            return measureContentSlot(c, cx, limits, pad, 0f, h, h);
        }
        boolean engaged = c.checkState() != CheckState.UNCHECKED;
        caption = label(c, c.label(), c.size(), engaged ? 600 : 500);
        float iconEdge = Math.max(14f, theme.fontSize(c.size()));
        @Nullable StandardIcon leading = c.checkState() == CheckState.INDETERMINATE && c.leadingIcon() == null
                ? StandardIcon.MINUS : c.leadingIcon();
        float contentW = span(advance(c, caption, c.label()), leading, c.trailingIcon(), iconEdge, ICON_GAP);
        return measureBox(c, limits, Math.max(h, contentW + pad * 2f), h);
    }

    @Override
    public void paint(ToggleButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean engaged = c.checkState() != CheckState.UNCHECKED;
        boolean negative = c.variant() == ControlVariant.NEGATIVE;
        boolean quiet = c.controlStyle() == ControlStyle.QUIET;
        float r = theme.metrics().radiusSm();
        var shape = rounded(box, r);

        if (disabled) {
            canvas.fillRoundedRect(shape, Brush.solid(p.surfaceSubtle()));
            border(canvas, box, r, 1f, p.borderSubtle());
        } else if (engaged) {
            Color bg = negative ? (pressed || hovered ? p.negativeHover() : p.negative())
                    : pressed ? p.accentActive()
                    : hovered ? p.accentHover()
                    : p.accent();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
            paintElevationBorder(canvas, shape, dark, pressed, true, hc);
        } else if (!quiet || hovered || pressed) {
            Color bg = pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : p.surface();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
            if (!quiet) {
                paintElevationBorder(canvas, shape, dark, pressed, false, hc);
            }
        }

        Color ink = contentInk(c);
        if (c.contentSlot() == null) {
            float iconEdge = Math.max(14f, theme.fontSize(c.size()));
            @Nullable StandardIcon leading = c.checkState() == CheckState.INDETERMINATE && c.leadingIcon() == null
                    ? StandardIcon.MINUS : c.leadingIcon();
            content(c, canvas, box, caption, leading, c.trailingIcon(), iconEdge, ICON_GAP, ICON_STROKE, ink);
        }
        focus(c, canvas, box, r, null);
    }
}
