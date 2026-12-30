package org.glavo.oruto.core.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.text.WritingMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Selects the first ordered candidate whose intrinsic dimensions fit within current constraints,
/// laying out only the winning branch with zero first-frame flicker and zero phantom interaction.
@NotNullByDefault
public final class ViewThatFitsWidget extends ContainerWidget {
    /// Floating-point tolerance avoiding boundary flip jitter.
    private static final float EPSILON = 1e-3f;

    /// Axes checked when testing candidate fit.
    @NotNullByDefault
    public enum FitAxes {
        /// Tests only the current writing mode's inline axis.
        INLINE,
        /// Tests only the current writing mode's block axis.
        BLOCK,
        /// Tests both inline and block axes.
        BOTH
    }

    /// Axes evaluated during candidate selection.
    private final FitAxes axes;
    /// Index of the currently active candidate, or {@code -1} before the first layout pass.
    private int activeIndex = -1;

    /// Creates a container checking {@code axes} across {@code candidates}.
    private ViewThatFitsWidget(FitAxes axes, List<Widget> candidates) {
        this.axes = Objects.requireNonNull(axes, "axes");
        Objects.requireNonNull(candidates, "candidates");
        if (candidates.isEmpty()) {
            throw new IllegalArgumentException("ViewThatFits requires at least one candidate");
        }
        children(candidates.toArray(Widget[]::new));
    }

    /// Creates a container that selects the first candidate fitting both axes.
    public static ViewThatFitsWidget of(Widget... candidates) {
        return of(FitAxes.BOTH, List.of(candidates));
    }

    /// Creates a container that selects the first candidate fitting {@code axes}.
    public static ViewThatFitsWidget of(FitAxes axes, Widget... candidates) {
        return of(axes, List.of(candidates));
    }

    /// Creates a container that selects the first candidate fitting {@code axes}.
    public static ViewThatFitsWidget of(FitAxes axes, List<Widget> candidates) {
        return new ViewThatFitsWidget(axes, candidates);
    }

    /// Returns the index of the active candidate, or {@code -1} before layout.
    public int activeIndex() {
        return activeIndex;
    }

    /// Returns the active candidate widget, or {@code null} before layout.
    public @Nullable Widget activeCandidate() {
        var list = children();
        return activeIndex >= 0 && activeIndex < list.size() ? list.get(activeIndex) : null;
    }

    /// Exposes only the winning candidate to painting, hit-testing, focus, and semantics.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        @Nullable Widget active = activeCandidate();
        return active == null ? List.of() : List.of(active);
    }

    /// Chooses the first fitting candidate purely via intrinsic probes, then lays out only the winner.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        var list = children();
        if (list.isEmpty()) {
            activeIndex = -1;
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        WritingMode mode = cx.writingMode();
        boolean vertical = mode.isVertical();
        float availInline = constraints.maxInline(mode);
        float availBlock = vertical ? constraints.maxWidth() : constraints.maxHeight();
        boolean checkInline = axes != FitAxes.BLOCK && Float.isFinite(availInline);
        boolean checkBlock = axes != FitAxes.INLINE && Float.isFinite(availBlock);

        int chosen = list.size() - 1;
        for (int i = 0; i < list.size() - 1; i++) {
            Widget candidate = list.get(i);
            if (checkInline) {
                float cross = Float.isFinite(availBlock) ? availBlock : Float.POSITIVE_INFINITY;
                float idealInline = cx.intrinsic(candidate, IntrinsicKind.MAX_INLINE, cross);
                if (idealInline > availInline + EPSILON) continue;
            }
            if (checkBlock) {
                float cross = Float.isFinite(availInline) ? availInline : Float.POSITIVE_INFINITY;
                float idealBlock = cx.intrinsic(candidate, IntrinsicKind.MAX_BLOCK, cross);
                if (idealBlock > availBlock + EPSILON) continue;
            }
            chosen = i;
            break;
        }

        if (chosen != activeIndex) {
            activeIndex = chosen;
            markHitGeometryDirty();
        }
        Widget winner = list.get(chosen);
        var metrics = cx.layout(winner, constraints, cx.parentUsesBaseline());
        cx.place(winner, 0, 0);
        return metrics;
    }

    /// Reports minimum size from the smallest fallback and maximum size from the preferred candidate.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        var list = children();
        if (list.isEmpty()) return 0f;
        if (kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MIN_BLOCK) {
            float min = Float.POSITIVE_INFINITY;
            for (var child : list) {
                min = Math.min(min, cx.intrinsic(child));
            }
            return Float.isFinite(min) ? min : 0f;
        }
        return cx.intrinsic(list.getFirst());
    }

    /// Active candidates may export a dynamic baseline.
    @Override
    public boolean exportsDynamicBaseline() {
        return true;
    }
}
