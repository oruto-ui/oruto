package org.glavo.oruto.theme.spectrum2;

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
import org.glavo.oruto.widgets.MultilineEditorControl;
import org.glavo.oruto.widgets.SkinDrawing;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Spectrum 2 multiline text editor frame matching {@link S2TextInputSkin}.
@NotNullByDefault
final class S2TextEditorSkin implements ControlSkin<Control<?, ?>> {
    @Override
    public LayoutMetrics measure(Control<?, ?> c, LayoutContext cx, BoxConstraints limits) {
        if (c instanceof MultilineEditorControl editor) {
            return editor.measureEditorContent(cx, limits);
        }
        return LayoutMetrics.of(0f, 0f);
    }

    @Override
    public void paint(Control<?, ?> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || !(c instanceof MultilineEditorControl editor)) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean disabled = SkinDrawing.isEffectivelyDisabled(c)
                || (c.pseudoStateMask() & PseudoState.DISABLED.mask()) != 0;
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
