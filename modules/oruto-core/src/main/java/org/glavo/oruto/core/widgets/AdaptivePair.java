package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link AdaptivePairWidget}.
@NotNullByDefault
public final class AdaptivePair extends AbstractWidgetSpec<AdaptivePair> {
    /// Width threshold separating side-by-side and stacked layouts.
    private final float breakpoint;
    /// Leading child spec.
    private final WidgetSpec leading;
    /// Trailing child spec.
    private final WidgetSpec trailing;
    /// Optional gap between children.
    private final @Nullable Float gap;
    /// Optional gap when stacked vertically.
    private final @Nullable Float stackedGap;
    /// Whether to reverse child order when stacked.
    private final boolean reverseWhenStacked;
    /// Optional flex weight for the leading child when side-by-side.
    private final @Nullable Float firstWeight;
    /// Optional flex weight for the trailing child when side-by-side.
    private final @Nullable Float secondWeight;

    /// Full immutable constructor.
    private AdaptivePair(WidgetModifiers modifiers, float breakpoint, WidgetSpec leading, WidgetSpec trailing,
                             @Nullable Float gap, @Nullable Float stackedGap, boolean reverseWhenStacked,
                             @Nullable Float firstWeight, @Nullable Float secondWeight) {
        super(modifiers);
        this.breakpoint = breakpoint;
        this.leading = Objects.requireNonNull(leading, "leading");
        this.trailing = Objects.requireNonNull(trailing, "trailing");
        this.gap = gap;
        this.stackedGap = stackedGap;
        this.reverseWhenStacked = reverseWhenStacked;
        this.firstWeight = firstWeight;
        this.secondWeight = secondWeight;
    }

    /// Creates an adaptive pair breaking at {@code breakpoint}.
    public static AdaptivePair of(float breakpoint, WidgetSpec leading, WidgetSpec trailing) {
        return new AdaptivePair(WidgetModifiers.EMPTY, breakpoint, leading, trailing, null, null, false, null, null);
    }

    @Override
    protected AdaptivePair withModifiers(WidgetModifiers next) {
        return new AdaptivePair(next, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked,
                firstWeight, secondWeight);
    }

    /// Returns a copy with updated breakpoint.
    public AdaptivePair breakpoint(float breakpoint) {
        return new AdaptivePair(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked,
                firstWeight, secondWeight);
    }

    /// Returns a copy with updated gap.
    public AdaptivePair gap(float gap) {
        return new AdaptivePair(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked,
                firstWeight, secondWeight);
    }

    /// Returns a copy with updated stacked gap.
    public AdaptivePair stackedGap(float stackedGap) {
        return new AdaptivePair(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked,
                firstWeight, secondWeight);
    }

    /// Returns a copy controlling reversal when stacked.
    public AdaptivePair reverseWhenStacked(boolean enabled) {
        return new AdaptivePair(modifiers, breakpoint, leading, trailing, gap, stackedGap, enabled,
                firstWeight, secondWeight);
    }

    /// Returns a copy setting relative weights when laid out side-by-side.
    public AdaptivePair weights(float firstWeight, float secondWeight) {
        return new AdaptivePair(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked,
                firstWeight, secondWeight);
    }

    @Override
    protected Widget createWidget() {
        var pair = AdaptivePairWidget.of(breakpoint, leading.materialize(), trailing.materialize());
        if (gap != null) pair.gap(gap);
        if (stackedGap != null) pair.stackedGap(stackedGap);
        if (reverseWhenStacked) pair.reverseWhenStacked(true);
        if (firstWeight != null && secondWeight != null) pair.weights(firstWeight, secondWeight);
        return pair;
    }
}
