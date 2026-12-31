package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared logical-axis layout, Fluent 2 elevation borders, bottom focus bars, and pill indicators.
@NotNullByDefault
final class Fluent2Drawing {
    /// Static drawing helpers only.
    private Fluent2Drawing() {}

    /// Constrains preferred inline/block dimensions in the control's active writing mode.
    static LayoutMetrics measureBox(ThemedControl<?> c, BoxConstraints limits, float inline, float block) {
        return org.glavo.oruto.widgets.SkinDrawing.measureBox(c, limits, inline, block);
    }

    /// Inline extent of a physical rectangle.
    static float length(ThemedControl<?> c, Rect b) {
        return org.glavo.oruto.widgets.SkinDrawing.length(c, b);
    }

    /// Block extent of a physical rectangle.
    static float thickness(ThemedControl<?> c, Rect b) {
        return org.glavo.oruto.widgets.SkinDrawing.thickness(c, b);
    }

    /// Positions a block-centered slot at the requested inline offset, mirroring RTL horizontally.
    static Rect slot(ThemedControl<?> c, Rect b, float start, float span, float block) {
        return org.glavo.oruto.widgets.SkinDrawing.slot(c, b, start, span, block);
    }

    /// Returns a color with the same space and RGB channels and the supplied straight alpha.
    static Color withAlpha(Color color, float alpha) {
        return org.glavo.oruto.theme.ThemeContrast.withAlpha(color, alpha);
    }

    /// Shapes a single line at the control's density font size and requested font weight.
    static @Nullable TextLayoutResult label(ThemedControl<?> c, String text, ControlSize size, int weight) {
        return org.glavo.oruto.widgets.SkinDrawing.label(c, text, size, weight);
    }

    /// Inline advance of a shaped label, falling back to a fontless estimate.
    static float advance(ThemedControl<?> c, @Nullable TextLayoutResult text, String fallback) {
        return org.glavo.oruto.widgets.SkinDrawing.advance(c, text, fallback);
    }

    /// Draws a shaped label centered on both axes.
    static void centered(Canvas canvas, Rect b, @Nullable TextLayoutResult text, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.centered(canvas, b, text, ink);
    }

    /// Draws a shaped label starting at the requested inline offset.
    static void text(ThemedControl<?> c, Canvas canvas, Rect b, float start, @Nullable TextLayoutResult text, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.text(c, canvas, b, start, text, ink);
    }

    /// Combined inline span of a label and optional icons separated by 6dp gaps.
    static float span(float labelAdvance, @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge) {
        return org.glavo.oruto.widgets.SkinDrawing.span(labelAdvance, leading, trailing, edge, 6f);
    }

    /// Paints a centered command label with RTL-aware leading and trailing vector icons.
    static void content(ThemedControl<?> c, Canvas canvas, Rect box, @Nullable TextLayoutResult label,
                        @Nullable StandardIcon leading, @Nullable StandardIcon trailing, float edge, Color ink) {
        org.glavo.oruto.widgets.SkinDrawing.content(c, canvas, box, label, leading, trailing, edge, 6f, 1.5f, ink);
    }

    /// Paints a standard vector icon with Fluent 2 crisp 1.5dp stroke weight.
    static void paintIcon(Canvas canvas, StandardIcon icon, Rect target, Color ink) {
        VectorIcons.paint(canvas, icon, target, ink, 1.5f);
    }

    /// Returns a rounded rectangle whose corner radius is clamped to half the shorter edge.
    static RoundedRect rounded(Rect b, float radius) {
        return org.glavo.oruto.widgets.SkinDrawing.rounded(b, radius);
    }

    /// Strokes entirely inside {@code b}.
    static void border(Canvas canvas, Rect b, float radius, float width, Color color) {
        org.glavo.oruto.widgets.SkinDrawing.border(canvas, b, radius, width, color);
    }

    /// Paints Fluent 2's 1px top-light gradient elevation border or high-contrast crisp outline.
    static void paintElevationBorder(Canvas canvas, RoundedRect shape, boolean dark, boolean pressed,
                                     boolean accent, boolean highContrast) {
        if (highContrast) {
            Color hc = accent ? Color.argb8(0xFFFFFF00) : Color.WHITE;
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(hc));
            return;
        }
        var box = shape.bounds();
        canvas.strokeRoundedRect(shape, 1f, Fluent2ElevationBorder.controlBorder(box, dark, pressed, accent));
    }

    /// Paints WinUI 3's signature rounded bottom lip transitioning to a crisp 2dp Accent focus bar.
    static void paintBottomAccentStroke(Canvas canvas, Rect bounds, float cornerRadius,
                                        Color restingBottom, Color focusAccent,
                                        boolean focused, boolean invalid, Color negativeColor) {
        if (bounds.isEmpty()) return;
        float barHeight = focused || invalid ? 2f : 1f;
        Color color = invalid ? negativeColor : focused ? focusAccent : restingBottom;
        var outer = rounded(bounds, cornerRadius);
        var bottomBar = new Rect(bounds.x(), bounds.maxY() - barHeight, bounds.width(), barHeight);
        canvas.withClip(outer, clip -> clip.fillRect(bottomBar, Brush.solid(color)));
    }

    /// Paints WinUI 3's signature `3dp × 16dp` rounded vertical Accent selection indicator pill.
    static void paintSelectionPillVertical(Canvas canvas, Rect itemBounds, Color accent, boolean rtl) {
        float h = Math.min(16f, Math.max(6f, itemBounds.height() - 8f));
        float x = rtl ? itemBounds.maxX() - 6f : itemBounds.x() + 3f;
        float y = itemBounds.centerY() - h * 0.5f;
        canvas.fillRoundedRect(RoundedRect.of(x, y, 3f, h, 1.5f), Brush.solid(accent));
    }

    /// Paints WinUI 3's signature `3dp` tall centered rounded Accent indicator bar beneath an active tab.
    static void paintSelectionPillHorizontal(Canvas canvas, Rect tabBounds, Color accent) {
        float w = Math.max(8f, Math.min(tabBounds.width() - 12f, tabBounds.width() * 0.65f));
        float x = tabBounds.centerX() - w * 0.5f;
        float y = tabBounds.maxY() - 3f;
        canvas.fillRoundedRect(RoundedRect.of(x, y, w, 3f, 1.5f), Brush.solid(accent));
    }

    /// Maps semantic tones to Fluent 2 palette colors.
    static Color tone(Tone tone, ThemePalette p) {
        return org.glavo.oruto.widgets.SkinDrawing.tone(tone, p);
    }

    /// Picks a high-contrast foreground color for solid tinted fills.
    static Color onSolid(Color fill) {
        return org.glavo.oruto.theme.ThemeContrast.pickOnColor(fill);
    }

    /// Draws the Fluent 2 focus outline for the whole control or a specific sub-part.
    static void focus(ThemedControl<?> c, Canvas canvas, Rect box, float radius, @Nullable PartId part) {
        if (!(part == null ? c.hasPseudoState(PseudoState.FOCUS_VISIBLE)
                : c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE))) {
            return;
        }
        var m = c.theme().metrics();
        var p = c.theme().palette();
        boolean hc = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        c.paintFocusRing(canvas, box, radius, part);
        if (hc) {
            border(canvas, box.inset(m.focusRingWidth() * 0.5f, m.focusRingWidth() * 0.5f),
                    radius, m.focusRingWidth(), p.focusRing());
        }
    }
}
