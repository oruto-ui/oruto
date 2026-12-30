package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable wrapper attaching {@link FlexItemWidget} factors to a materialized child spec.
@NotNullByDefault
public final class FlexItem implements WidgetSpec {
    /// Wrapped child description.
    private final WidgetSpec child;
    /// Flex growth factor.
    private final float grow;
    /// Flex shrink factor.
    private final float shrink;
    /// Optional cross-axis alignment override.
    private final @Nullable CrossAxisAlignment alignSelf;

    /// Constructs a flex item wrapper.
    private FlexItem(WidgetSpec child, float grow, float shrink, @Nullable CrossAxisAlignment alignSelf) {
        this.child = Objects.requireNonNull(child, "child");
        this.grow = grow;
        this.shrink = shrink;
        this.alignSelf = alignSelf;
    }

    /// Wraps {@code child} with flex-grow factor {@code factor}.
    public static FlexItem grow(float factor, WidgetSpec child) {
        return new FlexItem(child, factor, 0f, null);
    }

    /// Wraps {@code child} with flex-shrink factor {@code factor}.
    public static FlexItem shrink(float factor, WidgetSpec child) {
        return new FlexItem(child, 0f, factor, null);
    }

    /// Wraps {@code child} with an explicit cross-axis alignment override.
    public static FlexItem alignSelf(CrossAxisAlignment alignment, WidgetSpec child) {
        return new FlexItem(child, 0f, 0f, Objects.requireNonNull(alignment, "alignment"));
    }

    /// Returns a copy with updated flex-grow factor.
    public FlexItem grow(float factor) {
        return new FlexItem(child, factor, shrink, alignSelf);
    }

    /// Returns a copy with updated flex-shrink factor.
    public FlexItem shrink(float factor) {
        return new FlexItem(child, grow, factor, alignSelf);
    }

    /// Returns a copy with updated cross-axis alignment override.
    public FlexItem alignSelf(@Nullable CrossAxisAlignment alignment) {
        return new FlexItem(child, grow, shrink, alignment);
    }

    @Override
    public Widget materialize() {
        Widget widget = child.materialize();
        new FlexItemWidget(grow, shrink, alignSelf).applyTo(widget);
        return widget;
    }
}
