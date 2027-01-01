package org.glavo.oruto.theme.spectrum2;

import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SegmentedControlSkinLayout;
import org.glavo.oruto.widgets.SegmentedLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;

/// Recessed tray with an elevated selected segment, proportional/auto sizing, and safe ellipsis truncation.
@NotNullByDefault
final class S2SegmentedControlSkin<T> implements ControlSkin<SegmentedControlWidget<T>> {
    /// Minimum inline padding.
    private static final float MIN_INLINE_PAD = 6f;
    /// Icon edge length.
    private static final float ICON_EDGE = 14f;
    /// Gap between the icon and caption.
    private static final float ICON_GAP = 6f;
    /// Icon stroke width.
    private static final float ICON_STROKE = 1.6f;
    /// Font weight of each caption.
    private static final int LABEL_WEIGHT = 500;
    /// Retains measured labels and stable segment spans.
    private final SegmentedControlSkinLayout layout =
            new SegmentedControlSkinLayout.Tray(18f, LABEL_WEIGHT, LABEL_WEIGHT);
    /// Caches single-line ellipsized labels for narrow cells.
    private final SegmentedLayout.LabelCache labelCache = new SegmentedLayout.LabelCache();

    /// Reports the preferred extent for the requested axis.
    @Override public float intrinsic(SegmentedControlWidget<T> c, IntrinsicKind kind, float crossExtent) {
        return layout.intrinsic(c, kind, c.theme().height(c.size()));
    }

    /// Measures labels and reserves stable cell widths.
    @Override public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        return layout.measure(c, limits, c.theme().height(c.size()));
    }

    /// Uses the same option bounds as painting.
    @Override public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        return layout.subParts(c, box);
    }

    /// Distinguishes the current value from the focused or hovered segment.
    @Override
    public void paint(SegmentedControlWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        canvas.fillRoundedRect(rounded(box, 8), Brush.solid(p.surfaceSubtle()));
        if (contrast) border(canvas, box, 8, 1, p.border());

        var rects = layout.cells(c, box);
        int n = rects.length;
        float fontSize = c.theme().fontSize(c.size());
        for (int i = 0; i < n; i++) {
            var item = c.options().get(i);
            var part = c.part(i);
            var cell = rects[i];
            if (cell.isEmpty()) continue;
            boolean selected = item.value().equals(c.selected());
            boolean disabled = c.isEffectivelyDisabled() || item.disabled();
            var shape = rounded(cell, 6);
            if (selected) {
                canvas.drawShadow(shape, c.theme().metrics().elevationSm());
                canvas.fillRoundedRect(shape, Brush.solid(p.surface()));
                border(canvas, cell, 6, 1, contrast ? p.accent() : p.borderSubtle());
            } else if (!disabled && c.hasPartPseudoState(part, PseudoState.PRESSED)) {
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceActive()));
            } else if (!disabled && c.hasPartPseudoState(part, PseudoState.HOVERED)) {
                canvas.fillRoundedRect(shape, Brush.solid(p.surfaceHover()));
            }
            var ink = disabled ? p.textDisabled() : selected ? p.textPrimary() : p.textSecondary();
            @Nullable var full = layout.caption(i);
            boolean hasIcon = item.icon() != null;
            boolean hasLabel = !item.iconOnly();
            float maxLabelSpan = SegmentedLayout.availableLabelSpan(
                    length(c, cell), MIN_INLINE_PAD, hasIcon, ICON_EDGE, hasLabel ? ICON_GAP : 0f);
            @Nullable var ellipsized = hasLabel
                    ? labelCache.getOrShape(c, n, i, item.label(), full, LABEL_WEIGHT, fontSize, maxLabelSpan)
                    : null;
            SegmentedLayout.paintCellContent(c, canvas, cell, full, ellipsized, MIN_INLINE_PAD,
                    item.icon(), ICON_EDGE, ICON_GAP, ICON_STROKE, ink);
            focus(c, canvas, cell, cell, 6, part);
        }
    }
}
