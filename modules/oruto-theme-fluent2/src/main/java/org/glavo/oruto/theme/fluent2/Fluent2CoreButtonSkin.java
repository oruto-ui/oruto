package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.SolidBrush;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;

/// Fluent 2 `4dp` chrome for core-level {@link Button} controls with elevation border.
@NotNullByDefault
final class Fluent2CoreButtonSkin implements ControlSkin<Button> {
    /// Cached label layout from the latest measure pass.
    private @Nullable TextLayoutResult caption;

    @Override
    public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
        var theme = Theme.from(c.environment());
        caption = c.label().isEmpty() ? null
                : c.shapeControlText(c.label(), theme.fontSize(ControlSize.M), 500f, 1.35f, 0f);
        float textW = caption == null ? c.label().length() * 7f : caption.extent().width();
        float h = theme.height(ControlSize.M);
        float w = Math.max(h, textW + theme.padding(ControlSize.M) * 2f);
        var size = limits.constrain(new Size(w, h));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public void paint(Button c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var theme = Theme.from(c.environment());
        var p = theme.palette();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        boolean hc = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
        int mask = c.pseudoStateMask();
        boolean disabled = SkinDrawing.isEffectivelyDisabled(c);
        boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
        boolean hovered = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
        boolean focused = !disabled && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0;

        CornerRadii explicitRadii = c.presented(StyleKey.CORNER_RADII);
        float r = theme.metrics().radiusSm();
        var shape = RoundedRect.of(box, explicitRadii.isZero() ? CornerRadii.all(r) : explicitRadii);

        Brush bg = c.presented(StyleKey.BACKGROUND);
        boolean hasExplicitBg = !(bg instanceof SolidBrush sb && sb.color().alpha() == 0f);
        Brush fill = disabled ? Brush.solid(p.surfaceSubtle())
                : hasExplicitBg ? bg
                : Brush.solid(pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : p.surface());
        canvas.fillRoundedRect(shape, fill);

        if (!disabled) {
            paintElevationBorder(canvas, shape, dark, pressed, false, hc);
        } else {
            border(canvas, box, r, 1f, p.borderSubtle());
        }

        Color ink = disabled ? p.textDisabled() : p.textPrimary();
        if (caption != null) {
            var shaped = caption;
            canvas.withClip(shape, clip -> clip.drawGlyphRuns(shaped.glyphRuns(),
                    box.centerX() - shaped.extent().width() * 0.5f,
                    box.centerY() - shaped.extent().height() * 0.5f,
                    Brush.solid(ink)));
        }
        if (focused) {
            border(canvas, box, r, theme.metrics().focusRingWidth(), p.focusRing());
        }
    }
}
