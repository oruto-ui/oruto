package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.material3.internal.M3SpringValue;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 Outlined skin for multiline `TextEditor`.
@NotNullByDefault
final class M3TextEditorSkin implements ControlSkin<TextEditor> {
    /// Animated outline stroke thickness (`1dp` resting, `3dp` focused).
    private final M3SpringValue stroke = new M3SpringValue();

    /// Releases the stroke spring on skin replacement.
    @Override
    public void uninstall(TextEditor c) {
        stroke.detach();
    }

    /// Delegates editor layout and IME anchoring to `TextEditor`.
    @Override
    public LayoutMetrics measure(TextEditor c, LayoutContext cx, BoxConstraints limits) {
        return c.measureEditorContent(cx, limits);
    }

    /// Checks whether the editor or any ancestor widget is disabled.
    private static boolean isDisabled(TextEditor c) {
        for (@Nullable Widget node = c; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        return (c.pseudoStateMask() & PseudoState.DISABLED.mask()) != 0;
    }

    /// Paints the transparent MD3 `4dp` Outlined container around `TextEditor`'s virtualized body.
    @Override
    public void paint(TextEditor c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = isDisabled(c);
        int mask = c.pseudoStateMask();
        boolean focused = !disabled && (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
        Color borderColor = c.presented(StyleKey.BORDER_COLOR);
        boolean explicitError = borderColor.alpha() > 0f && borderColor.equals(colors.error());
        Color errorAccent = hovered ? colors.onErrorContainer() : colors.error();
        Color caretColor = explicitError ? errorAccent : colors.primary();
        Color placeholderColor = disabled
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSurfaceVariant();

        if (c.isChromeless()) {
            c.paintEditorContent(canvas, box, scale, caretColor, placeholderColor);
            return;
        }
        float radius = tokens.shapes().extraSmall();
        var outer = rounded(box, radius);
        canvas.withClip(outer, clip -> c.paintEditorContent(clip, box, scale, caretColor, placeholderColor));

        float strokeW = stroke.animateTo(c, focused ? 3f : 1f, tokens.motion().fastEffects());
        Color edge = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : explicitError ? errorAccent
                : focused ? colors.primary()
                : hovered ? colors.onSurface() : colors.outline();
        border(canvas, box, radius, strokeW, edge);
    }
}
