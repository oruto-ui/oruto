package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartDisplayListCache;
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
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Common geometry, per-cell display lists and preview bubbles for button matrix skins.
@NotNullByDefault
public abstract class AbstractButtonMatrixSkin implements ControlSkin<ButtonMatrixWidget> {
    /// Visible cell state captured when its display list is recorded.
    @NotNullByDefault
    protected record CellState(ButtonMatrixCell cell, PartId part, Rect bounds, @Nullable TextLayoutResult shapedLabel,
                               boolean highlighted, boolean checked, boolean hovered, boolean pressed,
                               boolean focused, boolean disabled) {
        /// Whether the tile is selected or explicitly accented.
        public boolean accented() {
            return checked || cell.variant() == ControlVariant.ACCENT || cell.variant() == ControlVariant.PRIMARY;
        }

        /// Chooses the foreground for palette-based skins.
        public Color ink(ThemePalette p) {
            if (disabled) return p.textDisabled();
            if (cell.variant() == ControlVariant.NEGATIVE) return p.onNegative();
            return accented() ? p.onAccent() : p.textPrimary();
        }

        /// Chooses the background for palette-based skins.
        public Color fill(ThemePalette p, Color resting) {
            if (disabled) return p.surfaceSubtle();
            if (cell.variant() == ControlVariant.NEGATIVE) return pressed || hovered ? p.negativeHover() : p.negative();
            if (accented()) return pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent();
            return pressed ? p.surfaceActive() : hovered ? p.surfaceHover() : resting;
        }
    }

    /// Creates a skin with independent label and part caches.
    protected AbstractButtonMatrixSkin() {}

    /// Cached shaped labels indexed by flat non-hidden entry index.
    private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();
    /// Per-cell immutable DisplayList cache enabling O(1) reuse across unchanged cells.
    final PartDisplayListCache partCache = new PartDisplayListCache();

    /// Releases retained labels and recorded cells.
    @Override
    public void uninstall(ButtonMatrixWidget c) {
        labels.clear();
        partCache.clear();
    }

    /// Extra space per cell beyond its label and icon.
    protected float cellPadding() {
        return 18f;
    }

    /// Height of a unit-weight row.
    protected float rowHeight(ButtonMatrixWidget c) {
        return c.theme().height(c.size());
    }

    /// Shapes visible labels and includes the effective gaps in the preferred size.
    @Override
    public final LayoutMetrics measure(ButtonMatrixWidget c, LayoutContext cx, BoxConstraints limits) {
        labels.clear();
        var mode = c.environment().get(Environment.WRITING_MODE);
        float fontSize = c.theme().fontSize(c.size());
        float minUnitW = 36f;
        for (var entry : c.entries) {
            var cell = entry.cell();
            @Nullable var shaped = cell.label().isEmpty() ? null : c.shapeText(cell.label(), 500, mode, fontSize);
            labels.add(shaped);
            float textW = shaped == null ? 0f : shaped.extent().width();
            float iconW = cell.icon() == null ? 0f : (cell.label().isEmpty() ? 16f : 20f);
            float needed = (textW + iconW + cellPadding()) / Math.max(0.25f, cell.widthWeight());
            minUnitW = Math.max(minUnitW, needed);
        }
        float naturalW = 0f;
        float cGap = c.effColGap();
        for (var row : c.rows()) {
            float wSum = 0f;
            for (var cell : row.cells()) wSum += cell.widthWeight();
            naturalW = Math.max(naturalW, wSum * minUnitW + Math.max(0, row.cells().size() - 1) * cGap);
        }
        float rowH = rowHeight(c);
        float weightSum = 0f;
        for (var row : c.rows()) weightSum += row.heightWeight();
        float naturalH = weightSum * rowH + Math.max(0, c.rows().size() - 1) * c.effRowGap();
        return SkinDrawing.measureBox(c, limits, naturalW, naturalH);
    }

    /// Exposes the same cell bounds used for navigation and pointer tracking.
    @Override
    public final @Unmodifiable List<SubPart> subParts(ButtonMatrixWidget c, Rect bounds) {
        c.layout.updateLayoutSize(bounds.width(), bounds.height());
        var rects = c.layout.computeCellRects(c, bounds);
        var role = switch (c.selectionMode()) {
            case SINGLE -> SemanticRole.RADIO;
            case MULTIPLE, NONE -> SemanticRole.BUTTON;
        };
        var list = new ArrayList<SubPart>(c.entries.size());
        for (int i = 0; i < c.entries.size(); i++) {
            var entry = c.entries.get(i);
            var cell = entry.cell();
            list.add(new SubPart(entry.partId(), rects[i], !cell.disabled(), true,
                    role, cell.resolvedAccessibleName(), null, null, null));
        }
        return List.copyOf(list);
    }

