package org.glavo.oruto.widgets;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Default lookless theme-driven skin rendering {@code SEPARATED} and {@code CONNECTED} button matrices
/// plus optional key-preview overlay bubbles.
@NotNullByDefault
final class ButtonMatrixSkin extends AbstractButtonMatrixSkin {
    /// Resolves the theme's tile radius.
    @Override protected float cornerRadius(ButtonMatrixWidget c) {
        return c.theme().metrics().radiusMd();
    }

    /// Outlines a connected group.
    @Override protected void paintContainerBorder(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer, float radius) {
        var p = c.theme().palette();
        boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        canvas.strokeRoundedRect(outer, 1f, Brush.solid(contrast ? p.border() : p.borderSubtle()));
    }

    /// Paints a tile and its selection, highlight and focus states.
    @Override protected void paintCell(ButtonMatrixWidget c, Canvas canvas, Rect box, CellState state, float radius) {
        var r = state.bounds();
        boolean separated = c.style() == ButtonMatrixStyle.SEPARATED;
        var p = c.theme().palette();
        var border = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST ? p.border() : p.borderSubtle();
        @Nullable var variant = state.cell().variant();
        Color fill = state.fill(p, separated ? p.surfaceElevated() : p.surfaceSubtle());
        if (!state.disabled() && variant == ControlVariant.NEGATIVE) {
            var neg = p.negative();
            fill = state.pressed() ? Color.of(neg.space(), neg.c0(), neg.c1(), neg.c2(), 0.85f)
                    : state.hovered() ? Color.of(neg.space(), neg.c0(), neg.c1(), neg.c2(), 0.92f) : neg;
        } else if (!state.disabled() && state.checked()
                && variant != ControlVariant.ACCENT && variant != ControlVariant.PRIMARY) {
            fill = state.pressed() ? p.accentActive() : p.accent();
        }
        if (separated) {
            var tile = SkinDrawing.rounded(r, radius);
            canvas.fillRoundedRect(tile, Brush.solid(fill));
            canvas.strokeRoundedRect(tile, state.highlighted() ? 2f : 1f,
                    Brush.solid(state.highlighted() ? p.accent() : border));
        } else {
            canvas.fillRect(r, Brush.solid(fill));
            paintDividers(canvas, box, r, border);
            if (state.highlighted()) SkinDrawing.border(canvas, r, 3f, 2f, p.accent());
        }
        SkinDrawing.content(c, canvas, r, state.shapedLabel(), state.cell().icon(), null, 15f, 5f, 1.5f, state.ink(p));
        c.paintFocusRing(canvas, r, separated ? radius : 2f, state.part());
    }
}
