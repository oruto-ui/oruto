package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 Expressive segmented list spec backed by {@link M3SegmentedListWidget}.
@NotNullByDefault
public final class M3SegmentedList extends AbstractWidgetSpec<M3SegmentedList> {
    /// Ordered child row specifications.
    private final @Unmodifiable List<WidgetSpec> items;
    /// Vertical transparent gap between adjacent segments in logical dp.
    private final float gap;

    private M3SegmentedList(WidgetModifiers modifiers, @Unmodifiable List<WidgetSpec> items, float gap) {
        super(modifiers);
        this.items = items;
        this.gap = gap;
    }

    /// Creates a segmented list from varargs child specs.
    public static M3SegmentedList of(WidgetSpec... items) {
        return of(List.of(items));
    }

    /// Creates a segmented list from an ordered list of child specs.
    public static M3SegmentedList of(List<? extends WidgetSpec> items) {
        Objects.requireNonNull(items, "items");
        return new M3SegmentedList(WidgetModifiers.EMPTY, List.copyOf(items), M3SegmentedListWidget.DEFAULT_GAP);
    }

    /// Returns a copy overriding the vertical transparent gap between items (default `2dp`).
    public M3SegmentedList gap(float dp) {
        if (!Float.isFinite(dp) || dp < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0: " + dp);
        }
        return new M3SegmentedList(modifiers, items, dp);
    }

    @Override
    protected M3SegmentedList withModifiers(WidgetModifiers next) {
        return new M3SegmentedList(next, items, gap);
    }

    @Override
    protected Widget createWidget() {
        var widgets = items.stream().map(WidgetSpec::materialize).toList();
        return M3SegmentedListWidget.of(widgets).gap(gap);
    }
}
