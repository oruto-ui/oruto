package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;

/// WinUI 3 Fluent 2 text box with `4dp` corners, subtle resting bottom lip, and `2dp` Accent focus bar.
@NotNullByDefault
final class Fluent2TextInputSkin implements ControlSkin<TextInput> {
    @Override
    public float intrinsic(TextInput c, IntrinsicKind kind, float crossExtent) {
        return c.intrinsicTextContent(kind, crossExtent);
    }

    @Override
    public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
        return c.measureTextContent(cx, limits);
    }

    @Override
    public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        int mask = c.pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;

        Color borderColor = c.presented(StyleKey.BORDER_COLOR);
        boolean invalid = borderColor.alpha() > 0f && borderColor.equals(p.negative());
        Color textColor = disabled ? p.textDisabled() : p.textPrimary();
        Color placeholderColor = disabled ? p.textDisabled() : p.textSecondary();
        Color caretColor = invalid ? p.negative() : p.textPrimary();

        if (!c.isChromeless()) {
            float r = theme.metrics().radiusSm();
            var shape = rounded(box, r);
            Color bg = disabled ? p.surfaceSubtle()
                    : focused ? p.surfaceElevated()
                    : hovered ? p.surfaceHover()
                    : p.surface();
            canvas.fillRoundedRect(shape, Brush.solid(bg));
            Color edge = hc ? p.border() : p.borderSubtle();
            border(canvas, box, r, 1f, edge);

            Color restingBottom = dark ? Color.argb8(0x8AFFFFFF) : Color.argb8(0x72000000);
            paintBottomAccentStroke(canvas, box, r,
                    disabled ? p.borderSubtle() : restingBottom,
                    p.accent(), focused, invalid, p.negative());
        }
        c.paintTextContent(canvas, box, scale, textColor, placeholderColor, p.selectionFill(), caretColor, p.accent());
    }
}
