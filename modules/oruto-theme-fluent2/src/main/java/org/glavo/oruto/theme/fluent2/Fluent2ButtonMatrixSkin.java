package org.glavo.oruto.theme.fluent2;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.AbstractButtonMatrixSkin;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.theme.fluent2.Fluent2Drawing.*;

/// Fluent 2 skin for {@link ButtonMatrixWidget} applying elevation borders to separated tiles and hairlines when connected.
@NotNullByDefault
final class Fluent2ButtonMatrixSkin extends AbstractButtonMatrixSkin {
    /// Resolves the theme's tile radius.
    @Override protected float cornerRadius(ButtonMatrixWidget c) {
        return c.theme().metrics().radiusSm();
    }

    /// Outlines a connected group.
    @Override protected void paintContainerBorder(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer, float radius) {
        var appearance = c.theme().appearance();
        paintElevationBorder(canvas, outer, appearance == ThemeAppearance.DARK, false, false,
                appearance == ThemeAppearance.HIGH_CONTRAST);
    }

    /// Paints a tile and its selection, highlight and focus states.
    @Override protected void paintCell(ButtonMatrixWidget c, Canvas canvas, Rect box, CellState state, float radius) {
        var r = state.bounds();
        boolean separated = c.style() == ButtonMatrixStyle.SEPARATED;
        var p = c.theme().palette();
        var appearance = c.theme().appearance();
        boolean contrast = appearance == ThemeAppearance.HIGH_CONTRAST;
        var fill = state.fill(p, separated ? p.surfaceElevated() : p.surfaceSubtle());
        if (separated) {
            var tile = SkinDrawing.rounded(r, radius);
            canvas.fillRoundedRect(tile, Brush.solid(fill));
            if (state.disabled()) {
                SkinDrawing.border(canvas, r, radius, 1f, p.borderSubtle());
            } else {
                paintElevationBorder(canvas, tile, appearance == ThemeAppearance.DARK,
                        state.pressed(), state.accented(), contrast);
            }
        } else {
            canvas.fillRect(r, Brush.solid(fill));
            paintDividers(canvas, box, r, contrast ? p.border() : p.borderSubtle());
        }
        if (state.highlighted()) SkinDrawing.border(canvas, r, radius, 2f, p.accent());
        SkinDrawing.content(c, canvas, r, state.shapedLabel(), state.cell().icon(), null, 15f, 5f, 1.5f, state.ink(p));
        focus(c, canvas, r, separated ? radius : 2f, state.part());
    }
}
