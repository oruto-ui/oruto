package org.glavo.oruto.theme.material3;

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
import org.glavo.oruto.widgets.TimePickerWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Material Design 3 outlined trigger skin for {@link TimePickerWidget.Trigger}.
@NotNullByDefault
final class M3TimePickerTriggerSkin implements ControlSkin<TimePickerWidget.Trigger> {
    @Override
    public LayoutMetrics measure(TimePickerWidget.Trigger c, LayoutContext cx, BoxConstraints limits) {
        var theme = Theme.from(c.environment());
        float h = Material3Theme.controlHeight(theme, c.size());
        String text = c.displayText();
        var shaped = c.shapeControlText(text, theme.metrics().fontMd(), 400f, 1.25f, 0f);
        float textW = shaped == null ? text.length() * 8f : shaped.extent().width();
        var size = limits.constrain(new Size(Math.max(124f, textW + 48f), h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(TimePickerWidget.Trigger c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        var scheme = Material3Tokens.from(c.environment()).colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean focused = !disabled && ((c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0 || c.isOpen());
        boolean hovered = !disabled && (c.pseudoStateMask() & PseudoState.HOVERED.mask()) != 0;
        boolean rtl = c.environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        float r = theme.metrics().fieldRadius();
        var shape = rounded(box, r);

        Color bg = disabled ? p.surfaceSubtle()
                : hovered ? scheme.surfaceContainerHigh()
                : scheme.surfaceContainerLowest();
        canvas.fillRoundedRect(shape, Brush.solid(bg));
        Color edge = c.isInvalid() ? scheme.error()
                : focused ? scheme.primary()
                : disabled ? p.borderSubtle()
                : scheme.outline();
        canvas.strokeRoundedRect(shape, focused ? 2f : 1f, Brush.solid(edge));

        Color ink = disabled ? p.textDisabled() : scheme.onSurface();
        String caption = c.displayText();
        var shaped = c.shapeControlText(caption, theme.metrics().fontMd(), 400f, 1.25f, 0f);
        if (shaped != null) {
            float tx = rtl ? box.maxX() - 14f - shaped.extent().width() : box.x() + 14f;
            canvas.drawGlyphRuns(shaped.glyphRuns(), tx,
                    box.centerY() - shaped.extent().height() * 0.5f, Brush.solid(ink));
        }
        float ix = rtl ? box.x() + 12f : box.maxX() - 26f;
        VectorIcons.paint(canvas, StandardIcon.CLOCK,
                new Rect(ix, box.centerY() - 7f, 14f, 14f),
                disabled ? p.textDisabled() : scheme.onSurfaceVariant(), 1.5f);
    }
}
