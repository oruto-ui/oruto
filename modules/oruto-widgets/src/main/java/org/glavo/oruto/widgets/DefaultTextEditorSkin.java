package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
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
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Default multiline text editor frame matching {@link DefaultTextInputSkin}.
@NotNullByDefault
final class DefaultTextEditorSkin implements ControlSkin<Control<?, ?>> {
    /// Creates a new default multiline editor skin.
    DefaultTextEditorSkin() {}

    /// Delegates measurement to {@link MultilineEditorControl}.
    @Override
    public LayoutMetrics measure(Control<?, ?> c, LayoutContext cx, BoxConstraints limits) {
        if (c instanceof MultilineEditorControl editor) {
            return editor.measureEditorContent(cx, limits);
        }
        return LayoutMetrics.of(0f, 0f);
    }

    /// Paints the optional frame and clipped editor viewport contents.
    @Override
    public void paint(Control<?, ?> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || !(c instanceof MultilineEditorControl editor)) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        int mask = c.pseudoStateMask();
        boolean disabled = SkinDrawing.isEffectivelyDisabled(c) || (mask & PseudoState.DISABLED.mask()) != 0;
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
        canvas.fillRoundedRect(outer, Brush.solid(disabled ? p.surfaceSubtle() : p.surface()));
        canvas.withClip(outer, clip -> editor.paintEditorContent(clip, box, scale, caretColor, placeholderColor));
        Color edge = disabled ? p.borderSubtle()
                : invalid ? p.negative()
                : focused ? p.focusRing()
                : hovered ? p.borderStrong()
                : p.border();
        border(canvas, box, r, focused || invalid ? 2f : 1f, edge);
    }
}
