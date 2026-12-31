package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ButtonMatrixCell;
import org.glavo.oruto.widgets.ButtonMatrixSelectionMode;
import org.glavo.oruto.widgets.ButtonMatrixStyle;
import org.glavo.oruto.widgets.ButtonMatrixWidget;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 skin for {@link ButtonMatrixWidget} supporting tonal/outlined connected button groups and tiles.
@NotNullByDefault
final class M3ButtonMatrixSkin implements ControlSkin<ButtonMatrixWidget> {
    /// Cached shaped labels for visible non-hidden cells in row-major order.
    private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();

    private static float gap(ButtonMatrixWidget c) {
        return c.style() == ButtonMatrixStyle.CONNECTED ? 0f : ButtonMatrixWidget.DEFAULT_GAP;
    }

    @Override
    public LayoutMetrics measure(ButtonMatrixWidget c, LayoutContext cx, BoxConstraints limits) {
        labels.clear();
        var theme = c.theme();
        var mode = c.environment().get(Environment.WRITING_MODE);
        float fontSize = theme.fontSize(c.size());
        float minUnitW = 36f;
        for (var row : c.rows()) {
            for (var cell : row.cells()) {
                if (cell.hidden()) continue;
                @Nullable var shaped = cell.label().isEmpty() ? null : c.shapeText(cell.label(), 500, mode, fontSize);
                labels.add(shaped);
                float textW = shaped == null ? 0f : shaped.extent().width();
                float iconW = cell.icon() == null ? 0f : (cell.label().isEmpty() ? 16f : 20f);
                minUnitW = Math.max(minUnitW, (textW + iconW + 20f) / Math.max(0.25f, cell.widthWeight()));
            }
        }
        float g = gap(c);
        float naturalW = 0f;
        float rowWeightSum = 0f;
        for (var row : c.rows()) {
            rowWeightSum += row.heightWeight();
            float wSum = 0f;
            for (var cell : row.cells()) wSum += cell.widthWeight();
            naturalW = Math.max(naturalW, wSum * minUnitW + Math.max(0, row.cells().size() - 1) * g);
        }
        float naturalH = rowWeightSum * height(theme, c.size()) + Math.max(0, c.rows().size() - 1) * g;
        return measureBox(c, limits, naturalW, naturalH);
    }

