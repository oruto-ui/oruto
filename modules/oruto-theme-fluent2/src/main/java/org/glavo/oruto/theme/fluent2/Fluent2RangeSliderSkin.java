package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.RangeSliderSkinLayout;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.core.control.RangeSlider.*;
import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Fluent 2 RangeSlider with `4dp` rounded track and dual concentric Windows 11 thumbs.
@NotNullByDefault
final class Fluent2RangeSliderSkin implements RangeSliderSkinLayout {
    /// Paints the track and both handles using the hit-test geometry.
    @Override
    public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
        if (area.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = SkinDrawing.isEffectivelyDisabled(c);
        var geometry = geometry(c, area);
        var rail = geometry.track();
        var low = geometry.lower();
        var high = geometry.upper();

        canvas.fillRoundedRect(RoundedRect.of(rail, CornerRadii.all(2f)), Brush.solid(p.border()));
        float activeLeft = Math.min(low.centerX(), high.centerX());
        float activeWidth = Math.abs(high.centerX() - low.centerX());
        if (activeWidth > 0f) {
            var activeRect = new Rect(activeLeft, rail.y(), activeWidth, rail.height());
            canvas.fillRoundedRect(RoundedRect.of(activeRect, CornerRadii.all(2f)),
                    Brush.solid(disabled ? p.textDisabled() : p.accent()));
        }

        paintThumb(c, canvas, LOWER_THUMB, low, p, dark, hc, disabled);
        paintThumb(c, canvas, UPPER_THUMB, high, p, dark, hc, disabled);
    }

    private static void paintThumb(RangeSlider c, Canvas canvas, PartId part, Rect bounds,
                                   org.glavo.oruto.theme.ThemePalette p, boolean dark, boolean hc, boolean disabled) {
        int mask = c.partPseudoStateMask(part);
        boolean off = disabled || c.isPartDisabled(part) || (mask & PseudoState.DISABLED.mask()) != 0;
        boolean hovered = !off && (mask & PseudoState.HOVERED.mask()) != 0;
        boolean pressed = !off && (mask & PseudoState.PRESSED.mask()) != 0;
        boolean focused = !off && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;

        var shape = rounded(bounds, bounds.height() * 0.5f);
        canvas.fillCircle(bounds.centerX(), bounds.centerY(), 9f, Brush.solid(p.surfaceElevated()));
        paintElevationBorder(canvas, shape, dark, pressed, false, hc);
        float innerR = pressed ? 4f : hovered ? 6f : 5f;
        canvas.fillCircle(bounds.centerX(), bounds.centerY(), innerR,
                Brush.solid(off ? p.textDisabled() : p.accent()));
        if (focused) {
            border(canvas, bounds, 9f, 2f, p.focusRing());
        }
    }
}
