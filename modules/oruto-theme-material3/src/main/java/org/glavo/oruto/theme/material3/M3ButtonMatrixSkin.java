package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.AbstractButtonMatrixSkin;
import org.glavo.oruto.widgets.SkinDrawing;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 skin for {@link ButtonMatrixWidget} supporting tonal/outlined connected button groups and tiles.
@NotNullByDefault
final class M3ButtonMatrixSkin extends AbstractButtonMatrixSkin {
    /// Provides the extra inline inset of Material tiles.
    @Override protected float cellPadding() {
        return 20f;
    }

    /// Matches other Material buttons at the current density.
    @Override protected float rowHeight(ButtonMatrixWidget c) {
        return height(c.theme(), c.size());
    }

    /// Fills the group with the low-emphasis surface tone.
    @Override protected void paintContainerBackground(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer) {
        canvas.fillRoundedRect(outer, Brush.solid(tokens(c).colors().surfaceContainerLow()));
    }

    /// Resolves the theme's tile radius.
    @Override protected float cornerRadius(ButtonMatrixWidget c) {
        return tokens(c).shapes().medium();
    }

    /// Outlines a connected group.
    @Override protected void paintContainerBorder(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer, float radius) {
        SkinDrawing.border(canvas, outer.bounds(), radius, 1f, tokens(c).colors().outline());
    }

    /// Paints a tile and its selection, highlight and focus states.
    @Override protected void paintCell(ButtonMatrixWidget c, Canvas canvas, Rect box, CellState state, float radius) {
        var r = state.bounds();
        boolean separated = c.style() == ButtonMatrixStyle.SEPARATED;
        var t = tokens(c);
        var colors = t.colors();
        @Nullable var variant = state.cell().variant();
        Color fill;
        Color ink;
        if (state.disabled()) {
            fill = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA);
            ink = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
        } else if (variant == ControlVariant.NEGATIVE) {
            fill = colors.error();
            ink = colors.onError();
        } else if (variant == ControlVariant.ACCENT || variant == ControlVariant.PRIMARY) {
            fill = colors.primary();
            ink = colors.onPrimary();
        } else if (state.checked()) {
            fill = colors.secondaryContainer();
            ink = colors.onSecondaryContainer();
        } else {
            fill = separated ? colors.surfaceContainerHigh() : colors.surfaceContainerLow();
            ink = colors.onSurface();
        }
        float alpha = M3StateLayer.alpha(state.hovered(), state.focused(), state.pressed(), false);
        var tile = SkinDrawing.rounded(r, radius);
        canvas.fillRoundedRect(tile, Brush.solid(fill));
        if (alpha > 0f) canvas.fillRoundedRect(tile, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
        if (!separated) {
            paintDividers(canvas, box, r, colors.outline());
        } else if (variant == ControlVariant.SECONDARY && !state.checked()) {
            SkinDrawing.border(canvas, r, radius, 1f,
                    state.disabled() ? withAlpha(colors.onSurface(), 0.12f) : colors.outlineVariant());
        }
        if (state.highlighted()) SkinDrawing.border(canvas, r, radius, 2f, colors.primary());
        SkinDrawing.content(c, canvas, r, state.shapedLabel(), state.cell().icon(), null, 16f, 6f, 1.8f, ink);
        innerFocusRing(c, canvas, r, radius, state.part(), t);
    }
}
