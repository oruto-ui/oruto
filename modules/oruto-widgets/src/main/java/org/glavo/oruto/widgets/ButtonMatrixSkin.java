package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.PartDisplayListCache;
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
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Default lookless theme-driven skin rendering {@code SEPARATED} and {@code CONNECTED} button matrices
/// plus optional key-preview overlay bubbles.
@NotNullByDefault
final class ButtonMatrixSkin implements ControlSkin<ButtonMatrixWidget> {
    /// Cached shaped labels indexed by flat non-hidden entry index.
    private final List<@Nullable TextLayoutResult> labels = new ArrayList<>();
    /// Per-cell immutable DisplayList cache enabling O(1) reuse across unchanged cells.
    final PartDisplayListCache partCache = new PartDisplayListCache();

    @Override
    public void uninstall(ButtonMatrixWidget c) {
        partCache.clear();
    }

    @Override
    public LayoutMetrics measure(ButtonMatrixWidget c, LayoutContext cx, BoxConstraints limits) {
        labels.clear();
        var mode = c.environment().get(Environment.WRITING_MODE);
        float fontSize = c.theme().fontSize(c.size());
        float minUnitW = 36f;
        for (var entry : c.entries) {
            var cell = entry.cell();
            @Nullable var shaped = cell.label().isEmpty() ? null : c.shapeMatrixText(cell.label(), 500, mode, fontSize);
            labels.add(shaped);
            float textW = shaped == null ? 0f : shaped.extent().width();
            float iconW = cell.icon() == null ? 0f : (cell.label().isEmpty() ? 16f : 20f);
            float needed = (textW + iconW + 18f) / Math.max(0.25f, cell.widthWeight());
            minUnitW = Math.max(minUnitW, needed);
        }
        float naturalW = 0f;
        float cGap = c.effColGap();
        for (var row : c.rows()) {
            float wSum = 0f;
            for (var cell : row.cells()) wSum += cell.widthWeight();
            naturalW = Math.max(naturalW, wSum * minUnitW + Math.max(0, row.cells().size() - 1) * cGap);
        }
        float rowH = c.theme().height(c.size());
        float weightSum = 0f;
        for (var row : c.rows()) weightSum += row.heightWeight();
        float naturalH = weightSum * rowH + Math.max(0, c.rows().size() - 1) * c.effRowGap();
        var constrained = limits.constrain(new Size(naturalW, naturalH));
        return LayoutMetrics.of(constrained.width(), constrained.height());
    }