    /// Paints separated tiles or a clipped connected group.
    @Override
    public final void paint(ButtonMatrixWidget c, Canvas canvas, Rect box, float scale) {
        c.layout.updateLayoutSize(box.width(), box.height());
        partCache.prepare(c, box, scale);
        if (box.isEmpty()) return;
        float radius = cornerRadius(c);
        if (c.style() == ButtonMatrixStyle.CONNECTED) {
            var outer = SkinDrawing.rounded(box, radius);
            paintContainerBackground(c, canvas, outer);
            canvas.withClip(outer, clip -> paintCells(c, clip, box, scale, 0f));
            paintContainerBorder(c, canvas, outer, radius);
        } else {
            paintCells(c, canvas, box, scale, radius);
        }
    }

    /// Radius of the connected group or individual separated tiles.
    protected abstract float cornerRadius(ButtonMatrixWidget c);

    /// Paints behind a connected group.
    protected void paintContainerBackground(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer) {
        canvas.fillRoundedRect(outer, Brush.solid(c.theme().palette().surfaceSubtle()));
    }

    /// Outlines the connected group after painting its cells.
    protected abstract void paintContainerBorder(ButtonMatrixWidget c, Canvas canvas, RoundedRect outer, float radius);

    /// Paints one visible cell, including its highlight and focus indication.
    protected abstract void paintCell(ButtonMatrixWidget c, Canvas canvas, Rect box, CellState state, float radius);

    /// Reuses clean part recordings, resolving each changed cell's state only once.
    private void paintCells(ButtonMatrixWidget c, Canvas canvas, Rect box, float scale, float radius) {
        var rects = c.layout.computeCellRects(c, box);
        var checked = c.checkedIds();
        for (int i = 0; i < c.entries.size(); i++) {
            var entry = c.entries.get(i);
            var cell = entry.cell();
            var r = rects[i];
            var part = entry.partId();
            @Nullable var label = i < labels.size() ? labels.get(i) : null;
            canvas.drawDisplayList(partCache.getOrRecord(c, part, r, scale, target -> {
                boolean disabled = c.isEffectivelyDisabled() || cell.disabled();
                var state = new CellState(cell, part, r, label, Objects.equals(cell.id(), c.highlightedId()),
                        checked.contains(cell.id()), !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED),
                        !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED),
                        !disabled && c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE), disabled);
                paintCell(c, target, box, state, radius);
            }));
        }
    }

    /// Draws shared internal dividers without doubling strokes at cell boundaries.
    protected static void paintDividers(Canvas canvas, Rect box, Rect r, Color color) {
        if (r.x() > box.x() + 0.5f) {
            canvas.fillRect(new Rect(r.x(), r.y(), 1f, r.height()), Brush.solid(color));
        }
        if (r.y() > box.y() + 0.5f) {
            canvas.fillRect(new Rect(r.x(), r.y(), r.width(), 1f), Brush.solid(color));
        }
    }

    /// Paints a preview for the pressed cell outside its cached display list.
    protected void paintPreviewBubble(ButtonMatrixWidget c, Canvas canvas, Rect localBounds,
                                      ButtonMatrixCell cell, Rect cellRect) {
        paintDefaultPreview(c, canvas, localBounds, cell, cellRect);
    }

    /// Provides a palette-based fallback for custom skins.
    static void paintDefaultPreview(ButtonMatrixWidget c, Canvas canvas, Rect localBounds,
                                    ButtonMatrixCell cell, Rect cellRect) {
        float popW = Math.max(cellRect.width() + 10f, 44f);
        float popH = Math.max(cellRect.height() + 8f, 40f);
        float popX = Math.clamp(cellRect.centerX() - popW / 2f, localBounds.x(),
                Math.max(localBounds.x(), localBounds.maxX() - popW));
        float popY = Math.max(cellRect.y() - popH - 6f, localBounds.y());
        var bubble = RoundedRect.of(popX, popY, popW, popH, 8f);
        var p = c.theme().palette();
        canvas.drawShadow(bubble, c.theme().metrics().elevationMd());
        canvas.fillRoundedRect(bubble, Brush.solid(p.surfaceElevated()));
        canvas.strokeRoundedRect(bubble, 1f, Brush.solid(p.border()));
        var label = c.shapeText(cell.label(), 600, c.environment().get(Environment.WRITING_MODE),
                c.theme().fontSize(c.size()) * 1.25f);
        if (label != null) {
            var ext = label.extent();
            canvas.drawGlyphRuns(label.glyphRuns(),
                    bubble.bounds().centerX() - ext.width() / 2f,
                    bubble.bounds().centerY() - ext.height() / 2f,
                    Brush.solid(p.textPrimary()));
        } else if (cell.icon() != null) {
            float iconSz = Math.min(20f, Math.min(popW, popH) - 12f);
            VectorIcons.paint(canvas, cell.icon(),
                    new Rect(bubble.bounds().centerX() - iconSz / 2f, bubble.bounds().centerY() - iconSz / 2f,
                            iconSz, iconSz), p.textPrimary(), 1.6f);
        }
    }
}
