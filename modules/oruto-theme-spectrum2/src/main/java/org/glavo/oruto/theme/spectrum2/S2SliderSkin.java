package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.label;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;
import static org.glavo.oruto.widgets.SliderWidget.*;

/// Slider with a hollow handle and optional tick marks and value pill.
@NotNullByDefault
final class S2SliderSkin implements ControlSkin<SliderWidget> {
    /// Reserves a line at block-start for the value pill when requested.
    @Override public LayoutMetrics measure(SliderWidget c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 180, Math.max(26, c.theme().height(ControlSize.S)) + bubbleSpace(c));
    }

    /// Includes text leading, padding and separation from the handle.
    private float bubbleSpace(SliderWidget c) {
        return c.showValueBubble() ? c.theme().fontSize(ControlSize.S) * 1.5f + 12 : 0;
    }

    /// Mirrors the behavior's ten-unit end stops and bottom-to-top vertical range.
    @Override public void paint(SliderWidget c, Canvas canvas, Rect bounds, float scale) {
        if (bounds.isEmpty()) return;
        var p = c.theme().palette();
        boolean vertical = c.isVerticalWriting();
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float reserve = thickness(c, bounds) >= 26 + bubbleSpace(c) ? bubbleSpace(c) : 0;
        var box = vertical
                ? new Rect(bounds.x() + (reverse ? 0 : reserve), bounds.y(), bounds.width() - reserve, bounds.height())
                : new Rect(bounds.x(), bounds.y() + reserve, bounds.width(), bounds.height() - reserve);
        float span = Math.max(0, length(c, box) - 20);
        float t = (float) ((c.value() - c.min()) / (c.max() - c.min()));
        float start = Math.min(10, length(c, box) / 2);
        float at = start + (vertical ? 1 - t : t) * span;
        var track = slot(c, box, start, span, 4);
        var fill = slot(c, box, vertical ? at : start, span * t, 4);
        var ink = accent(c);
        var rail = c.partShape(TRACK, rounded(track, 2));
        canvas.fillRoundedRect(rail, c.partBrush(TRACK, c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST
                ? p.border() : p.surfaceActive()));
        if (!fill.isEmpty()) canvas.fillRoundedRect(c.partShape(INDICATOR, rounded(fill, 2)), c.partBrush(INDICATOR, ink));
        c.paintPartBorder(TRACK, canvas, rail, 0, p.border());
        if (c.showTicks() && c.step() > 0) {
            double count = (c.max() - c.min()) / c.step();
            if (count > 0 && count <= 24) {
                for (int i = 0; i <= count; i++) {
                    float fraction = (float) (i / count);
                    var tick = slot(c, box, start + span * (vertical ? 1 - fraction : fraction), 0, 0);
                    canvas.fillCircle(tick.centerX(), tick.centerY(), 1,
                            Brush.solid(fraction <= t ? p.onAccent() : p.borderStrong()));
                }
            }
        }
        boolean hot = !c.isEffectivelyDisabled() && (c.hasPseudoState(PseudoState.HOVERED) || c.isDragging());
        var thumb = slot(c, box, at - 9, 18, 18);
        float x = thumb.centerX(), y = thumb.centerY();
        if (c.hasPartStyle(THUMB, StyleKey.BORDER_WIDTH) || c.hasPartStyle(THUMB, StyleKey.BORDER_COLOR)
                || c.hasPartStyle(THUMB, StyleKey.SHADOW) || c.hasPartStyle(THUMB, StyleKey.BACKGROUND)) {
            c.paintPartCircle(THUMB, canvas, thumb, p.surface(), hot ? 3 : 2, ink, null);
        } else {
            canvas.fillCircle(x, y, 9, Brush.solid(ink));
            canvas.fillCircle(x, y, hot ? 6 : 7, Brush.solid(p.surface()));
        }
        focus(c, canvas, box, thumb, 9, null, c.partInk(THUMB, p.focusRing()));

        // Under a tight block constraint only show the overlay during interaction.
        if (reserve == 0 && !c.isOverlay()) return;
        @Nullable var text = label(c, c.formattedValue(), ControlSize.S, 600);
        if (text == null) return;
        float inline = Math.min(length(c, bounds), advance(c, text, "") + 16);
        float block = (vertical ? text.extent().width() : text.extent().height()) + 8;
        if (reserve > 0) block = Math.min(block, reserve - 3);
        float offset = Math.clamp(at - inline / 2, 0, length(c, bounds) - inline);
        var anchor = slot(c, box, offset, inline, block);
        float distance = 16 + block / 2;
        var pill = vertical ? new Rect(anchor.x() + (reverse ? distance : -distance), anchor.y(), block, inline)
                : new Rect(anchor.x(), anchor.y() - distance, inline, block);
        var shape = c.partShape(VALUE_BUBBLE, rounded(pill, block / 2));
        canvas.fillRoundedRect(shape, c.partBrush(VALUE_BUBBLE, ink));
        canvas.withClip(shape, clip -> centered(clip, pill, text, c.partInk(VALUE_BUBBLE, p.onAccent())));
    }
}
