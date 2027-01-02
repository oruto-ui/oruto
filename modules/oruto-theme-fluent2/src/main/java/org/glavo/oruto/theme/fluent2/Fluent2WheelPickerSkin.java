package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.WheelPickerWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.paintElevationBorder;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// WinUI 3 Fluent 2 skin for {@link WheelPickerWidget} featuring a subtle rounded highlight band,
/// elevation border, and Fluent typography scale.
@NotNullByDefault
final class Fluent2WheelPickerSkin<T> implements ControlSkin<WheelPickerWidget<T>> {
    @Override
    public LayoutMetrics measure(WheelPickerWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        var strong = Fluent2TypeScale.BODY_STRONG;
        return c.measurePreferred(limits, strong.fontSize(), Math.round(strong.fontWeight()));
    }

    @Override
    public void paint(WheelPickerWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        float itemH = c.effectiveItemHeight();
        float r = theme.metrics().radiusSm();

        if (c.showSelectionBand()) {
            var band = new Rect(box.x() + 2f, box.centerY() - itemH * 0.5f,
                    Math.max(0f, box.width() - 4f), itemH);
            var shape = rounded(band, r);
            Color fill = disabled ? p.surfaceSubtle() : p.surfaceHover();
            canvas.fillRoundedRect(shape, Brush.solid(fill));
            if (disabled) {
                canvas.strokeRoundedRect(shape, 1f, Brush.solid(p.borderSubtle()));
            } else {
                paintElevationBorder(canvas, shape, dark, focused, false, hc);
                if (focused) {
                    canvas.strokeRoundedRect(shape, 2f, Brush.solid(p.focusRing()));
                }
            }
        }

        Color centerInk = disabled ? p.textDisabled() : p.textPrimary();
        Color outerInk = disabled ? p.textDisabled() : p.textSecondary();
        var strong = Fluent2TypeScale.BODY_STRONG;
        var body = Fluent2TypeScale.BODY;
        c.paintRows(canvas, box, centerInk, outerInk,
                strong.fontSize(), body.fontSize(),
                Math.round(strong.fontWeight()), Math.round(body.fontWeight()));

        if (focused && !c.showSelectionBand()) {
            c.paintFocusRing(canvas, box, r, null);
        }
    }
}
