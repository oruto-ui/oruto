package org.glavo.oruto.theme.spectrum2;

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
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Spectrum 2 single-line text field with crisp rounded border and high-visibility focus outline.
@NotNullByDefault
final class S2TextInputSkin implements ControlSkin<TextInput> {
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
        int mask = c.pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;

        Color borderColor = c.presented(StyleKey.BORDER_COLOR);
        boolean invalid = borderColor.alpha() > 0f && borderColor.equals(p.negative());
        Color textColor = disabled ? p.textDisabled() : p.textPrimary();
        Color placeholderColor = disabled ? p.textDisabled() : p.textSecondary();
        Color caretColor = invalid ? p.negative() : p.accent();

        if (!c.isChromeless()) {
            float r = theme.metrics().radiusSm();
            Color bg = disabled ? p.surfaceSubtle() : p.surface();
            canvas.fillRoundedRect(rounded(box, r), Brush.solid(bg));
            Color edge = disabled ? p.borderSubtle()
                    : invalid ? p.negative()
                    : focused ? p.focusRing()
                    : hovered ? p.borderStrong()
                    : p.border();
            border(canvas, box, r, focused || invalid ? 2f : 1f, edge);
        }
        c.paintTextContent(canvas, box, scale, textColor, placeholderColor, p.selectionFill(), caretColor, p.accent());
    }
}
