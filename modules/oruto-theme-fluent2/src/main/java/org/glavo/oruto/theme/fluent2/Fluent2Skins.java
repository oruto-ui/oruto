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
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.ScrollBarWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.jetbrains.annotations.NotNullByDefault;

/// Lookless Microsoft Fluent 2 control skins with 1px top-light gradient borders and pill indicators.
@NotNullByDefault
final class Fluent2Skins {
    /// Immutable skin registry shared across all Fluent 2 theme presets.
    static final SkinRegistry REGISTRY = SkinRegistry.EMPTY
            .with(ActionButtonWidget.class, Fluent2ActionButtonSkin::new)
            .with(IconButtonWidget.class, Fluent2IconButtonSkin::new)
            .with(ToggleSwitchWidget.class, Fluent2ToggleSwitchSkin::new)
            .with(SliderWidget.class, Fluent2SliderSkin::new)
            .with(ProgressBarWidget.class, Fluent2ProgressBarSkin::new)
            .with(ScrollBarWidget.class, Fluent2ScrollBarSkin::new);

    /// Static registry holder only.
    private Fluent2Skins() {}

    /// Fluent 2 `4dp` button with 1px top-light gradient elevation border.
    @NotNullByDefault
    private static final class Fluent2ActionButtonSkin implements ControlSkin<ActionButtonWidget> {
        @Override public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            var theme = c.theme();
            float h = theme.height(c.size());
            var text = c.shapeText(c.label(), theme.fontSize(c.size()));
            float textW = text == null ? c.label().length() * 7f : text.extent().width();
            float pad = theme.padding(c.size());
            float w = Math.max(h, textW + pad * 2f + (c.leadingIcon() != null ? 20f : 0f)
                    + (c.trailingIcon() != null ? 20f : 0f));
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(w, h));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = c.theme();
            var p = theme.palette();
            boolean dark = theme.appearance() == ThemeAppearance.DARK;
            boolean disabled = c.isEffectivelyDisabled();
            boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
            boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
            boolean accent = c.variant() == ControlVariant.ACCENT;
            boolean filled = c.controlStyle() == ControlStyle.FILL;
            float r = theme.metrics().radiusSm();
            var shape = RoundedRect.of(box, CornerRadii.all(r));
            if (filled || hovered || pressed) {
                Color bg = disabled ? p.surfaceSubtle()
                        : accent && filled ? (pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent())
                        : c.variant() == ControlVariant.NEGATIVE && filled ? (pressed || hovered ? p.negativeHover() : p.negative())
                        : pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : p.surface();
                canvas.fillRoundedRect(shape, Brush.solid(bg));
            }
            if (!disabled && (filled || c.controlStyle() == ControlStyle.OUTLINE)) {
                var border = Fluent2ElevationBorder.controlBorder(box, dark, pressed, accent && filled);
                canvas.strokeRoundedRect(shape, 1f, border);
            }
            Color ink = disabled ? p.textDisabled()
                    : accent && filled ? p.onAccent()
                    : c.variant() == ControlVariant.NEGATIVE && filled ? p.onNegative()
                    : p.textPrimary();
            var layout = c.shapeText(c.label(), theme.fontSize(c.size()));
            if (layout != null) {
                float tx = box.x() + (box.width() - layout.extent().width()) * 0.5f;
                float ty = box.y() + (box.height() - layout.extent().height()) * 0.5f;
                canvas.drawGlyphRuns(layout.glyphRuns(), tx, ty, Brush.solid(ink));
            }
            c.paintFocusRing(canvas, box, r, null);
        }
    }

    /// Fluent 2 compact square icon button with gradient border on hover/fill.
    @NotNullByDefault
    private static final class Fluent2IconButtonSkin implements ControlSkin<IconButtonWidget> {
        @Override public LayoutMetrics measure(IconButtonWidget c, LayoutContext cx, BoxConstraints limits) {
            float side = c.theme().height(ControlSize.M);
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(side, side));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(IconButtonWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var theme = c.theme();
            var p = theme.palette();
            boolean dark = theme.appearance() == ThemeAppearance.DARK;
            boolean pressed = !c.isEffectivelyDisabled() && c.hasPseudoState(PseudoState.PRESSED);
            boolean hovered = !c.isEffectivelyDisabled() && c.hasPseudoState(PseudoState.HOVERED);
            float r = theme.metrics().radiusSm();
            var shape = RoundedRect.of(box, CornerRadii.all(r));
            if (hovered || pressed) {
                canvas.fillRoundedRect(shape, Brush.solid(pressed ? p.surfaceActive() : p.surfaceHover()));
                canvas.strokeRoundedRect(shape, 1f, Fluent2ElevationBorder.controlBorder(box, dark, pressed, false));
            }
            c.paintFocusRing(canvas, box, r, null);
        }
    }

    /// Fluent 2 pill ToggleSwitch with outlined thumb when off, filled accent thumb when on, and part-style parity.
    @NotNullByDefault
    private static final class Fluent2ToggleSwitchSkin implements ControlSkin<ToggleSwitchWidget> {
        @Override public LayoutMetrics measure(ToggleSwitchWidget c, LayoutContext cx, BoxConstraints limits) {
            float labelW = 0f;
            if (!c.label().isEmpty()) {
                var text = c.shapeText(c.label(), c.theme().fontSize(ControlSize.M));
                labelW = 8f + (text == null ? c.label().length() * 7f : text.extent().width());
            }
            var size = limits.constrain(new Size(40f + labelW, Math.max(20f, c.theme().height(ControlSize.M))));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(ToggleSwitchWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            boolean on = c.visualChecked();
            boolean hovered = !disabled && c.hasPseudoState(PseudoState.HOVERED);
            var trackRect = new Rect(box.x(), box.centerY() - 10f, 40f, 20f);
            var track = c.partShape(ToggleSwitchWidget.TRACK, RoundedRect.of(trackRect, CornerRadii.all(10f)));
            canvas.fillRoundedRect(track, c.partBrush(ToggleSwitchWidget.TRACK, on ? p.accent() : p.surface()));
            c.paintPartBorder(ToggleSwitchWidget.TRACK, canvas, track, on ? 0f : 1f, p.borderStrong());
            float thumbR = hovered ? 6.5f : 5.5f;
            float cx = on ? trackRect.maxX() - 10f : trackRect.x() + 10f;
            var thumbRect = new Rect(cx - thumbR, trackRect.centerY() - thumbR, thumbR * 2f, thumbR * 2f);
            c.paintPartCircle(ToggleSwitchWidget.THUMB, canvas, thumbRect,
                    on ? p.onAccent() : p.textSecondary(), 0f, p.border(), null);
            if (!c.label().isEmpty()) {
                var text = c.shapeText(c.label(), c.theme().fontSize(ControlSize.M));
                if (text != null) {
                    Color ink = c.partInk(ToggleSwitchWidget.LABEL, disabled ? p.textDisabled() : p.textPrimary());
                    canvas.drawGlyphRuns(text.glyphRuns(), trackRect.maxX() + 8f,
                            box.centerY() - text.extent().height() * 0.5f, Brush.solid(ink));
                }
            }
            c.paintFocusRing(canvas, trackRect, 10f, null);
        }
    }

    /// Fluent 2 Slider with thin rounded track, concentric circular thumb, optional value bubble, and part-style parity.
    @NotNullByDefault
    private static final class Fluent2SliderSkin implements ControlSkin<SliderWidget> {
        /// Space reserved above the track when the value bubble is visible.
        private static float bubbleSpace(SliderWidget c) {
            return c.showValueBubble() ? c.theme().fontSize(ControlSize.S) * 1.5f + 12f : 0f;
        }

        @Override public LayoutMetrics measure(SliderWidget c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(160f, 24f + bubbleSpace(c)));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(SliderWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            float reserve = box.height() >= 24f + bubbleSpace(c) ? bubbleSpace(c) : 0f;
            var body = new Rect(box.x(), box.y() + reserve, box.width(), box.height() - reserve);
            float trackY = body.centerY() - 2f;
            float span = Math.max(0f, body.width() - 20f);
            float startX = body.x() + Math.min(10f, body.width() * 0.5f);
            float fraction = c.max() <= c.min() ? 0f : (float) ((c.value() - c.min()) / (c.max() - c.min()));
            fraction = Math.clamp(fraction, 0f, 1f);
            float thumbX = startX + fraction * span;
            var trackRect = new Rect(startX, trackY, span, 4f);
            var rail = c.partShape(SliderWidget.TRACK, RoundedRect.of(trackRect, CornerRadii.all(2f)));
            canvas.fillRoundedRect(rail, c.partBrush(SliderWidget.TRACK, p.border()));
            c.paintPartBorder(SliderWidget.TRACK, canvas, rail, 0f, p.border());
            float fillW = Math.max(0f, thumbX - startX);
            if (fillW > 0f) {
                var fillRect = new Rect(startX, trackY, fillW, 4f);
                canvas.fillRoundedRect(c.partShape(SliderWidget.INDICATOR, RoundedRect.of(fillRect, CornerRadii.all(2f))),
                        c.partBrush(SliderWidget.INDICATOR, p.accent()));
            }
            var thumbRect = new Rect(thumbX - 9f, body.centerY() - 9f, 18f, 18f);
            if (c.hasPartStyle(SliderWidget.THUMB, StyleKey.BACKGROUND)
                    || c.hasPartStyle(SliderWidget.THUMB, StyleKey.BORDER_COLOR)
                    || c.hasPartStyle(SliderWidget.THUMB, StyleKey.BORDER_WIDTH)
                    || c.hasPartStyle(SliderWidget.THUMB, StyleKey.SHADOW)) {
                c.paintPartCircle(SliderWidget.THUMB, canvas, thumbRect, p.surface(), 1f, p.border(), null);
            } else {
                canvas.fillCircle(thumbX, body.centerY(), 9f, Brush.solid(p.surface()));
                canvas.strokeRoundedRect(RoundedRect.of(thumbRect, CornerRadii.all(9f)), 1f, Brush.solid(p.border()));
                canvas.fillCircle(thumbX, body.centerY(), 5f, Brush.solid(p.accent()));
            }
            c.paintFocusRing(canvas, thumbRect, 9f, null);

            if (reserve == 0f && !c.isOverlay()) return;
            var text = c.shapeText(c.formattedValue(), c.theme().fontSize(ControlSize.S));
            if (text == null) return;
            float pillW = Math.min(box.width(), text.extent().width() + 16f);
            float pillH = Math.min(reserve > 0f ? reserve - 4f : text.extent().height() + 8f, text.extent().height() + 8f);
            float pillX = Math.clamp(thumbX - pillW * 0.5f, box.x(), box.maxX() - pillW);
            float pillY = body.y() - pillH - 2f;
            var pillRect = new Rect(pillX, pillY, pillW, pillH);
            var bubbleShape = c.partShape(SliderWidget.VALUE_BUBBLE, RoundedRect.of(pillRect, CornerRadii.all(pillH * 0.5f)));
            canvas.fillRoundedRect(bubbleShape, c.partBrush(SliderWidget.VALUE_BUBBLE, p.accent()));
            Color ink = c.partInk(SliderWidget.VALUE_BUBBLE, p.onAccent());
            canvas.drawGlyphRuns(text.glyphRuns(),
                    pillRect.centerX() - text.extent().width() * 0.5f,
                    pillRect.centerY() - text.extent().height() * 0.5f,
                    Brush.solid(ink));
        }
    }

    /// Fluent 2 thin `3dp` rounded ProgressBar with part-style parity.
    @NotNullByDefault
    private static final class Fluent2ProgressBarSkin implements ControlSkin<ProgressBarWidget> {
        @Override public LayoutMetrics measure(ProgressBarWidget c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(160f, 4f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(ProgressBarWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            var trackRect = new Rect(box.x(), box.centerY() - 1.5f, box.width(), 3f);
            var rail = c.partShape(ProgressBarWidget.TRACK, RoundedRect.of(trackRect, CornerRadii.all(1.5f)));
            canvas.fillRoundedRect(rail, c.partBrush(ProgressBarWidget.TRACK, p.borderSubtle()));
            c.paintPartBorder(ProgressBarWidget.TRACK, canvas, rail, 0f, p.border());
            double ratio = Math.clamp(c.value(), 0d, 1d);
            float w = (float) (box.width() * ratio);
            if (w > 0f) {
                var indRect = new Rect(box.x(), box.centerY() - 1.5f, w, 3f);
                var ind = c.partShape(ProgressBarWidget.INDICATOR, RoundedRect.of(indRect, CornerRadii.all(1.5f)));
                canvas.withClip(rail, clip -> clip.fillRoundedRect(ind,
                        c.partBrush(ProgressBarWidget.INDICATOR, c.isEffectivelyDisabled() ? p.textDisabled() : p.accent())));
            }
        }
    }

    /// Fluent 2 slim pill ScrollBar.
    @NotNullByDefault
    private static final class Fluent2ScrollBarSkin implements ControlSkin<ScrollBarWidget> {
        @Override public LayoutMetrics measure(ScrollBarWidget c, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(12f, 120f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override public void paint(ScrollBarWidget c, Canvas canvas, Rect box, float scale) {
            var p = c.theme().palette();
            canvas.fillRoundedRect(RoundedRect.of(box.centerX() - 2f, box.y() + 2f, 4f, Math.max(0f, box.height() - 4f), 2f),
                    Brush.solid(p.borderStrong()));
        }
    }
}
