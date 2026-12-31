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
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical coordinates and common Spectrum 2 surface treatments.
@NotNullByDefault
final class S2Drawing {
    /// Static drawing operations only.
    private S2Drawing() {}

    /// Constrains the logical dimensions in the control's writing mode.
    static LayoutMetrics measureBox(ThemedControl<?> c, BoxConstraints limits, float inline, float block) {
        return org.glavo.oruto.widgets.SkinDrawing.measureBox(c, limits, inline, block);
    }

    /// Inline length of a physical box.
    static float length(ThemedControl<?> c, Rect b) {
        return org.glavo.oruto.widgets.SkinDrawing.length(c, b);
    }

    /// Block extent of a physical box.
    static float thickness(ThemedControl<?> c, Rect b) {
        return org.glavo.oruto.widgets.SkinDrawing.thickness(c, b);
    }

    /// Centers a slot on the block axis at the requested inline offset.
    static Rect slot(ThemedControl<?> c, Rect b, float start, float span, float block) {
        return org.glavo.oruto.widgets.SkinDrawing.slot(c, b, start, span, block);
    }

    /// Shapes a single line at the selected density.
    static @Nullable TextLayoutResult label(ThemedControl<?> c, String text, ControlSize size, int weight) {
        return org.glavo.oruto.widgets.SkinDrawing.label(c, text, size, weight);
    }

    /// Reserves approximate label space when the host has no font chain.
    static float advance(ThemedControl<?> c, @Nullable TextLayoutResult text, String fallback) {
        return org.glavo.oruto.widgets.SkinDrawing.advance(c, text, fallback);
    }

    /// Draws a shaped label centered on both axes.
    static void centered(Canvas canvas, Rect b, @Nullable TextLayoutResult text, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.centered(canvas, b, text, ink);
    }

    /// Draws a shaped label from its inline start.
    static void text(ThemedControl<?> c, Canvas canvas, Rect b, float start, @Nullable TextLayoutResult text, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.text(c, canvas, b, start, text, ink);
    }

    /// Combined span of a label and optional icons with a six-unit gap between items.
    static float span(float label, @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge) {
        return org.glavo.oruto.widgets.SkinDrawing.span(label, leading, trailing, edge, 6f);
    }

    /// Centers and clips a command label with logical leading and trailing icons.
    static void content(ThemedControl<?> c, Canvas canvas, Rect box, @Nullable TextLayoutResult label,
                        @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.content(c, canvas, box, label, leading, trailing, edge, 6f, 1.6f, ink);
    }

    /// Caps the corner radius for short or narrow controls.
    static RoundedRect rounded(Rect b, float radius) {
        return org.glavo.oruto.widgets.SkinDrawing.rounded(b, radius);
    }

    /// Strokes entirely inside the given silhouette.
    static void border(Canvas canvas, Rect b, float radius, float width, Color color) {
        org.glavo.oruto.widgets.SkinDrawing.border(canvas, b, radius, width, color);
    }

    /// Draws a separator followed by a focus stroke, moving both inside a clipped edge.
    static void focus(ThemedControl<?> c, Canvas canvas, Rect clip, Rect box, float radius, @Nullable PartId part) {
        focus(c, canvas, clip, box, radius, part, c.theme().palette().focusRing());
    }

    /// Draws the same inset focus outline in the selected part ink via {@link org.glavo.oruto.widgets.SkinDrawing}.
    static void focus(ThemedControl<?> c, Canvas canvas, Rect clip, Rect box, float radius,
                      @Nullable PartId part, Color ink) {
        if (!(part == null ? c.hasPseudoState(PseudoState.FOCUS_VISIBLE)
                : c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE))) return;
        var p = c.theme().palette();
        var m = c.theme().metrics();
        float width = m.focusRingWidth(), gap = m.focusRingOffset();
        float room = Math.min(Math.min(box.x() - clip.x(), clip.maxX() - box.maxX()),
                Math.min(box.y() - clip.y(), clip.maxY() - box.maxY()));
        float expansion = Math.clamp(room, 0f, width + gap);
        var outer = box.outset(expansion, expansion).intersect(clip);
        if (outer.isEmpty()) return;
        float r = Math.min(radius + expansion, Math.min(outer.width(), outer.height()) * 0.5f);
        border(canvas, outer.inset(width, width), Math.max(0f, r - width), gap, p.surface());
        org.glavo.oruto.widgets.SkinDrawing.outerFocusRing(c, canvas, clip, box,
                CornerRadii.all(radius), part, width, gap, ink);
    }

    /// Accent ink for an interactive selection.
    static Color accent(ThemedControl<?> c) {
        var p = c.theme().palette();
        return c.isEffectivelyDisabled() ? p.textDisabled() : c.hasPseudoState(PseudoState.PRESSED)
                ? p.accentActive() : c.hasPseudoState(PseudoState.HOVERED) ? p.accentHover() : p.accent();
    }

    /// Paints shared command chrome and returns the contrasting foreground.
    static Color command(ThemedControl<?> c, Canvas canvas, Rect b, float radius, ControlVariant variant,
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
        return org.glavo.oruto.widgets.SkinDrawing.tone(tone, p);
    }

    /// Chooses the higher-contrast ink for a solid badge.
    static Color onSolid(Color fill) {
        return org.glavo.oruto.theme.ThemeContrast.pickOnColor(fill);
    }
}
