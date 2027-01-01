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
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.HyperlinkButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.measureContentSlot;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;

/// WinUI 3 / Fluent 2 hyperlink button with subtle rounded hover fill, accent text, and focus ring.
@NotNullByDefault
final class Fluent2HyperlinkButtonSkin
        implements ControlSkin<HyperlinkButtonWidget>, HyperlinkButtonWidget.ContentSkin {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public Color contentInk(HyperlinkButtonWidget c) {
        var p = c.theme().palette();
        if (c.isEffectivelyDisabled()) return p.textDisabled();
        if (c.hasPseudoState(PseudoState.PRESSED)) return p.accentActive();
        if (c.hasPseudoState(PseudoState.HOVERED)) return p.accentHover();
        if (c.isVisited() && c.theme().appearance() != ThemeAppearance.HIGH_CONTRAST) {
            Color visitedTint = c.theme().appearance() == ThemeAppearance.DARK
                    ? Color.argb8(0xFFB39DDB) : Color.argb8(0xFF5A3286);
            return p.accent().lerpOklab(visitedTint, 0.65f);
        }
        return p.accent();
    }

    @Override
    public float contentCornerRadius(HyperlinkButtonWidget c, Rect box) {
        return c.theme().metrics().radiusSm();
    }

    @Override
    public LayoutMetrics measure(HyperlinkButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        var theme = c.theme();
        float h = Math.max(24f, theme.height(c.size()) - 4f);
        float pad = Math.max(6f, theme.padding(c.size()) * 0.5f);
        if (c.contentSlot() != null) {
            caption = null;
            return measureContentSlot(c, cx, limits, pad, 2f, 24f, h);
        }
        caption = label(c, c.label(), c.size(), 500);
        float iconEdge = Math.max(12f, theme.fontSize(c.size()));
        float contentW = span(advance(c, caption, c.label()), c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP);
        return measureBox(c, limits, Math.max(24f, contentW + pad * 2f), h);
    }

    @Override
    public void paint(HyperlinkButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        float r = theme.metrics().radiusSm();

        if (hovered || pressed) {
            Color bg = pressed ? p.surfaceActive() : p.surfaceHover();
            canvas.fillRoundedRect(rounded(box, r), Brush.solid(bg));
        }

        Color ink = contentInk(c);
        if (c.contentSlot() == null) {
            float iconEdge = Math.max(12f, theme.fontSize(c.size()));
            content(c, canvas, box, caption, c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP, ICON_STROKE, ink);
            boolean drawUnderline = !c.underlineOnHoverOnly() || hovered || pressed || focused;
            if (drawUnderline && !c.label().isEmpty() && !disabled) {
                float adv = advance(c, caption, c.label());
                float total = span(adv, c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP);
                float start = (length(c, box) - total) * 0.5f
                        + (c.leadingIcon() == null ? 0f : iconEdge + ICON_GAP);
                float fontH = theme.fontSize(c.size());
                Rect line = c.isVerticalWriting()
                        ? new Rect(box.centerX() - fontH * 0.5f - 2f, box.y() + start, 1f, adv)
                        : new Rect(c.isRtlHorizontal() ? box.maxX() - start - adv : box.x() + start,
                                box.centerY() + fontH * 0.55f, adv, 1f);
                canvas.fillRect(line, Brush.solid(ink));
            }
        }
        focus(c, canvas, box, r, null);
    }
}
