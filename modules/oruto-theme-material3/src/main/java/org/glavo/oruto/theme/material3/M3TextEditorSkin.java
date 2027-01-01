package org.glavo.oruto.theme.material3;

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
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.widgets.MultilineEditorControl;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Material Design 3 Outlined skin for multiline editors implementing {@link MultilineEditorControl}.
@NotNullByDefault
final class M3TextEditorSkin implements ControlSkin<Control<?, ?>> {
    /// Animated outline stroke thickness (`1dp` resting, `3dp` focused).
    private final SpringDriver stroke = Material3MotionScheme.springDriver();

    /// Releases the stroke spring on skin replacement.
    @Override
    public void uninstall(Control<?, ?> c) {
        stroke.detach();
    }

    /// Delegates editor layout and IME anchoring to the editor control.
    @Override
    public LayoutMetrics measure(Control<?, ?> c, LayoutContext cx, BoxConstraints limits) {
        if (c instanceof MultilineEditorControl editor) {
            return editor.measureEditorContent(cx, limits);
        }
        return LayoutMetrics.of(0f, 0f);
    }

    /// Checks whether the editor or any ancestor widget is disabled.
    private static boolean isDisabled(Control<?, ?> c) {
        for (@Nullable Widget node = c; node != null; node = node.parent()) {
            if (node.isDisabled()) return true;
        }
        return (c.pseudoStateMask() & PseudoState.DISABLED.mask()) != 0;
    }

    /// Paints the transparent MD3 `4dp` Outlined container around the editor's virtualized body.
    @Override
    public void paint(Control<?, ?> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty() || !(c instanceof MultilineEditorControl editor)) return;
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

        if (editor.isChromeless()) {
            editor.paintEditorContent(canvas, box, scale, caretColor, placeholderColor);
            return;
        }
        float radius = tokens.shapes().extraSmall();
        var outer = rounded(box, radius);
        canvas.withClip(outer, clip -> editor.paintEditorContent(clip, box, scale, caretColor, placeholderColor));

        float strokeW = stroke.animateTo(c, focused ? 3f : 1f, tokens.motion().fastEffects());
        Color edge = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : explicitError ? errorAccent
                : focused ? colors.primary()
                : hovered ? colors.onSurface() : colors.outline();
        border(canvas, box, radius, strokeW, edge);
    }
}
