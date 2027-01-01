package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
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

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.content;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.measureContentSlot;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.span;

/// Material Design 3 hyperlink skin with `primary` ink, bounded state-layer/ripple pill, and underline transition.
@NotNullByDefault
final class M3HyperlinkButtonSkin extends M3InteractiveSkin<HyperlinkButtonWidget>
        implements HyperlinkButtonWidget.ContentSkin {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public Color contentInk(HyperlinkButtonWidget c) {
        var colors = tokens(c).colors();
        if (c.isEffectivelyDisabled()) {
            return withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        }
        if (c.isVisited() && c.theme().appearance() != ThemeAppearance.HIGH_CONTRAST) {
            return colors.tertiary();
        }
        return colors.primary();
    }

    @Override
    public float contentCornerRadius(HyperlinkButtonWidget c, Rect box) {
        return Math.min(box.width(), box.height()) * 0.5f;
    }

    @Override
    public LayoutMetrics measure(HyperlinkButtonWidget c, LayoutContext cx, BoxConstraints limits) {
        var tokens = tokens(c);
        float h = Math.max(24f, height(c.theme(), c.size()) - 4f);
        float pad = 10f;
        if (c.contentSlot() != null) {
            caption = null;
            return measureContentSlot(c, cx, limits, pad, 2f, 24f, h);
        }
        caption = label(c, c.label(), tokens.typography().labelLarge());
        float iconEdge = Math.max(14f, c.theme().fontSize(c.size()));
        float contentW = span(advance(c, caption, c.label()), c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP);
        return measureBox(c, limits, Math.max(24f, contentW + pad * 2f), h);
    }

    @Override
    public void paint(HyperlinkButtonWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        float radius = Math.min(box.width(), box.height()) * 0.5f;
        var shape = rounded(box, radius);
        Color ink = contentInk(c);

        if (!disabled) {
            feedback.paint(c, canvas, box, shape, ink, hovered, focused, pressed, null);
        }
        if (c.contentSlot() == null) {
            float iconEdge = Math.max(14f, c.theme().fontSize(c.size()));
            content(c, canvas, box, caption, c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP, ICON_STROKE, ink);
            boolean drawUnderline = !c.underlineOnHoverOnly() || hovered || pressed || focused;
            if (drawUnderline && !c.label().isEmpty() && !disabled) {
                float adv = advance(c, caption, c.label());
                float total = span(adv, c.leadingIcon(), c.trailingIcon(), iconEdge, ICON_GAP);
                float start = (length(c, box) - total) * 0.5f
                        + (c.leadingIcon() == null ? 0f : iconEdge + ICON_GAP);
                float fontH = c.theme().fontSize(c.size());
                Rect line = c.isVerticalWriting()
                        ? new Rect(box.centerX() - fontH * 0.5f - 2f, box.y() + start, 1f, adv)
                        : new Rect(c.isRtlHorizontal() ? box.maxX() - start - adv : box.x() + start,
                                box.centerY() + fontH * 0.55f, adv, 1f);
                canvas.fillRect(line, Brush.solid(ink));
            }
        }
        outerFocusRing(c, canvas, box, box, radius, null, tokens);
    }
}
