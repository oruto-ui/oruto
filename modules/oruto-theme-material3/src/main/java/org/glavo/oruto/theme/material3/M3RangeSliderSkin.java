package org.glavo.oruto.theme.material3;

import java.math.BigDecimal;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Affine;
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

    /// Returns whether horizontal text direction is RTL for this slider.
    private static boolean isRtlHorizontal(RangeSlider c) {
        return !c.environment().get(Environment.WRITING_MODE).isVertical()
                && c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
    }

    /// Emits `TRACK`, `LOWER_THUMB`, and `UPPER_THUMB` sub-parts mirroring horizontal RTL layouts.
    @Override
    public @Unmodifiable List<SubPart> subParts(RangeSlider c, Rect area) {
        float handleHalf = Math.min(10f, Math.min(area.height(), area.width()) / 2f);
        float length = Math.max(0f, area.width() - handleHalf * 2f);
        float trackH = Math.min(16f, Math.max(8f, area.height() * 0.45f));
        var track = new Rect(handleHalf, area.centerY() - trackH / 2f, length, trackH);
        double span = Math.max(1e-9, c.max() - c.min());
        boolean rtl = isRtlHorizontal(c);
        double lowFrac = (c.lower() - c.min()) / span;
        double highFrac = (c.upper() - c.min()) / span;
        float low = (float) ((rtl ? 1.0 - lowFrac : lowFrac) * length);
        float high = (float) ((rtl ? 1.0 - highFrac : highFrac) * length);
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
        boolean rtl = isRtlHorizontal(c);

        Color activeColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.primary();
        Color trackColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : colors.secondaryContainer();
        Color activeDot = disabled ? withAlpha(colors.inverseOnSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onPrimary();
        Color inactiveDot = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSecondaryContainer();
        float r = rail.height() / 2f;
        float gap = 6f;
        float lowW = width(c, LOWER_THUMB, lowMask);
        float highW = width(c, UPPER_THUMB, highMask);
        Rect leftThumb = rtl ? high : low;
        Rect rightThumb = rtl ? low : high;
        float leftW = rtl ? highW : lowW;
        float rightW = rtl ? lowW : highW;

        var trackRadii = c.partPresented(TRACK, StyleKey.CORNER_RADII, CornerRadii.all(r));
        var trackShape = RoundedRect.of(rail, trackRadii);
        if (c.hasPartStyle(TRACK, StyleKey.BACKGROUND)) {
            canvas.fillRoundedRect(trackShape, c.partBrush(TRACK, trackColor));
        } else {
            float leftEnd = leftThumb.centerX() - gap - leftW / 2f;
            if (leftEnd > rail.x()) {
                canvas.fillRoundedRect(RoundedRect.of(new Rect(rail.x(), rail.y(), leftEnd - rail.x(), rail.height()),
                        new CornerRadii(r, 2f, 2f, r)), Brush.solid(trackColor));
            }
            float rightStart = rightThumb.centerX() + gap + rightW / 2f;
            if (rail.maxX() > rightStart) {
                canvas.fillRoundedRect(RoundedRect.of(new Rect(rightStart, rail.y(), rail.maxX() - rightStart, rail.height()),
                        new CornerRadii(2f, r, r, 2f)), Brush.solid(trackColor));
            }
        }

        float activeStart = leftThumb.centerX() + gap + leftW / 2f;
        float activeEnd = rightThumb.centerX() - gap - rightW / 2f;
        if (activeEnd > activeStart) {
            var activeRadii = c.partPresented(INDICATOR, StyleKey.CORNER_RADII, CornerRadii.all(2f));
            canvas.fillRoundedRect(RoundedRect.of(new Rect(activeStart, rail.y(), activeEnd - activeStart, rail.height()),
                    activeRadii), c.partBrush(INDICATOR, activeColor));
        }
        if (c.partBorderWidth(TRACK, 0f) > 0f) {
            c.paintPartBorder(TRACK, canvas, trackShape, 0f, colors.outline());
        }

        double count = (c.max() - c.min()) / c.step();
        boolean hasTicks = count > 0.0 && count <= 24.0;
        float innerStart = rail.x() + 6f;
        float innerSpan = Math.max(0f, rail.width() - 12f);
        for (int i = 0; i <= (hasTicks ? count : 1); i++) {
            float x = hasTicks ? innerStart + innerSpan * (float) (i / count)
                    : i == 0 ? innerStart : innerStart + innerSpan;
            if (Math.abs(x - leftThumb.centerX()) <= gap + leftW / 2f
                    || Math.abs(x - rightThumb.centerX()) <= gap + rightW / 2f) continue;
            boolean inside = x > leftThumb.centerX() && x < rightThumb.centerX();
            canvas.fillCircle(x, rail.centerY(), 2f, Brush.solid(inside ? activeDot : inactiveDot));
        }
        paintThumb(c, LOWER_THUMB, lowMask, lowDisabled, activeColor, colors.secondary(), colors.onSurface(),
                area, canvas, low, lowW);
        paintThumb(c, UPPER_THUMB, highMask, highDisabled, activeColor, colors.secondary(), colors.onSurface(),
                area, canvas, high, highW);

        // Show at most one active value bubble at a time, preferring pressed/edited over focused.
        int activeMask = PseudoState.PRESSED.mask() | PseudoState.EDITED.mask();
        boolean showLow = !lowDisabled && (lowMask & (activeMask | PseudoState.FOCUS_VISIBLE.mask())) != 0;
        boolean showHigh = !highDisabled && (highMask & (activeMask | PseudoState.FOCUS_VISIBLE.mask())) != 0;
        if (showLow && showHigh) {
            boolean lowEngaged = (lowMask & activeMask) != 0;
            boolean highEngaged = (highMask & activeMask) != 0;
            if (highEngaged && !lowEngaged) showLow = false;
            else showHigh = false;
        }
        bubble(c, canvas, area, low, showLow, c.lower(), "low");
        bubble(c, canvas, area, high, showHigh, c.upper(), "high");
    }

    /// Paints one vertical pill handle honoring part opacity, background, border, and focus/edit rings.
    private static void paintThumb(RangeSlider c, PartId part, int state, boolean disabled,
                                   Color accent, Color focusColor, Color onSurface, Rect clip,
                                   Canvas canvas, Rect slot, float w) {
        @Nullable Float opacity = c.partPresentedOrNull(part, StyleKey.OPACITY);
        if (opacity == null || opacity >= 1f) {
            drawThumb(c, part, state, disabled, accent, focusColor, onSurface, clip, canvas, slot, w);
        } else if (opacity > 0f) {
            canvas.withOpacity(opacity, layer -> drawThumb(c, part, state, disabled, accent, focusColor, onSurface,
                    clip, layer, slot, w));
        }
    }

    /// Draws the vertical pill handle and outer focus indicator ring.
    private static void drawThumb(RangeSlider c, PartId part, int state, boolean disabled,
                                  Color accent, Color focusColor, Color onSurface, Rect clip,
                                  Canvas canvas, Rect slot, float w) {
        boolean edited = (state & PseudoState.EDITED.mask()) != 0;
        boolean focused = (state & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        var pill = new Rect(slot.centerX() - w / 2f, slot.y(), w, slot.height());
        var shape = RoundedRect.of(pill, CornerRadii.all(w / 2f));
        Color fill = disabled ? withAlpha(onSurface, M3StateLayer.DISABLED_CONTENT_ALPHA) : accent;
        canvas.fillRoundedRect(shape, c.partBrush(part, fill));
        if (c.partBorderWidth(part, 0f) > 0f) {
            c.paintPartBorder(part, canvas, shape, 0f, c.partInk(part, accent));
        }
        if (!disabled && (edited || focused)) {
            float ringWidth = 3f;
            float gap = 2f;
            float room = Math.min(Math.min(pill.x() - clip.x(), clip.maxX() - pill.maxX()),
                    Math.min(pill.y() - clip.y(), clip.maxY() - pill.maxY()));
            float expansion = Math.clamp(room, 0f, ringWidth + gap);
            var outer = pill.outset(expansion, expansion).intersect(clip);
            if (!outer.isEmpty()) {
                border(canvas, outer, Math.min(Math.min(outer.width(), outer.height()) / 2f, w / 2f + expansion),
                        ringWidth, c.partInk(part, focusColor));
            }
        }
    }

    /// Each thumb retains its own press/focus narrowing animation.
    private float width(RangeSlider c, PartId part, int mask) {
        int narrowMask = PseudoState.PRESSED.mask() | PseudoState.FOCUS_VISIBLE.mask() | PseudoState.EDITED.mask();
        return feedback.spring(part).animateTo(c, (mask & narrowMask) != 0 ? 2f : 4f,
                tokens(c).motion().fastSpatial());
    }

    /// Displays the active endpoint above its handle using MD3 `44dp` pill geometry without affecting layout.
    private void bubble(RangeSlider c, Canvas canvas, Rect area, Rect slot, boolean show, double value, String key) {
        var tokens = tokens(c);
        float pop = feedback.spring(key).animateTo(c, show ? 1f : 0f, tokens.motion().fastSpatial());
        if (pop <= 0f || !c.environment().containsLocal(TextWidget.FONTS)) return;
        var role = tokens.typography().labelLarge();
        var style = TextStyle.builder(c.environment().get(TextWidget.FONTS), role.fontSize())
                .lineHeightMultiplier(role.lineHeight() / role.fontSize())
                .letterSpacing(role.letterSpacing())
                .build().withWeight(role.fontWeight());
        var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                TextDirection.AUTO, TextAlign.START, 0L, 1);
        String label = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
        var text = c.runtime().textLayoutEngine().layout(TextParagraph.of(label, style), limits);
        float w = Math.max(48f, Math.min(area.width(), text.extent().width() + 24f));
        float h = 44f;
        float x = Math.clamp(slot.centerX() - w / 2f, area.x(), Math.max(area.x(), area.maxX() - w));
        var pill = new Rect(x, slot.y() - 4f - h, w, h);
        var transform = Affine.translate(pill.centerX(), pill.centerY()).multiply(Affine.scale(pop, pop))
                .multiply(Affine.translate(-pill.centerX(), -pill.centerY()));
        var colors = tokens.colors();
        var shape = rounded(pill, h / 2f);
        canvas.withTransform(transform, layer -> {
            layer.fillRoundedRect(shape, Brush.solid(colors.inverseSurface()));
            layer.withClip(shape, clip -> centered(clip, pill, text, colors.inverseOnSurface()));
        });
    }
}
