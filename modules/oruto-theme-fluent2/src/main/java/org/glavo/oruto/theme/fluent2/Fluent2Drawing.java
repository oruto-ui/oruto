package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.ThemedControl;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Shared logical-axis layout, Fluent 2 elevation borders, bottom focus bars, and pill indicators.
@NotNullByDefault
final class Fluent2Drawing {
    /// Spacing between command icons and labels.
    static final float ICON_GAP = 6f;
    /// Stroke width of command icons.
    static final float ICON_STROKE = 1.5f;

    /// Static drawing helpers only.
    private Fluent2Drawing() {}

    /// Paints a standard vector icon with Fluent 2 crisp 1.5dp stroke weight.
    static void paintIcon(Canvas canvas, StandardIcon icon, Rect target, Color ink) {
        VectorIcons.paint(canvas, icon, target, ink, ICON_STROKE);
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
