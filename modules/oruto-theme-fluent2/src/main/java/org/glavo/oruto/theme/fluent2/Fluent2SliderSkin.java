package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.SliderWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Fluent 2 Slider with `4dp` rounded track, concentric scaling thumb (`10 -> 12 -> 8dp`), and value bubble.
@NotNullByDefault
final class Fluent2SliderSkin implements ControlSkin<SliderWidget> {
    /// Reserves vertical space above the track when the value bubble is visible.
    private static float bubbleSpace(SliderWidget c) {
        return c.showValueBubble() ? c.theme().fontSize(ControlSize.S) * 1.5f + 12f : 0f;
    }

    @Override
    public LayoutMetrics measure(SliderWidget c, LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(160f, 24f + bubbleSpace(c)));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(SliderWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = c.theme();
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);

        float reserve = box.height() >= 24f + bubbleSpace(c) ? bubbleSpace(c) : 0f;
        var body = new Rect(box.x(), box.y() + reserve, box.width(), box.height() - reserve);
        float trackY = body.centerY() - 2f;
        float span = Math.max(0f, body.width() - 20f);
        float startX = body.x() + Math.min(10f, body.width() * 0.5f);
        float fraction = c.max() <= c.min() ? 0f : (float) ((c.value() - c.min()) / (c.max() - c.min()));
        fraction = Math.clamp(fraction, 0f, 1f);
        if (c.isRtlHorizontal()) fraction = 1f - fraction;
        float thumbX = startX + fraction * span;

        var trackRect = new Rect(startX, trackY, span, 4f);
        var rail = c.partShape(SliderWidget.TRACK, RoundedRect.of(trackRect, CornerRadii.all(2f)));
        canvas.fillRoundedRect(rail, c.partBrush(SliderWidget.TRACK, p.border()));
        c.paintPartBorder(SliderWidget.TRACK, canvas, rail, 0f, p.border());

        float fillStart = c.isRtlHorizontal() ? thumbX : startX;
        float fillW = Math.max(0f, c.isRtlHorizontal() ? (startX + span) - thumbX : thumbX - startX);
        if (fillW > 0f) {
            var fillRect = new Rect(fillStart, trackY, fillW, 4f);
            canvas.fillRoundedRect(c.partShape(SliderWidget.INDICATOR, RoundedRect.of(fillRect, CornerRadii.all(2f))),
                    c.partBrush(SliderWidget.INDICATOR, disabled ? p.textDisabled() : p.accent()));
        }

        var thumbRect = new Rect(thumbX - 9f, body.centerY() - 9f, 18f, 18f);
        if (c.hasPartStyle(SliderWidget.THUMB, StyleKey.BACKGROUND)
                || c.hasPartStyle(SliderWidget.THUMB, StyleKey.BORDER_COLOR)
                || c.hasPartStyle(SliderWidget.THUMB, StyleKey.BORDER_WIDTH)
                || c.hasPartStyle(SliderWidget.THUMB, StyleKey.SHADOW)) {
            c.paintPartCircle(SliderWidget.THUMB, canvas, thumbRect, p.surface(), 1f, p.border(), null);
        } else {
            var thumbShape = rounded(thumbRect, 9f);
            canvas.fillCircle(thumbX, body.centerY(), 9f, Brush.solid(p.surfaceElevated()));
            paintElevationBorder(canvas, thumbShape, dark, pressed, false, hc);
            float innerRadius = pressed ? 4f : hovered ? 6f : 5f;
            canvas.fillCircle(thumbX, body.centerY(), innerRadius,
                    Brush.solid(disabled ? p.textDisabled() : p.accent()));
        }
        focus(c, canvas, thumbRect, 9f, null);

        if (reserve == 0f && !c.isOverlay()) return;
        var shaped = c.shapeText(c.formattedValue(), theme.fontSize(ControlSize.S));
        if (shaped == null) return;
        float pillW = Math.min(box.width(), shaped.extent().width() + 16f);
        float pillH = Math.min(reserve > 0f ? reserve - 4f : shaped.extent().height() + 8f,
                shaped.extent().height() + 8f);
        float pillX = Math.clamp(thumbX - pillW * 0.5f, box.x(), box.maxX() - pillW);
        float pillY = body.y() - pillH - 2f;
        var pillRect = new Rect(pillX, pillY, pillW, pillH);
        var bubbleShape = c.partShape(SliderWidget.VALUE_BUBBLE, RoundedRect.of(pillRect, CornerRadii.all(4f)));
        canvas.fillRoundedRect(bubbleShape, c.partBrush(SliderWidget.VALUE_BUBBLE, p.surfaceElevated()));
        c.paintPartBorder(SliderWidget.VALUE_BUBBLE, canvas, bubbleShape, 1f, p.border());
        Color ink = c.partInk(SliderWidget.VALUE_BUBBLE, p.textPrimary());
        centered(canvas, pillRect, shaped, ink);
    }
}
