package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.SpectrumControl;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.widgets.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical coordinates and common Spectrum 2 surface treatments.
@NotNullByDefault
final class S2Drawing {
    /// Static drawing operations only.
    private S2Drawing() {}

    /// Constrains the logical dimensions in the control's writing mode.
    static LayoutMetrics measureBox(SpectrumControl<?> c, BoxConstraints limits, float inline, float block) {
        var size = limits.constrain(c.isVerticalWriting() ? new Size(block, inline) : new Size(inline, block));
        return LayoutMetrics.of(size.width(), size.height());
    }

    /// Inline length of a physical box.
    static float length(SpectrumControl<?> c, Rect b) {
        return c.isVerticalWriting() ? b.height() : b.width();
    }

    /// Block extent of a physical box.
    static float thickness(SpectrumControl<?> c, Rect b) {
        return c.isVerticalWriting() ? b.width() : b.height();
    }

    /// Centers a slot on the block axis at the requested inline offset.
    static Rect slot(SpectrumControl<?> c, Rect b, float start, float span, float block) {
        if (c.isVerticalWriting()) return new Rect(b.centerX() - block / 2, b.y() + start, block, span);
        return new Rect(c.isRtlHorizontal() ? b.maxX() - start - span : b.x() + start,
                b.centerY() - block / 2, span, block);
    }

    /// Shapes a single line at the selected density.
    static @Nullable TextLayoutResult label(SpectrumControl<?> c, String text, ControlSize size, int weight) {
        return text.isEmpty() ? null : c.shapeText(text, weight, c.environment().get(Environment.WRITING_MODE),
                c.theme().fontSize(size));
    }

    /// Reserves approximate label space when the host has no font chain.
    static float advance(SpectrumControl<?> c, @Nullable TextLayoutResult text, String fallback) {
        if (text == null) return 7f * fallback.length();
        return c.isVerticalWriting() ? text.extent().height() : text.extent().width();
    }

    /// Draws a shaped label centered on both axes.
    static void centered(Canvas canvas, Rect b, @Nullable TextLayoutResult text, Color ink) {
        if (text != null) canvas.drawGlyphRuns(text.glyphRuns(), b.centerX() - text.extent().width() / 2,
                b.centerY() - text.extent().height() / 2, Brush.solid(ink));
    }

    /// Draws a shaped label from its inline start.
    static void text(SpectrumControl<?> c, Canvas canvas, Rect b, float start, @Nullable TextLayoutResult text, Color ink) {
        if (text != null) centered(canvas, slot(c, b, start, advance(c, text, ""), thickness(c, b)), text, ink);
    }

    /// Combined span of a label and optional icons with a six-unit gap between items.
    static float span(float label, @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge) {
        int icons = (leading == null ? 0 : 1) + (trailing == null ? 0 : 1);
        return label + icons * edge + 6 * Math.max(0, icons - (label == 0 ? 1 : 0));
    }

    /// Centers and clips a command label with logical leading and trailing icons.
    static void content(SpectrumControl<?> c, Canvas canvas, Rect box, @Nullable TextLayoutResult label,
                        @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge, Color ink) {
        if (box.isEmpty()) return;
        float width = span(advance(c, label, ""), leading, trailing, edge);
        float start = (length(c, box) - width) / 2;
        canvas.withClip(box, clip -> {
            if (leading != null) VectorIcons.paint(clip, leading, slot(c, box, start, edge, edge), ink, 1.6f);
            text(c, clip, box, start + (leading == null ? 0 : edge + 6), label, ink);
            if (trailing != null) VectorIcons.paint(clip, trailing, slot(c, box, start + width - edge, edge, edge), ink, 1.6f);
        });
    }

    /// Caps the corner radius for short or narrow controls.
    static RoundedRect rounded(Rect b, float radius) {
        return RoundedRect.of(b, CornerRadii.all(Math.min(radius, Math.min(b.width(), b.height()) / 2)));
    }

    /// Strokes entirely inside the given silhouette.
    static void border(Canvas canvas, Rect b, float radius, float width, Color color) {
        var inset = b.inset(width / 2, width / 2);
        if (!inset.isEmpty()) canvas.strokeRoundedRect(rounded(inset, Math.max(0, radius - width / 2)),
                width, Brush.solid(color));
    }

