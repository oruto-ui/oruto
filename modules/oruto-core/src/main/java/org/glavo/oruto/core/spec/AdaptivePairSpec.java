package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link AdaptivePair}.
@NotNullByDefault
public final class AdaptivePairSpec extends AbstractWidgetSpec<AdaptivePairSpec> {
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

    /// Full immutable constructor.
    private AdaptivePairSpec(WidgetModifiers modifiers, float breakpoint, WidgetSpec leading, WidgetSpec trailing,
                             @Nullable Float gap, @Nullable Float stackedGap, boolean reverseWhenStacked) {
        super(modifiers);
        this.breakpoint = breakpoint;
        this.leading = Objects.requireNonNull(leading, "leading");
        this.trailing = Objects.requireNonNull(trailing, "trailing");
        this.gap = gap;
        this.stackedGap = stackedGap;
        this.reverseWhenStacked = reverseWhenStacked;
    }

    /// Creates an adaptive pair breaking at {@code breakpoint}.
    public static AdaptivePairSpec of(float breakpoint, WidgetSpec leading, WidgetSpec trailing) {
        return new AdaptivePairSpec(WidgetModifiers.EMPTY, breakpoint, leading, trailing, null, null, false);
    }

    @Override
    protected AdaptivePairSpec withModifiers(WidgetModifiers next) {
        return new AdaptivePairSpec(next, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked);
    }

    /// Returns a copy with updated breakpoint.
    public AdaptivePairSpec breakpoint(float breakpoint) {
        return new AdaptivePairSpec(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked);
    }

    /// Returns a copy with updated gap.
    public AdaptivePairSpec gap(float gap) {
        return new AdaptivePairSpec(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked);
    }

    /// Returns a copy with updated stacked gap.
    public AdaptivePairSpec stackedGap(float stackedGap) {
        return new AdaptivePairSpec(modifiers, breakpoint, leading, trailing, gap, stackedGap, reverseWhenStacked);
    }

    /// Returns a copy controlling reversal when stacked.
    public AdaptivePairSpec reverseWhenStacked(boolean enabled) {
        return new AdaptivePairSpec(modifiers, breakpoint, leading, trailing, gap, stackedGap, enabled);
    }

    @Override
    protected Widget createWidget() {
        var pair = AdaptivePair.of(breakpoint, leading.materialize(), trailing.materialize());
        if (gap != null) pair.gap(gap);
        if (stackedGap != null) pair.stackedGap(stackedGap);
        if (reverseWhenStacked) pair.reverseWhenStacked(true);
        return pair;
    }
}
