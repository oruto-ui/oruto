package org.glavo.oruto.theme.material3;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.core.control.RangeSlider.*;
import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Modern 2024/2025 Material Design 3 range slider with dual vertical pill handles, track gaps, and stop dots.
@NotNullByDefault
final class M3RangeSliderSkin extends M3InteractiveSkin<RangeSlider> {
    /// Preferred height accommodating the vertical pill handles.
    @Override
    public LayoutMetrics measure(RangeSlider c, LayoutContext cx, BoxConstraints limits) {
        var size = limits.constrain(new Size(200f, 44f));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Natural extent for shrinkable flex containers.
    @Override
    public float intrinsic(RangeSlider c, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        return inline != c.environment().get(Environment.WRITING_MODE).isVertical() ? 200f : 44f;
    }

    /// Emits `TRACK`, `LOWER_THUMB`, and `UPPER_THUMB` sub-parts (placing `LOWER_THUMB` last when meeting at max).
    @Override
    public @Unmodifiable List<SubPart> subParts(RangeSlider c, Rect area) {
        float handleHalf = Math.min(10f, Math.min(area.height(), area.width()) / 2f);
        float length = Math.max(0f, area.width() - handleHalf * 2f);
        float trackH = Math.min(16f, Math.max(8f, area.height() * 0.45f));
        var track = new Rect(handleHalf, area.centerY() - trackH / 2f, length, trackH);
        double span = Math.max(1e-9, c.max() - c.min());
        float low = (float) ((c.lower() - c.min()) / span * length);
        float high = (float) ((c.upper() - c.min()) / span * length);
        float handleH = Math.min(44f, area.height());
        float top = area.centerY() - handleH / 2f;
        var trackPart = new SubPart(TRACK, track, false, false, SemanticRole.GROUP, "Track", null, null, null);
        var lowerPart = new SubPart(LOWER_THUMB, new Rect(low, top, handleHalf * 2f, handleH),
                true, true, SemanticRole.SLIDER, "Lower", c.min(), c.upper(), c.lower());
        var upperPart = new SubPart(UPPER_THUMB, new Rect(high, top, handleHalf * 2f, handleH),
                true, true, SemanticRole.SLIDER, "Upper", c.lower(), c.max(), c.upper());
        if (c.lower() == c.upper() && c.upper() >= c.max()) {
            return List.of(trackPart, upperPart, lowerPart);
        }
        return List.of(trackPart, lowerPart, upperPart);
    }

    /// Paints inactive outer tracks, gapped active inner track, stop dots, and vertical pill handles.
    @Override
    public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
        if (area.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        var parts = subParts(c, area);
        var rail = parts.getFirst().localBounds();
        var low = parts.get(1).id() == LOWER_THUMB ? parts.get(1).localBounds() : parts.get(2).localBounds();
        var high = parts.get(1).id() == UPPER_THUMB ? parts.get(1).localBounds() : parts.get(2).localBounds();
        int lowMask = c.partPseudoStateMask(LOWER_THUMB);
        int highMask = c.partPseudoStateMask(UPPER_THUMB);
        boolean disabled = c.isDisabled();
        boolean lowDisabled = disabled || c.isPartDisabled(LOWER_THUMB)
                || (lowMask & PseudoState.DISABLED.mask()) != 0;
        boolean highDisabled = disabled || c.isPartDisabled(UPPER_THUMB)
                || (highMask & PseudoState.DISABLED.mask()) != 0;

        Color activeColor = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.primary();
        Color trackColor = disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.secondaryContainer();
        float r = rail.height() / 2f;
        float gap = 6f;
        float lowW = width(c, LOWER_THUMB, lowMask);
        float highW = width(c, UPPER_THUMB, highMask);

        var trackRadii = c.partPresented(TRACK, StyleKey.CORNER_RADII, CornerRadii.all(r));
        var trackShape = RoundedRect.of(rail, trackRadii);
        if (c.hasPartStyle(TRACK, StyleKey.BACKGROUND)) {
            canvas.fillRoundedRect(trackShape, c.partBrush(TRACK, trackColor));
        } else {
            // Left inactive segment.
            float leftEnd = low.centerX() - gap - lowW / 2f;
            if (leftEnd > rail.x()) {
                canvas.fillRoundedRect(RoundedRect.of(new Rect(rail.x(), rail.y(), leftEnd - rail.x(), rail.height()),
                        new CornerRadii(r, 2f, 2f, r)), Brush.solid(trackColor));
            }
            // Right inactive segment.
            float rightStart = high.centerX() + gap + highW / 2f;
            if (rail.maxX() > rightStart) {
                canvas.fillRoundedRect(RoundedRect.of(new Rect(rightStart, rail.y(), rail.maxX() - rightStart, rail.height()),
                        new CornerRadii(2f, r, r, 2f)), Brush.solid(trackColor));
            }
        }

        // Active inner segment between the two handle gaps.
        float activeStart = low.centerX() + gap + lowW / 2f;
        float activeEnd = high.centerX() - gap - highW / 2f;
        if (activeEnd > activeStart) {
            var activeRadii = c.partPresented(INDICATOR, StyleKey.CORNER_RADII, CornerRadii.all(2f));
            canvas.fillRoundedRect(RoundedRect.of(new Rect(activeStart, rail.y(), activeEnd - activeStart, rail.height()),
                    activeRadii), c.partBrush(INDICATOR, activeColor));
        }
        if (c.partBorderWidth(TRACK, 0f) > 0f) {
            c.paintPartBorder(TRACK, canvas, trackShape, 0f, colors.outline());
        }

        double count = (c.max() - c.min()) / c.step();
        boolean ticks = count > 0 && count <= 24;
        for (int i = 0; i <= (ticks ? count : 1); i++) {
            float x = ticks ? rail.x() + rail.width() * (float) (i / count)
                    : i == 0 ? rail.x() + 4f : rail.maxX() - 4f;
            if (Math.abs(x - low.centerX()) <= gap + lowW / 2f
                    || Math.abs(x - high.centerX()) <= gap + highW / 2f) continue;
            canvas.fillCircle(x, rail.centerY(), 2f, Brush.solid(x > low.centerX() && x < high.centerX()
                    ? colors.onPrimary() : activeColor));
        }
        paintThumb(c, LOWER_THUMB, lowMask, lowDisabled, activeColor, colors.secondary(), canvas, low, lowW);
        paintThumb(c, UPPER_THUMB, highMask, highDisabled, activeColor, colors.secondary(), canvas, high, highW);
        bubble(c, canvas, low, lowMask, lowDisabled, c.lower(), "low");
        bubble(c, canvas, high, highMask, highDisabled, c.upper(), "high");
    }

    /// Paints one vertical pill handle honoring part opacity, background, border, and focus/edit rings.
    private static void paintThumb(RangeSlider c, PartId part, int state, boolean disabled,
                                   Color accent, Color focusColor, Canvas canvas, Rect slot, float w) {
        @Nullable Float opacity = c.partPresentedOrNull(part, StyleKey.OPACITY);
        if (opacity == null || opacity >= 1f) {
            drawThumb(c, part, state, disabled, accent, focusColor, canvas, slot, w);
        } else if (opacity > 0f) {
            canvas.withOpacity(opacity, layer -> drawThumb(c, part, state, disabled, accent, focusColor, layer, slot, w));
        }
    }

    /// Draws the vertical pill handle and focus/edited outlines.
    private static void drawThumb(RangeSlider c, PartId part, int state, boolean disabled,
                                  Color accent, Color focusColor, Canvas canvas, Rect slot, float w) {
        boolean edited = (state & PseudoState.EDITED.mask()) != 0;
        boolean focused = (state & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        var pill = new Rect(slot.centerX() - w / 2f, slot.y(), w, slot.height());
        var shape = RoundedRect.of(pill, CornerRadii.all(w / 2f));
        Color fill = disabled ? withAlpha(Theme.from(c.environment()).palette().textPrimary(), 0.38f) : accent;
        canvas.fillRoundedRect(shape, c.partBrush(part, fill));
        if (c.partBorderWidth(part, 0f) > 0f) {
            c.paintPartBorder(part, canvas, shape, 0f, c.partInk(part, accent));
        }
        if (!disabled && (edited || focused)) {
            var ring = pill.outset(3f, 2f);
            border(canvas, ring, (w / 2f) + 3f, edited ? 2.5f : 2f, c.partInk(part, focusColor));
        }
    }

    /// Each thumb retains its own press animation.
    private float width(RangeSlider c, PartId part, int mask) {
        return feedback.spring(part).animateTo(c, (mask & PseudoState.PRESSED.mask()) != 0 ? 2f : 4f,
                tokens(c).motion().fastSpatial());
    }

    /// Displays the active endpoint above its handle without affecting layout.
    private void bubble(RangeSlider c, Canvas canvas, Rect slot, int mask, boolean disabled, double value, String key) {
        boolean show = !disabled && (mask & (PseudoState.PRESSED.mask() | PseudoState.FOCUS_VISIBLE.mask())) != 0;
        float pop = feedback.spring(key).animateTo(c, show ? 1f : 0f, tokens(c).motion().fastSpatial());
        if (pop <= 0f || !c.environment().containsLocal(TextWidget.FONTS)) return;
        var style = TextStyle.builder(c.environment().get(TextWidget.FONTS), 12f * pop).build().withWeight(500);
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 0L, 1);
        String label = value == (long) value ? Long.toString((long) value) : Double.toString(value);
        var text = c.runtime().textLayoutEngine().layout(TextParagraph.of(label, style), limits);
        float w = text.extent().width() + 20f * pop;
        var pill = new Rect(slot.centerX() - w / 2f, slot.y() - 6f - 28f * pop, w, 28f * pop);
        var colors = tokens(c).colors();
        canvas.fillRoundedRect(rounded(pill, 14f * pop), Brush.solid(colors.inverseSurface()));
        centered(canvas, pill, text, colors.inverseOnSurface());
    }
}