    @Override
    public @Unmodifiable List<SubPart> subParts(ButtonMatrixWidget c, Rect bounds) {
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

    @Override
    public void paint(ButtonMatrixWidget c, Canvas canvas, Rect box, float scale) {
        c.layout.updateLayoutSize(box.width(), box.height());
        partCache.prepare(c, box, scale);
        var p = c.theme().palette();
        boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        float radius = c.theme().metrics().radiusMd();
        var rects = c.layout.computeCellRects(c, box);
        var checked = c.checkedIds();
        boolean separated = c.style() == ButtonMatrixStyle.SEPARATED;

        if (!separated) {
            var outer = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
            canvas.fillRoundedRect(outer, Brush.solid(p.surfaceSubtle()));
            canvas.withClip(outer, clip -> paintCells(c, clip, box, rects, checked, p, contrast, 0f, false, scale));
            canvas.strokeRoundedRect(outer, 1f, Brush.solid(contrast ? p.border() : p.borderSubtle()));
        } else {
            paintCells(c, canvas, box, rects, checked, p, contrast, radius, true, scale);
        }
    }

    /// Paints an elevated rounded key-preview bubble above the actively pressed cell.
    static void paintPreviewOverlay(ButtonMatrixWidget c, Canvas canvas, Rect localBounds) {
        @Nullable var activePressed = c.activePressed;
        if (!c.popoverPreview() || activePressed == null || activePressed.cell().disabled()) return;
        var rects = c.layout.computeCellRects(c, localBounds);
        var cellRect = rects[activePressed.flatIndex()];
        var cell = activePressed.cell();
        float popW = Math.max(cellRect.width() + 10f, 44f);
        float popH = Math.max(cellRect.height() + 8f, 40f);
        float popX = Math.clamp(cellRect.centerX() - popW / 2f, localBounds.x(),
                Math.max(localBounds.x(), localBounds.maxX() - popW));
        float popY = Math.max(localBounds.y() - popH - 6f, localBounds.y());
        if (cellRect.y() - popH - 6f >= localBounds.y()) {
            popY = cellRect.y() - popH - 6f;
        }
        var bubble = RoundedRect.of(popX, popY, popW, popH, 8f);
        var p = c.theme().palette();
        canvas.drawShadow(bubble, c.theme().metrics().elevationMd());
        canvas.fillRoundedRect(bubble, Brush.solid(p.surfaceElevated()));
        canvas.strokeRoundedRect(bubble, 1f, Brush.solid(p.border()));
        var label = c.shapeMatrixText(cell.label(), 600, c.environment().get(Environment.WRITING_MODE),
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

    /// Renders each non-hidden cell through the per-part display-list cache.
    private void paintCells(ButtonMatrixWidget c, Canvas canvas, Rect box, Rect[] rects, Set<String> checked,
                            ThemePalette p, boolean contrast, float radius,
                            boolean separated, float scale) {
        var borderColor = contrast ? p.border() : p.borderSubtle();
        for (int i = 0; i < c.entries.size(); i++) {
            var entry = c.entries.get(i);
            var cell = entry.cell();
            var r = rects[i];
            var part = entry.partId();
            @Nullable var shaped = i < labels.size() ? labels.get(i) : null;
            var cellList = partCache.getOrRecord(c, part, r, scale, target -> {
                boolean disabled = c.isEffectivelyDisabled() || cell.disabled();
                boolean isChecked = checked.contains(cell.id());
                boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);
                boolean hovered = !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED);
                @Nullable var variant = cell.variant();

                Color fill;
                Color ink;
                if (disabled) {
                    fill = p.surfaceSubtle();
                    ink = p.textDisabled();
                } else if (variant == ControlVariant.ACCENT || variant == ControlVariant.PRIMARY) {
                    fill = pressed ? p.accentActive() : hovered ? p.accentHover() : p.accent();
                    ink = p.onAccent();
                } else if (variant == ControlVariant.NEGATIVE) {
                    var neg = p.negative();
                    fill = pressed ? Color.of(neg.space(), neg.c0(), neg.c1(), neg.c2(), 0.85f)
                            : hovered ? Color.of(neg.space(), neg.c0(), neg.c1(), neg.c2(), 0.92f) : neg;
                    ink = p.onNegative();
                } else if (isChecked) {
                    fill = pressed ? p.accentActive() : p.accent();
                    ink = p.onAccent();
                } else if (pressed) {
                    fill = p.surfaceActive();
                    ink = p.textPrimary();
                } else if (hovered) {
                    fill = p.surfaceHover();
                    ink = p.textPrimary();
                } else {
                    fill = separated ? p.surfaceElevated() : p.surfaceSubtle();
                    ink = p.textPrimary();
                }

                if (separated) {
                    var tile = RoundedRect.of(r.x(), r.y(), r.width(), r.height(), radius);
                    target.fillRoundedRect(tile, Brush.solid(fill));
                    boolean isHighlighted = cell.id().equals(c.highlightedId());
                    target.strokeRoundedRect(tile, isHighlighted ? 2f : 1f,
                            Brush.solid(isHighlighted ? p.accent() : borderColor));
                } else {
                    target.fillRect(r, Brush.solid(fill));
                    if (r.x() > box.x() + 0.5f) {
                        target.fillRect(new Rect(r.x(), r.y(), 1f, r.height()), Brush.solid(borderColor));
                    }
                    if (r.y() > box.y() + 0.5f) {
                        target.fillRect(new Rect(r.x(), r.y(), r.width(), 1f), Brush.solid(borderColor));
                    }
                    if (cell.id().equals(c.highlightedId())) {
                        target.strokeRoundedRect(RoundedRect.of(r.inset(1f, 1f), CornerRadii.all(2f)), 2f,
                                Brush.solid(p.accent()));
                    }
                }

                float textW = shaped == null ? 0f : shaped.extent().width();
                float iconSize = 15f;
                float iconGap = (cell.icon() != null && shaped != null) ? 5f : 0f;
                float iconTotal = cell.icon() == null ? 0f : iconSize + iconGap;
                float contentW = iconTotal + textW;
                float startX = r.centerX() - contentW / 2f;

                target.withClip(r, clip -> {
                    if (cell.icon() != null) {
                        VectorIcons.paint(clip, cell.icon(),
                                new Rect(startX, r.centerY() - iconSize / 2f, iconSize, iconSize), ink, 1.5f);
                    }
                    if (shaped != null) {
                        clip.drawGlyphRuns(shaped.glyphRuns(), startX + iconTotal,
                                r.centerY() - shaped.extent().height() / 2f, Brush.solid(ink));
                    }
                });
                c.paintMatrixFocusRing(target, r, separated ? radius : 2f, part);
            });
            canvas.drawDisplayList(cellList);
        }
    }
}