    private List<Rect> computeRects(ButtonMatrixWidget c, Rect bounds) {
        boolean rtl = c.isRtlHorizontal();
        var rows = c.rows();
        float g = gap(c);
        float availH = Math.max(0f, bounds.height() - Math.max(0, rows.size() - 1) * g);
        float rowWeightSum = 0f;
        for (var row : rows) rowWeightSum += row.heightWeight();
        var result = new ArrayList<Rect>();
        float accRow = 0f;
        float prevY = bounds.y();
        for (int r = 0; r < rows.size(); r++) {
            var row = rows.get(r);
            accRow += row.heightWeight();
            float rowY = r == 0 ? bounds.y() : prevY + g;
            float nextY = r == rows.size() - 1
                    ? bounds.maxY() : bounds.y() + Math.round(availH * (accRow / rowWeightSum)) + r * g;
            float rowH = Math.max(0f, nextY - rowY);
            prevY = nextY;

            var cells = row.cells();
            float availW = Math.max(0f, bounds.width() - Math.max(0, cells.size() - 1) * g);
            float colWeightSum = 0f;
            for (var cell : cells) colWeightSum += cell.widthWeight();
            float accCol = 0f;
            float prevEdge = 0f;
            for (int col = 0; col < cells.size(); col++) {
                var cell = cells.get(col);
                accCol += cell.widthWeight();
                float start = col == 0 ? 0f : prevEdge + g;
                float end = col == cells.size() - 1
                        ? bounds.width() : Math.round(availW * (accCol / colWeightSum)) + col * g;
                float w = Math.max(0f, end - start);
                prevEdge = end;
                if (!cell.hidden()) {
                    float x = rtl ? bounds.maxX() - start - w : bounds.x() + start;
                    result.add(new Rect(x, rowY, w, rowH));
                }
            }
        }
        return result;
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(ButtonMatrixWidget c, Rect bounds) {
        var rects = computeRects(c, bounds);
        var role = c.selectionMode() == ButtonMatrixSelectionMode.SINGLE ? SemanticRole.RADIO : SemanticRole.BUTTON;
        var result = new ArrayList<SubPart>(rects.size());
        int idx = 0;
        for (var row : c.rows()) {
            for (var cell : row.cells()) {
                if (cell.hidden()) continue;
                @Nullable PartId part = c.partIdOf(cell.id());
                if (part != null && idx < rects.size()) {
                    result.add(new SubPart(part, rects.get(idx), !cell.disabled(), true,
                            role, cell.resolvedAccessibleName(), null, null, null));
                }
                idx++;
            }
        }
        return List.copyOf(result);
    }

    @Override
    public void paint(ButtonMatrixWidget c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var t = tokens(c);
        var colors = t.colors();
        float radius = t.shapes().medium();
        var rects = computeRects(c, box);
        var checked = c.checkedIds();
        boolean separated = c.style() == ButtonMatrixStyle.SEPARATED;

        var visibleCells = new ArrayList<ButtonMatrixCell>(rects.size());
        for (var row : c.rows()) {
            for (var cell : row.cells()) {
                if (!cell.hidden()) visibleCells.add(cell);
            }
        }

        if (!separated) {
            var outer = rounded(box, radius);
            canvas.fillRoundedRect(outer, Brush.solid(colors.surfaceContainerLow()));
            canvas.withClip(outer, clip -> paintCells(c, clip, box, visibleCells, rects, checked, t, 0f, false));
            border(canvas, box, radius, 1f, colors.outline());
        } else {
            paintCells(c, canvas, box, visibleCells, rects, checked, t, radius, true);
        }
    }

    private void paintCells(ButtonMatrixWidget c, Canvas canvas, Rect box, List<ButtonMatrixCell> cells,
                            List<Rect> rects, java.util.Set<String> checked, Material3Tokens t,
                            float radius, boolean separated) {
        var colors = t.colors();
        for (int i = 0; i < cells.size() && i < rects.size(); i++) {
            var cell = cells.get(i);
            var r = rects.get(i);
            @Nullable var part = c.partIdOf(cell.id());
            if (part == null) continue;
            boolean disabled = c.isEffectivelyDisabled() || cell.disabled();
            boolean isChecked = checked.contains(cell.id());
            int mask = c.partPseudoStateMask(part);
            var variant = cell.variant();

            Color fill;
            Color ink;
            if (disabled) {
                fill = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA);
                ink = withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA);
            } else if (variant == ControlVariant.NEGATIVE) {
                fill = colors.error();
                ink = colors.onError();
            } else if (variant == ControlVariant.ACCENT || variant == ControlVariant.PRIMARY) {
                fill = colors.primary();
                ink = colors.onPrimary();
            } else if (isChecked) {
                fill = colors.secondaryContainer();
                ink = colors.onSecondaryContainer();
            } else {
                fill = separated ? colors.surfaceContainerHigh() : colors.surfaceContainerLow();
                ink = colors.onSurface();
            }

            float overlayAlpha = disabled ? 0f : M3StateLayer.alpha(
                    (mask & PseudoState.HOVERED.mask()) != 0,
                    (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0,
                    (mask & PseudoState.PRESSED.mask()) != 0,
                    false);
            if (separated) {
                var tile = rounded(r, radius);
                canvas.fillRoundedRect(tile, Brush.solid(fill));
                if (overlayAlpha > 0f) {
                    canvas.fillRoundedRect(tile, Brush.solid(M3StateLayer.overlayColor(ink, overlayAlpha)));
                }
                if (variant == ControlVariant.SECONDARY && !isChecked) {
                    border(canvas, r, radius, 1f, disabled ? withAlpha(colors.onSurface(), 0.12f) : colors.outlineVariant());
                }
            } else {
                canvas.fillRect(r, Brush.solid(fill));
                if (overlayAlpha > 0f) {
                    canvas.fillRect(r, Brush.solid(M3StateLayer.overlayColor(ink, overlayAlpha)));
                }
                if (r.x() > box.x() + 0.5f) {
                    canvas.fillRect(new Rect(r.x(), r.y(), 1f, r.height()), Brush.solid(colors.outline()));
                }
                if (r.y() > box.y() + 0.5f) {
                    canvas.fillRect(new Rect(r.x(), r.y(), r.width(), 1f), Brush.solid(colors.outline()));
                }
            }

            @Nullable var shaped = i < labels.size() ? labels.get(i) : null;
            float textW = shaped == null ? 0f : shaped.extent().width();
            float iconSize = 16f;
            float iconGap = (cell.icon() != null && shaped != null) ? 6f : 0f;
            float iconTotal = cell.icon() == null ? 0f : iconSize + iconGap;
            float startX = r.centerX() - (iconTotal + textW) * 0.5f;
            canvas.withClip(r, clip -> {
                if (cell.icon() != null) {
                    VectorIcons.paint(clip, cell.icon(),
                            new Rect(startX, r.centerY() - iconSize * 0.5f, iconSize, iconSize), ink, 1.8f);
                }
                if (shaped != null) {
                    clip.drawGlyphRuns(shaped.glyphRuns(), startX + iconTotal,
                            r.centerY() - shaped.extent().height() * 0.5f, Brush.solid(ink));
                }
            });
            innerFocusRing(c, canvas, r, separated ? radius : 0f, part, t);
        }
    }
}
