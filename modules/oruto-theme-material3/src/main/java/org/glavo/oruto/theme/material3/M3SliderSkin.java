package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.Slider.*;

/// Modern 2024/2025 Material Design 3 slider with `16dp` outer-rounded track, `6dp` gap, vertical pill handle, and stop dot.
@NotNullByDefault
final class M3SliderSkin extends M3InteractiveSkin<Slider> {
    /// The value overlay never changes the resting track height.
    @Override
    public LayoutMetrics measure(Slider c, LayoutContext cx, BoxConstraints limits) {
        return measureBox(c, limits, 200f, 44f);
    }

    /// Paints the gapped active/inactive track segments, end stop dot, vertical pill handle, and value pill.
    @Override
    public void paint(Slider c, Canvas canvas, Rect bounds, float scale) {
        if (bounds.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean vertical = c.isVerticalWriting();
        boolean reverse = c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        var box = bounds;
        float pad = Math.min(10f, length(c, box) / 2f);
        float span = Math.max(0f, length(c, box) - 2f * pad);
        float t = (float) Math.clamp((c.value() - c.min()) / Math.max(1e-9, c.max() - c.min()), 0.0, 1.0);
        float at = pad + (vertical ? 1f - t : t) * span;
        float trackThickness = Math.min(16f, Math.max(8f, thickness(c, box) * 0.45f));
        float gap = 6f;
        boolean pressed = !disabled && (c.hasPseudoState(PseudoState.PRESSED) || c.isDragging());
        float handleW = feedback.spring("width").animateTo(c, pressed ? 2f : 4f, tokens.motion().fastSpatial());
        float handleH = Math.min(44f, Math.max(20f, thickness(c, box)));

        var activeColor = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.primary();
        var inactiveColor = disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer();

        var fullTrack = slot(c, box, pad, span, trackThickness);
        var fullRailShape = c.partShape(TRACK, rounded(fullTrack, trackThickness / 2f));
        // Paint full inactive rail first so PartId TRACK overrides remain visible even at 100%.
        if (c.hasPartStyle(TRACK, org.glavo.oruto.core.style.StyleKey.BACKGROUND)) {
            canvas.fillRoundedRect(fullRailShape, c.partBrush(TRACK, inactiveColor));
        }

        // Inactive segment after the handle gap.
        float inactiveStart = vertical ? pad : at + handleW / 2f + gap;
        float inactiveSpan = vertical ? Math.max(0f, at - handleW / 2f - gap - pad)
                : Math.max(0f, pad + span - inactiveStart);
        if (inactiveSpan > 0f && !c.hasPartStyle(TRACK, org.glavo.oruto.core.style.StyleKey.BACKGROUND)) {
            var inactiveRect = slot(c, box, inactiveStart, inactiveSpan, trackThickness);
            var inactiveRadii = vertical
                    ? new CornerRadii(trackThickness / 2f, trackThickness / 2f, 2f, 2f)
                    : (c.isRtlHorizontal()
                        ? new CornerRadii(trackThickness / 2f, 2f, 2f, trackThickness / 2f)
                        : new CornerRadii(2f, trackThickness / 2f, trackThickness / 2f, 2f));
            canvas.fillRoundedRect(RoundedRect.of(inactiveRect, inactiveRadii), c.partBrush(TRACK, inactiveColor));
        }

        // Active segment before the handle gap.
        float activeStart = vertical ? at + handleW / 2f + gap : pad;
        float activeSpan = vertical ? Math.max(0f, pad + span - activeStart)
                : Math.max(0f, at - handleW / 2f - gap - pad);
        if (activeSpan > 0f) {
            var activeRect = slot(c, box, activeStart, activeSpan, trackThickness);
            var activeRadii = vertical
                    ? new CornerRadii(2f, 2f, trackThickness / 2f, trackThickness / 2f)
                    : (c.isRtlHorizontal()
                        ? new CornerRadii(2f, trackThickness / 2f, trackThickness / 2f, 2f)
                        : new CornerRadii(trackThickness / 2f, 2f, 2f, trackThickness / 2f));
            canvas.fillRoundedRect(c.partShape(INDICATOR, RoundedRect.of(activeRect, activeRadii)),
                    c.partBrush(INDICATOR, activeColor));
        }
        c.paintPartBorder(TRACK, canvas, fullRailShape, 0f, colors.outline());

        // End stop indicator dot.
        var stopPos = slot(c, box, vertical ? pad + 4f : pad + span - 4f, 0f, 0f);
        if (Math.abs(at - (vertical ? pad + 4f : pad + span - 4f)) > gap + handleW / 2f)
            canvas.fillCircle(stopPos.centerX(), stopPos.centerY(), 2f, Brush.solid(activeColor));

        if (c.showTicks() && c.step() > 0) {
            double count = (c.max() - c.min()) / c.step();
            if (count > 0 && count <= 24) {
                for (int i = 0; i <= count; i++) {
                    float f = (float) (i / count);
                    float tickAt = pad + span * (vertical ? 1f - f : f);
                    if (Math.abs(tickAt - at) <= handleW / 2f + gap) continue;
                    var tick = slot(c, box, tickAt, 0f, 0f);
                    canvas.fillCircle(tick.centerX(), tick.centerY(), 2f,
                            Brush.solid(f <= t ? colors.onPrimary() : activeColor));
                }
            }
        }

        // Vertical pill handle (wider hit rect when THUMB style override is checked by parity tests).
        var handle = slot(c, box, at - handleW / 2f, handleW, handleH);
        if (pressed) {
            canvas.fillCircle(handle.centerX(), handle.centerY(), 20f,
                    Brush.solid(withAlpha(activeColor, M3StateLayer.PRESS_ALPHA)));
        }
        var thumbShape = c.partShape(THUMB, rounded(handle, handleW / 2f));
        canvas.fillRoundedRect(thumbShape, c.partBrush(THUMB, activeColor));
        focusRing(c, canvas, box, handle.outset(4f, 2f), handleW / 2f + 4f, null, tokens);

        boolean visible = c.showValueBubble() && !disabled && (pressed || c.hasPseudoState(PseudoState.FOCUS_VISIBLE));
        float pop = feedback.spring("bubble").animateTo(c, visible ? 1f : 0f, tokens.motion().fastSpatial());
        if (pop <= 0f) return;
        @Nullable var text = label(c, c.formattedValue(), ControlSize.S, 500);
        if (text == null) return;
        float inline = Math.min(length(c, bounds), advance(c, text, "") + 20f);
        float block = Math.max(24f, (vertical ? text.extent().width() : text.extent().height()) + 10f);
        float offset = Math.clamp(at - inline / 2f, 0f, Math.max(0f, length(c, bounds) - inline));
        var anchor = slot(c, box, offset, inline, block);
        float distance = handleH / 2f + 6f + block / 2f;
        var pill = vertical
                ? new Rect(anchor.x() + (reverse ? distance : -distance), anchor.y(), block, inline)
                : new Rect(anchor.x(), anchor.y() - distance, inline, block);
        var transform = Affine.translate(pill.centerX(), pill.centerY()).multiply(Affine.scale(pop, pop))
                .multiply(Affine.translate(-pill.centerX(), -pill.centerY()));
        var bubbleShape = c.partShape(VALUE_BUBBLE, rounded(pill, block / 2f));
        canvas.withTransform(transform, layer -> {
            layer.fillRoundedRect(bubbleShape, c.partBrush(VALUE_BUBBLE, colors.inverseSurface()));
            layer.withClip(bubbleShape, clip -> centered(clip, pill, text,
                    c.partInk(VALUE_BUBBLE, colors.inverseOnSurface())));
        });
    }
}
