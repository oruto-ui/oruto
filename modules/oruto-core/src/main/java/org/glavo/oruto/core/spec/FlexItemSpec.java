package org.glavo.oruto.core.spec;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable wrapper attaching {@link FlexItem} factors to a materialized child spec.
@NotNullByDefault
public final class FlexItemSpec implements WidgetSpec {
    /// Wrapped child description.
    private final WidgetSpec child;
    /// Flex growth factor.
    private final float grow;
    /// Flex shrink factor.
    private final float shrink;
    /// Optional cross-axis alignment override.
    private final @Nullable CrossAxisAlignment alignSelf;

    /// Constructs a flex item wrapper.
    private FlexItemSpec(WidgetSpec child, float grow, float shrink, @Nullable CrossAxisAlignment alignSelf) {
        this.child = Objects.requireNonNull(child, "child");
        this.grow = grow;
        this.shrink = shrink;
        this.alignSelf = alignSelf;
    }

    /// Wraps {@code child} with flex-grow factor {@code factor}.
    public static FlexItemSpec grow(float factor, WidgetSpec child) {
        return new FlexItemSpec(child, factor, 0f, null);
    }

    /// Wraps {@code child} with flex-shrink factor {@code factor}.
    public static FlexItemSpec shrink(float factor, WidgetSpec child) {
        return new FlexItemSpec(child, 0f, factor, null);
    }

    /// Wraps {@code child} with an explicit cross-axis alignment override.
    public static FlexItemSpec alignSelf(CrossAxisAlignment alignment, WidgetSpec child) {
        return new FlexItemSpec(child, 0f, 0f, Objects.requireNonNull(alignment, "alignment"));
    }

    /// Returns a copy with updated flex-grow factor.
    public FlexItemSpec grow(float factor) {
        return new FlexItemSpec(child, factor, shrink, alignSelf);
    }

    /// Returns a copy with updated flex-shrink factor.
    public FlexItemSpec shrink(float factor) {
        return new FlexItemSpec(child, grow, factor, alignSelf);
    }

    /// Returns a copy with updated cross-axis alignment override.
    public FlexItemSpec alignSelf(@Nullable CrossAxisAlignment alignment) {
        return new FlexItemSpec(child, grow, shrink, alignment);
    }

    @Override
    public Widget materialize() {
        Widget widget = child.materialize();
        new FlexItem(grow, shrink, alignSelf).applyTo(widget);
        return widget;
    }
}
