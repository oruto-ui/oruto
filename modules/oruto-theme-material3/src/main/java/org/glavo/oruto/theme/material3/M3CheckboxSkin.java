package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.theme.Density;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.CheckboxWidget.*;
import static org.glavo.oruto.widgets.SkinDrawing.advance;
import static org.glavo.oruto.widgets.SkinDrawing.measureBox;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 checkbox (`18x18dp` indicator inside a `40x40dp` circular state-layer halo).
@NotNullByDefault
final class M3CheckboxSkin extends M3InteractiveSkin<CheckboxWidget> {
    /// Cached label layout for the latest measure pass.
    private @Nullable TextLayoutResult caption;
    /// Retains the most recent non-empty mark so unchecking from indeterminate does not flash a checkmark.
    private CheckState lastMarked = CheckState.CHECKED;

    /// Reserves the `48dp` (`40dp` compact) touch target and `bodyLarge` inline caption.
    @Override
    public LayoutMetrics measure(CheckboxWidget c, LayoutContext cx, BoxConstraints limits) {
        caption = label(c, c.label(), tokens(c).typography().bodyLarge());
        float target = c.theme().density() == Density.COMPACT ? 40f : 48f;
        return measureBox(c, limits, c.label().isEmpty() ? target : target + 4f + advance(c, caption, c.label()), target);
    }

    /// Paints the circular state halo, `18x18dp` box with part overrides, vector mark, label, and focus ring.
    @Override
    public void paint(CheckboxWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean invalid = !disabled && c.isInvalid();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean pressed = !disabled && c.hasPseudoState(PseudoState.PRESSED);
        boolean unchecked = c.state() == CheckState.UNCHECKED;
        if (!unchecked) lastMarked = c.state();

        float target = c.theme().density() == Density.COMPACT ? 40f : 48f;
        float haloSize = Math.min(40f, thickness(c, box));
        float slotSpan = Math.min(target, thickness(c, box));
        float haloOffset = Math.max(0f, (slotSpan - haloSize) / 2f);
        var halo = slot(c, box, haloOffset, haloSize, haloSize);
        var mark = slot(c, halo, (haloSize - 18f) / 2f, 18f, 18f);
        var shape = c.partShape(BOX, rounded(mark, 2f));

        Color restInk = invalid ? colors.error() : unchecked ? colors.onSurface() : colors.primary();
        Color pressInk = invalid ? colors.error() : unchecked ? colors.primary() : colors.onSurface();
        if (!disabled) feedback.halo(c, canvas, halo, restInk, pressInk, hover, focused, pressed, null);

        float pop = Math.max(0f, feedback.spring("check").animateTo(c, unchecked ? 0f : 1f, tokens.motion().fastSpatial()));
        Color accent = invalid ? colors.error() : colors.primary();
        var fillDefault = pop == 0f ? Color.TRANSPARENT
                : disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : withAlpha(accent, pop);
        canvas.fillRoundedRect(shape, c.partBrush(BOX, fillDefault));
        var strokeDefault = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : invalid ? colors.error()
                : hover || focused || pressed ? colors.onSurface() : colors.onSurfaceVariant();
        c.paintPartBorder(BOX, canvas, shape, unchecked ? 2f : 0f, strokeDefault);

        if (pop > 0f) {
            float inset = 9f - 8f * pop;
            var markInk = c.partInk(CHECKMARK, disabled ? colors.surface()
                    : invalid ? colors.onError() : colors.onPrimary());
            CheckState glyph = unchecked ? lastMarked : c.state();
            if (glyph == CheckState.CHECKED) {
                drawCheckmark(canvas, mark.inset(inset, inset), markInk, 2f);
            } else {
                drawMinus(canvas, mark.inset(inset, inset), markInk, 2f);
            }
        }

        var labelInk = c.partInk(LABEL, disabled
                ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA) : colors.onSurface());
        float textStart = slotSpan + 4f;
        canvas.withClip(box, clip -> text(c, clip, box, textStart, caption, labelInk));
        outerFocusRing(c, canvas, box, halo, haloSize / 2f, null, tokens);
    }
}
