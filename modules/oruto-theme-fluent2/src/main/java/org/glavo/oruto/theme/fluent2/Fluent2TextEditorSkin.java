package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.MultilineEditorControl;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;

/// Fluent 2 multiline text editor frame matching {@link Fluent2TextInputSkin} with `2dp` Accent focus bar.
@NotNullByDefault
final class Fluent2TextEditorSkin implements ControlSkin<Control<?, ?>> {
    @Override
    public LayoutMetrics measure(Control<?, ?> c, LayoutContext cx, BoxConstraints limits) {
        if (c instanceof MultilineEditorControl editor) {
            return editor.measureEditorContent(cx, limits);
        }
        return LayoutMetrics.of(0f, 0f);
    }

    private static boolean isDisabled(Control<?, ?> c) {
        for (@Nullable Widget node = c; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        return (c.pseudoStateMask() & PseudoState.DISABLED.mask()) != 0;
    }

    @Override
    public void paint(Control<?, ?> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || !(c instanceof MultilineEditorControl editor)) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        boolean disabled = isDisabled(c);
        int mask = c.pseudoStateMask();
        boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
        Color borderColor = c.presented(StyleKey.BORDER_COLOR);
        boolean invalid = borderColor.alpha() > 0f && borderColor.equals(p.negative());
        Color caretColor = invalid ? p.negative() : p.accent();
        Color placeholderColor = disabled ? p.textDisabled() : p.textSecondary();

        if (editor.isChromeless()) {
            editor.paintEditorContent(canvas, box, scale, caretColor, placeholderColor);
            return;
        }

        float r = theme.metrics().radiusSm();
        var outer = rounded(box, r);
        Color bg = disabled ? p.surfaceSubtle()
                : focused ? p.surfaceElevated()
                : hovered ? p.surfaceHover()
                : p.surface();
        canvas.fillRoundedRect(outer, Brush.solid(bg));
        canvas.withClip(outer, clip -> editor.paintEditorContent(clip, box, scale, caretColor, placeholderColor));
        border(canvas, box, r, 1f, hc ? p.border() : p.borderSubtle());
        Color restingBottom = dark ? Color.argb8(0x8AFFFFFF) : Color.argb8(0x72000000);
        paintBottomAccentStroke(canvas, box, r,
                disabled ? p.borderSubtle() : restingBottom,
                p.accent(), focused, invalid, p.negative());
    }
}
