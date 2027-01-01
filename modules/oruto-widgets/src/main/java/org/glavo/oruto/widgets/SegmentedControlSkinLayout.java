package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Per-skin measurement and projection of segments with selection-independent dividers.
@NotNullByDefault
public abstract class SegmentedControlSkinLayout {
    /// Space reserved around the full group of cells.
    private final float trayInset;
    /// Display labels from the most recent measurement.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();
    /// Natural inline spans from the same measurement.
    private float @Unmodifiable [] naturalSpans = new float[0];

    /// Creates a layout with a uniform outer inset.
    protected SegmentedControlSkinLayout(float trayInset) {
        this.trayInset = trayInset;
    }

    /// Standard recessed tray with optional leading icons.
    @NotNullByDefault
    public static final class Tray extends SegmentedControlSkinLayout {
        /// Combined inline padding of a segment.
        private final float padding;
        /// Font weight used to reserve a stable span.
        private final int selectedWeight;
        /// Font weight for unselected captions.
        private final int regularWeight;

        /// Reserves two logical units around the tray.
        public Tray(float padding, int selectedWeight, int regularWeight) {
            super(2f);
            this.padding = padding;
            this.selectedWeight = selectedWeight;
            this.regularWeight = regularWeight;
        }

        /// Measures every label at the selected weight.
        @Override protected @Nullable TextLayoutResult shape(SegmentedControlWidget<?> c, String title) {
            return SkinDrawing.label(c, title, c.size(), selectedWeight);
        }

        /// Reserves the standard 14-unit icon and six-unit gap.
        @Override protected float span(SegmentOption<?> option, float advance) {
            return SkinDrawing.span(advance, option.icon(), null, 14f, 6f) + padding;
        }

        /// Shapes a second label only when the unselected weight differs.
        @Override protected @Nullable TextLayoutResult display(SegmentedControlWidget<?> c, SegmentOption<?> option,
                                                               @Nullable TextLayoutResult natural) {
            if (selectedWeight == regularWeight || option.iconOnly() || option.value().equals(c.selected())) {
                return natural;
            }
            return SkinDrawing.label(c, option.label(), c.size(), regularWeight);
        }
    }

    /// Shapes a label at its natural weight.
    protected abstract @Nullable TextLayoutResult shape(SegmentedControlWidget<?> c, String title);

    /// Reserves room for icons and theme-specific cell padding.
    protected abstract float span(SegmentOption<?> option, float advance);

    /// Selects the label to paint without affecting cell allocation.
    protected @Nullable TextLayoutResult display(SegmentedControlWidget<?> c, SegmentOption<?> option,
                                                 @Nullable TextLayoutResult natural) {
        return natural;
    }

    /// Returns the caption measured for a segment, or null for icon-only segments and missing fonts.
    public final @Nullable TextLayoutResult caption(int index) {
        return index < captions.size() ? captions.get(index) : null;
    }

    /// Intrinsic probes leave measured captions untouched.
    private float @Unmodifiable [] computeNaturalSpans(SegmentedControlWidget<?> c, boolean retain) {
        var options = c.options();
        float[] spans = new float[options.size()];
        if (retain) captions.clear();
        for (int i = 0; i < options.size(); i++) {
            var option = options.get(i);
            String title = option.iconOnly() ? "" : option.label();
            @Nullable var natural = option.iconOnly() ? null : shape(c, title);
            if (retain) captions.add(display(c, option, natural));
            spans[i] = span(option, SkinDrawing.advance(c, natural, title));
        }
        return spans;
    }

    /// Resolves an intrinsic extent independently of the last layout pass.
    public final float intrinsic(SegmentedControlWidget<?> c, IntrinsicKind kind, float height) {
        return switch (kind) {
            case MIN_INLINE, MAX_INLINE -> SegmentedLayout.naturalInline(
                    computeNaturalSpans(c, false), trayInset, c.sizing(), kind == IntrinsicKind.MIN_INLINE);
            case MIN_BLOCK, MAX_BLOCK -> height;
        };
    }

    /// Measures the complete tray and retains captions for painting.
    public final LayoutMetrics measure(SegmentedControlWidget<?> c, BoxConstraints limits, float height) {
        naturalSpans = computeNaturalSpans(c, true);
        float available = c.isVerticalWriting() ? limits.maxHeight() : limits.maxWidth();
        float extent = SegmentedLayout.preferredSpan(naturalSpans, trayInset, c.sizing(), c.isFullWidth(), available);
        return SkinDrawing.measureBox(c, limits, extent, height);
    }

    /// Returns the physical cell bounds, including when probed before measurement.
    public final Rect @Unmodifiable [] cells(SegmentedControlWidget<?> c, Rect box) {
        var spans = naturalSpans.length == c.options().size() ? naturalSpans : computeNaturalSpans(c, false);
        return SegmentedLayout.cellRects(c, box, trayInset, spans, c.sizing());
    }

    /// Projects one accessible radio option per cell.
    public final @Unmodifiable List<SubPart> subParts(SegmentedControlWidget<?> c, Rect box) {
        var rects = cells(c, box);
        var parts = new ArrayList<SubPart>(rects.length);
        for (int i = 0; i < rects.length; i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), rects[i], !item.disabled(), true,
                    SemanticRole.RADIO, item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }
}
