package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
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
import org.glavo.oruto.scene.SolidBrush;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 Outlined and Filled text field skin wrapping `TextInput`'s exact layout and IME anchors.
@NotNullByDefault
final class M3TextFieldSkin implements ControlSkin<TextInput> {
    /// Delegates natural dimensions to `TextInput`'s core layout engine.
    @Override
    public float intrinsic(TextInput c, IntrinsicKind kind, float crossExtent) {
        return c.intrinsicTextContent(kind, crossExtent);
    }

    /// Delegates measurement to `TextInput` so hit testing and IME anchor coordinates stay exact.
    @Override
    public LayoutMetrics measure(TextInput c, LayoutContext cx, BoxConstraints limits) {
        return c.measureTextContent(cx, limits);
    }

    /// Paints MD3 Outlined (default) or Filled (when explicit background brush is set) field chrome.
    @Override
    public void paint(TextInput c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        int mask = c.pseudoStateMask();
        boolean disabled = (mask & PseudoState.DISABLED.mask()) != 0;
        boolean focused = (mask & PseudoState.FOCUSED.mask()) != 0;
        boolean hovered = (mask & PseudoState.HOVERED.mask()) != 0;

        Color textColor = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onSurface();
        Color placeholderColor = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onSurfaceVariant();
        Color selectionColor = withAlpha(colors.primary(), 0.24f);
        Color caretColor = colors.primary();

        if (!c.isChromeless()) {
            Brush explicitBg = c.presented(StyleKey.BACKGROUND);
            boolean filled = !(explicitBg instanceof SolidBrush sb && sb.color().alpha() == 0f)
                    && !explicitBg.equals(StyleKey.BACKGROUND.defaultValue());
            float r = tokens.shapes().extraSmall();
            Color borderColor = c.presented(StyleKey.BORDER_COLOR);
            boolean explicitError = borderColor.alpha() > 0f && borderColor.equals(colors.error());

            if (filled) {
                var shape = RoundedRect.of(box, new CornerRadii(r, r, 0f, 0f));
                canvas.fillRoundedRect(shape, Brush.solid(disabled
                        ? withAlpha(colors.onSurface(), 0.04f) : colors.surfaceContainerHighest()));
                float indicatorH = focused && !disabled ? 2f : 1f;
                Color indicatorColor = disabled ? withAlpha(colors.onSurface(), 0.38f)
                        : explicitError ? colors.error()
                        : focused ? colors.primary()
                        : hovered ? colors.onSurface() : colors.onSurfaceVariant();
                canvas.fillRect(new Rect(box.x(), box.maxY() - indicatorH, box.width(), indicatorH),
                        Brush.solid(indicatorColor));
            } else {
                var shape = rounded(box, r);
                if (hovered && !disabled && !focused) {
                    canvas.fillRoundedRect(shape, Brush.solid(
                            M3StateLayer.overlayColor(colors.onSurface(), 0.04f)));
                }
                float strokeW = focused && !disabled ? 2f : 1f;
                Color outline = disabled ? withAlpha(colors.onSurface(), 0.12f)
                        : explicitError ? colors.error()
                        : focused ? colors.primary()
                        : hovered ? colors.onSurface() : colors.outline();
                border(canvas, box, r, strokeW, outline);
            }
        }
        c.paintTextContent(canvas, box, scale, textColor, placeholderColor, selectionColor, caretColor, colors.primary());
    }
}
