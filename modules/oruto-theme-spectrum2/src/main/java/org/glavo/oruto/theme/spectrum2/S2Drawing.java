package org.glavo.oruto.theme.spectrum2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.theme.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Logical coordinates and common Spectrum 2 surface treatments.
@NotNullByDefault
final class S2Drawing {
    /// Spacing between command icons and labels.
    static final float ICON_GAP = 6f;
    /// Stroke width of command icons.
    static final float ICON_STROKE = 1.6f;

    /// Static drawing operations only.
    private S2Drawing() {}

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
}
