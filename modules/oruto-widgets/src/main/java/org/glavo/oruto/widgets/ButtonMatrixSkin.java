package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.jetbrains.annotations.NotNullByDefault;

/// Default lookless theme-driven skin rendering {@code SEPARATED} and {@code CONNECTED} button matrices
/// plus optional key-preview overlay bubbles.
@NotNullByDefault
final class ButtonMatrixSkin extends AbstractButtonMatrixSkin {
    /// Resolves the theme's tile radius.
    @Override protected float cornerRadius(ButtonMatrixWidget c) {
        return c.theme().metrics().radiusSm();
    }

    /// Outlines a connected group.
    @Override protected void paintContainerBorder(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer, float radius) {
        SkinDrawing.border(canvas, outer.bounds(), radius, 1f, c.theme().palette().border());
    }

    /// Paints a tile and its selection, highlight and focus states.
    @Override protected void paintCell(ButtonMatrixWidget c, Canvas canvas, Rect box, CellState state, float radius) {
        var r = state.bounds();
        boolean separated = c.style() == ButtonMatrixStyle.SEPARATED;
        var p = c.theme().palette();
        var fill = state.fill(p, separated ? p.surface() : p.surfaceSubtle());
        if (separated) {
            canvas.fillRoundedRect(SkinDrawing.rounded(r, radius), Brush.solid(fill));
            SkinDrawing.border(canvas, r, radius, 1f,
                    state.disabled() ? p.borderSubtle() : state.accented() ? fill : p.border());
        } else {
            canvas.fillRect(r, Brush.solid(fill));
            paintDividers(canvas, box, r, p.border());
        }
        if (state.highlighted()) SkinDrawing.border(canvas, r, radius, 2f, p.accent());
        SkinDrawing.content(c, canvas, r, state.shapedLabel(), state.cell().icon(), null, 15f, 5f, 1.6f, state.ink(p));
        DefaultSkinDrawing.focus(c, canvas, box, r, separated ? radius : 2f, state.part());
    }
}