    /// Draws a separator followed by a focus stroke, moving both inside a clipped edge.
    static void focus(SpectrumControl<?> c, Canvas canvas, Rect clip, Rect box, float radius, @Nullable PartId part) {
        focus(c, canvas, clip, box, radius, part, c.theme().palette().focusRing());
    }

    /// Draws the same inset focus outline in the selected part ink.
    static void focus(SpectrumControl<?> c, Canvas canvas, Rect clip, Rect box, float radius,
                      @Nullable PartId part, Color ink) {
        if (!(part == null ? c.hasPseudoState(PseudoState.FOCUS_VISIBLE)
                : c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE))) return;
        var p = c.theme().palette();
        var m = c.theme().metrics();
        float width = m.focusRingWidth(), gap = m.focusRingOffset();
        float room = Math.min(Math.min(box.x() - clip.x(), clip.maxX() - box.maxX()),
                Math.min(box.y() - clip.y(), clip.maxY() - box.maxY()));
        float expansion = Math.clamp(room, 0, width + gap);
        var outer = box.outset(expansion, expansion).intersect(clip);
        if (outer.isEmpty()) return;
        float r = Math.min(radius + expansion, Math.min(outer.width(), outer.height()) / 2);
        border(canvas, outer.inset(width, width), Math.max(0, r - width), gap, p.surface());
        border(canvas, outer, r, width, ink);
    }

    /// Accent ink for an interactive selection.
    static Color accent(SpectrumControl<?> c) {
        var p = c.theme().palette();
        return c.isEffectivelyDisabled() ? p.textDisabled() : c.hasPseudoState(PseudoState.PRESSED)
                ? p.accentActive() : c.hasPseudoState(PseudoState.HOVERED) ? p.accentHover() : p.accent();
    }

    /// Paints shared command chrome and returns the contrasting foreground.
    static Color command(SpectrumControl<?> c, Canvas canvas, Rect b, float radius, ControlVariant variant,
                         ControlStyle style, boolean selected) {
        var theme = c.theme();
        var p = theme.palette();
        boolean disabled = c.isEffectivelyDisabled();
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean filled = style == ControlStyle.FILL;
        var tone = switch (variant) {
            case ACCENT -> accent(c);
            case NEGATIVE -> pressed || hover ? p.negativeHover() : p.negative();
            case PRIMARY -> theme.appearance() == ThemeAppearance.DARK ? Color.argb8(0xffededed) : p.textPrimary();
            case SECONDARY -> p.textSecondary();
        };
        if (selected) tone = accent(c);
        var ink = disabled ? p.textDisabled() : !filled ? tone : selected ? p.onAccent() : switch (variant) {
            case ACCENT -> p.onAccent();
            case NEGATIVE -> p.onNegative();
            default -> p.surface();
        };
        if (filled || selected || hover || pressed) {
            var surface = disabled ? p.surfaceSubtle() : filled ? tone : selected ? p.selectionFill()
                    : pressed ? p.surfaceActive() : p.surfaceHover();
            if (filled && !selected && (hover || pressed)
                    && (variant == ControlVariant.PRIMARY || variant == ControlVariant.SECONDARY)) {
                surface = surface.lerpOklab(p.surface(), pressed ? .22f : .12f);
            }
            canvas.fillRoundedRect(rounded(b, radius), Brush.solid(surface));
        }
        if (style == ControlStyle.OUTLINE || theme.appearance() == ThemeAppearance.HIGH_CONTRAST && (selected || disabled)) {
            border(canvas, b, radius, 2, disabled ? p.textDisabled() : tone);
        }
        return ink;
    }

    /// Foreground or solid fill for a semantic tone.
    static Color tone(Tone tone, ThemePalette p) {
        return switch (tone) {
            case NEUTRAL -> p.textSecondary();
            case ACCENT -> p.accent();
            case INFORMATIVE -> p.informative();
            case POSITIVE -> p.positive();
            case WARNING -> p.notice();
            case NEGATIVE -> p.negative();
        };
    }

    /// Chooses the higher-contrast ink for a solid badge.
    static Color onSolid(Color fill) {
        var linear = fill.toLinearSrgb();
        return .2126 * linear.c0() + .7152 * linear.c1() + .0722 * linear.c2() > .179 ? Color.BLACK : Color.WHITE;
    }
}
