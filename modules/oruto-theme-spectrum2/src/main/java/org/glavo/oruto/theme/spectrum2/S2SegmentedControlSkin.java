package org.glavo.oruto.theme.spectrum2;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.widgets.SegmentedControlWidget;
import org.glavo.oruto.widgets.SegmentedLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.spectrum2.S2Drawing.*;

/// Recessed tray with an elevated selected segment, proportional/auto sizing, and safe ellipsis truncation.
@NotNullByDefault
final class S2SegmentedControlSkin<T> implements ControlSkin<SegmentedControlWidget<T>> {
    private static final float TRAY_INSET = 2f;
    private static final float NATURAL_PAD = 18f;
    private static final float MIN_INLINE_PAD = 6f;
    private static final float ICON_EDGE = 14f;
    private static final float ICON_GAP = 6f;
    private static final float ICON_STROKE = 1.6f;
    private static final int LABEL_WEIGHT = 500;

    /// Measured labels, including null slots for icon-only segments.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();
    /// Per-option natural spans matching the latest measure pass.
    private float[] naturalSpans = new float[0];
    /// Cache for single-line ellipsized labels when cells shrink below natural width.
    private final SegmentedLayout.LabelCache labelCache = new SegmentedLayout.LabelCache();

    /// Computes natural inline widths without reading or mutating cached measure state.
    private static <T> float[] computeNaturalSpans(SegmentedControlWidget<T> c) {
        var options = c.options();
        float[] spans = new float[options.size()];
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shaped = label(c, title, c.size(), LABEL_WEIGHT);
            spans[i] = span(advance(c, shaped, title), option.icon(), null, ICON_EDGE) + NATURAL_PAD;
        }
        return spans;
    }

    /// Returns cached natural spans when valid, or recomputes them if probed before measure.
    private float[] spansFor(SegmentedControlWidget<T> c) {
        return naturalSpans.length == c.options().size() ? naturalSpans : computeNaturalSpans(c);
    }

    @Override
    public float intrinsic(SegmentedControlWidget<T> c, IntrinsicKind kind, float crossExtent) {
        return switch (kind) {
            case MIN_INLINE, MAX_INLINE -> SegmentedLayout.naturalInline(
                    computeNaturalSpans(c), TRAY_INSET, c.sizing(), kind == IntrinsicKind.MIN_INLINE);
            case MIN_BLOCK, MAX_BLOCK -> c.theme().height(c.size());
        };
    }

    /// Allocates proportional or balanced equal segments matching {@link #intrinsic}.
    @Override
    public LayoutMetrics measure(SegmentedControlWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        var options = c.options();
        float[] spans = new float[options.size()];
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var shape = label(c, title, c.size(), LABEL_WEIGHT);
            captions.add(shape);
            spans[i] = span(advance(c, shape, title), option.icon(), null, ICON_EDGE) + NATURAL_PAD;
        }
        naturalSpans = spans;
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float extent = SegmentedLayout.preferredSpan(spans, TRAY_INSET, c.sizing(), c.isFullWidth(), available);
        return measureBox(c, limits, extent, c.theme().height(c.size()));
    }

    /// Projects the same cells used for painting as independent input targets.
    @Override
    public @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<T> c, Rect box) {
        var rects = SegmentedLayout.cellRects(c, box, TRAY_INSET, spansFor(c), c.sizing());
        var parts = new ArrayList<SubPart>(rects.length);
        for (int i = 0; i < rects.length; i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), rects[i], !item.disabled(), true, SemanticRole.RADIO,
                    item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    /// Distinguishes the current value from the focused or hovered segment.
    @Override
    public void paint(SegmentedControlWidget<T> c, Canvas canvas, Rect box, float scale) {
        if (box.isEmpty()) return;
        var p = c.theme().palette();
        boolean contrast = c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST;
        canvas.fillRoundedRect(rounded(box, 8), Brush.solid(p.surfaceSubtle()));
        if (contrast) border(canvas, box, 8, 1, p.border());

        var rects = SegmentedLayout.cellRects(c, box, TRAY_INSET, spansFor(c), c.sizing());
        int n = Math.min(captions.size(), rects.length);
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
            @Nullable var full = captions.get(i);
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
