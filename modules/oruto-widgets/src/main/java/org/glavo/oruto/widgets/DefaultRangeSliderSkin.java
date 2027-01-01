package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemePalette;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.core.control.RangeSlider.LOWER_THUMB;
import static org.glavo.oruto.core.control.RangeSlider.UPPER_THUMB;
import static org.glavo.oruto.widgets.SkinDrawing.border;

/// Default {@link RangeSlider} skin with a rounded track and bordered circular handles.
@NotNullByDefault
final class DefaultRangeSliderSkin implements RangeSliderSkinLayout {
    /// Creates a new default range slider skin.
    DefaultRangeSliderSkin() {}

    /// Paints the track and both handles using the shared hit-test geometry.
    @Override
    public void paint(RangeSlider c, Canvas canvas, Rect area, float scale) {
        if (area.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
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

        paintHandle(c, canvas, LOWER_THUMB, low, p, disabled, theme.metrics().focusRingWidth());
        paintHandle(c, canvas, UPPER_THUMB, high, p, disabled, theme.metrics().focusRingWidth());
    }

    /// Paints one circular handle with hover, press, disabled, and keyboard focus states.
    private static void paintHandle(RangeSlider c, Canvas canvas, PartId part, Rect bounds,
                                    ThemePalette p, boolean disabled, float focusWidth) {
        int mask = c.partPseudoStateMask(part);
        boolean off = disabled || c.isPartDisabled(part) || (mask & PseudoState.DISABLED.mask()) != 0;
        boolean hovered = !off && (mask & PseudoState.HOVERED.mask()) != 0;
        boolean pressed = !off && (mask & PseudoState.PRESSED.mask()) != 0;
        boolean focused = !off && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;

        float radius = bounds.height() * 0.5f;
        canvas.fillCircle(bounds.centerX(), bounds.centerY(), radius, Brush.solid(p.surfaceElevated()));
        float strokeWidth = pressed ? 3f : hovered ? 2.5f : 2f;
        var stroke = off ? p.textDisabled() : pressed ? p.accentActive() : hovered ? p.accentHover() : p.borderStrong();
        border(canvas, bounds, radius, strokeWidth, stroke);
        if (focused) {
            border(canvas, bounds.outset(2f, 2f), radius + 2f, focusWidth, p.focusRing());
        }
    }
}
