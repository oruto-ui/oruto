package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.TimePickerWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.paintBottomAccentStroke;
import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.paintElevationBorder;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// WinUI 3 Fluent 2 skin for {@link TimePickerWidget.Trigger} featuring elevation border and bottom Accent stroke.
@NotNullByDefault
final class Fluent2TimePickerSkin implements ControlSkin<TimePickerWidget.Trigger> {
    @Override
    public LayoutMetrics measure(TimePickerWidget.Trigger c, LayoutContext cx, BoxConstraints limits) {
        var theme = Theme.from(c.environment());
        float h = theme.height(c.size());
        String text = c.displayText();
        var shaped = c.shapeControlText(text, Fluent2TypeScale.BODY.fontSize(), 400f,
                Fluent2TypeScale.BODY.lineHeightRatio(), 0f);
        float textW = shaped == null ? text.length() * 8f : shaped.extent().width();
        var size = limits.constrain(new Size(Math.max(120f, textW + 46f), h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(TimePickerWidget.Trigger c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = c.isEffectivelyDisabled();
        boolean hovered = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
        boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
        boolean active = !disabled && c.isOpen();
        boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float r = theme.metrics().radiusSm();
        var shape = rounded(box, r);

        Color bg = disabled ? p.surfaceSubtle()
                : active ? p.surfaceActive()
                : hovered ? p.surfaceHover()
                : p.surface();
        canvas.fillRoundedRect(shape, Brush.solid(bg));
        if (disabled) {
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(p.borderSubtle()));
        } else {
            paintElevationBorder(canvas, shape, dark, active, false, hc);
            paintBottomAccentStroke(canvas, box, r,
                    p.borderStrong(), p.accent(), focused || active, c.isInvalid(), p.negative());
        }

        Color ink = disabled ? p.textDisabled() : p.textPrimary();
        String caption = c.displayText();
        var shaped = c.shapeControlText(caption, Fluent2TypeScale.BODY.fontSize(), 400f,
                Fluent2TypeScale.BODY.lineHeightRatio(), 0f);
        if (shaped != null) {
            float tx = rtl ? box.maxX() - 12f - shaped.extent().width() : box.x() + 12f;
            canvas.drawGlyphRuns(shaped.glyphRuns(), tx,
                    box.centerY() - shaped.extent().height() * 0.5f, Brush.solid(ink));
        }
        float ix = rtl ? box.x() + 10f : box.maxX() - 24f;
        VectorIcons.paint(canvas, StandardIcon.CLOCK,
                new Rect(ix, box.centerY() - 7f, 14f, 14f),
                disabled ? p.textDisabled() : p.textSecondary(), 1.4f);
        if (focused) {
            canvas.strokeRoundedRect(rounded(box.inset(1f, 1f), r), 2f, Brush.solid(p.focusRing()));
        }
    }
}
