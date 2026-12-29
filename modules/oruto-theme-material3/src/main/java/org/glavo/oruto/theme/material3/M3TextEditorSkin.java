package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 Outlined skin for multiline `TextEditor`.
@NotNullByDefault
final class M3TextEditorSkin implements ControlSkin<TextEditor> {
    /// Delegates editor layout and IME anchoring to `TextEditor`.
    @Override
    public LayoutMetrics measure(TextEditor c, LayoutContext cx, BoxConstraints limits) {
        return c.measureEditorContent(cx, limits);
    }

    /// Paints the MD3 `4dp` Outlined container around `TextEditor`'s virtualized body.
    @Override
    public void paint(TextEditor c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        if (c.isChromeless()) {
            c.paintEditorContent(canvas, box, scale);
            return;
        }
        var tokens = tokens(c);
        var colors = tokens.colors();
        int mask = c.pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focused = (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = (mask & PseudoState.HOVERED.mask()) != 0;
        float radius = tokens.shapes().extraSmall();
        var outer = rounded(box, radius);

        canvas.fillRoundedRect(outer, Brush.solid(colors.surfaceContainerLowest()));
        canvas.withClip(outer, clip -> c.paintEditorContent(clip, box, scale));

        float strokeW = focused && !disabled ? 2f : 1f;
        var edge = disabled ? withAlpha(colors.onSurface(), 0.12f)
                : focused ? colors.primary()
                : hovered ? colors.onSurface() : colors.outline();
        border(canvas, box, radius, strokeW, edge);
    }
}
