package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.Checkbox.*;

/// Material Design 3 checkbox (`18x18dp` indicator inside a `40x40dp` circular state-layer halo).
@NotNullByDefault
final class M3CheckboxSkin implements ControlSkin<Checkbox> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;

    /// Reserves the `40dp` touch halo and inline caption.
    @Override
    public LayoutMetrics measure(Checkbox c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), ControlSize.M, 400);
        float halo = Math.max(40f, height(c.theme(), ControlSize.M));
        return measureBox(c, limits, c.label().isEmpty() ? halo : halo + 4f + advance(c, caption, c.label()), halo);
    }

    /// Paints the circular state halo, `18x18dp` box with part overrides, vector mark, label, and focus ring.
    @Override
    public void paint(Checkbox c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUSED);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean unchecked = c.state() == CheckState.UNCHECKED;

        float haloSize = Math.min(40f, thickness(c, box));
        var halo = slot(c, box, 0f, haloSize, haloSize);
        var mark = slot(c, halo, (haloSize - 18f) / 2f, 18f, 18f);
        var shape = c.partShape(BOX, rounded(mark, 2f));

        if (!disabled && (hover || focused || pressed)) {
            var haloColor = unchecked ? colors.onSurface() : colors.primary();
            float alpha = M3StateLayer.alpha(hover, focused, pressed, false);
            canvas.fillCircle(halo.centerX(), halo.centerY(), haloSize / 2f,
                    Brush.solid(M3StateLayer.overlayColor(haloColor, alpha)));
        }

        var fillDefault = unchecked ? org.glavo.oruto.base.color.Color.TRANSPARENT
                : disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.primary();
        canvas.fillRoundedRect(shape, c.partBrush(BOX, fillDefault));
        var strokeDefault = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onSurfaceVariant();
        c.paintPartBorder(BOX, canvas, shape, unchecked ? 2f : 0f, strokeDefault);

        if (!unchecked) {
            var markInk = c.partInk(CHECKMARK, disabled ? colors.surface() : colors.onPrimary());
            if (c.state() == CheckState.CHECKED) {
                drawCheckmark(canvas, mark.inset(1f, 1f), markInk, 2.2f);
            } else {
                drawMinus(canvas, mark.inset(1f, 1f), markInk, 2.2f);
            }
        }

        var labelInk = c.partInk(LABEL, disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onSurface());
        float textStart = haloSize + 4f;
        canvas.withClip(box, clip -> text(c, clip, box, textStart, caption, labelInk));
        focusRing(c, canvas, box, halo, haloSize / 2f, null, tokens);
    }
}
