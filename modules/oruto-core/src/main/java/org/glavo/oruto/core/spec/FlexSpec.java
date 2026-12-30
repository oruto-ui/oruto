package org.glavo.oruto.core.spec;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Row;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link Flex}, {@link Column}, and {@link Row}.
@NotNullByDefault
public final class FlexSpec extends AbstractWidgetSpec<FlexSpec> {
    /// Flex direction.
    private final FlexDirection direction;
    /// Optional gap between children.
    private final @Nullable FloatProp gap;
    /// Main-axis distribution.
    private final @Nullable MainAxisAlignment mainAxis;
    /// Cross-axis alignment.
    private final @Nullable CrossAxisAlignment crossAxis;
    /// Ordered immutable child specifications.
    private final @Unmodifiable List<WidgetSpec> children;

    /// Full immutable constructor.
    private FlexSpec(
            WidgetModifiers modifiers,
            FlexDirection direction,
            @Nullable FloatProp gap,
            @Nullable MainAxisAlignment mainAxis,
            @Nullable CrossAxisAlignment crossAxis,
            @Unmodifiable List<WidgetSpec> children
    ) {
        super(modifiers);
        this.direction = direction;
        this.gap = gap;
        this.mainAxis = mainAxis;
        this.crossAxis = crossAxis;
        this.children = children;
    }

    /// Creates a vertical column flex specification.
    public static FlexSpec column() {
        return new FlexSpec(WidgetModifiers.EMPTY, FlexDirection.COLUMN, null, null, null, List.of());
    }

    /// Creates a horizontal row flex specification.
    public static FlexSpec row() {
        return new FlexSpec(WidgetModifiers.EMPTY, FlexDirection.ROW, null, null, null, List.of());
    }

    /// Creates an inline-axis flex specification respecting writing mode and RTL.
    public static FlexSpec inline() {
        return new FlexSpec(WidgetModifiers.EMPTY, FlexDirection.INLINE, null, null, null, List.of());
    }

    /// Creates a block-axis flex specification respecting writing mode.
    public static FlexSpec block() {
        return new FlexSpec(WidgetModifiers.EMPTY, FlexDirection.BLOCK, null, null, null, List.of());
    }

    @Override
    protected FlexSpec withModifiers(WidgetModifiers next) {
        return new FlexSpec(next, direction, gap, mainAxis, crossAxis, children);
    }

    /// Returns a copy with constant gap between children.
    public FlexSpec gap(float value) {
        return new FlexSpec(modifiers, direction, FloatProp.of(value), mainAxis, crossAxis, children);
    }

    /// Returns a copy binding reactive gap between children.
    public FlexSpec gap(ReadableFloatSignal signal) {
        return new FlexSpec(modifiers, direction, FloatProp.bind(signal), mainAxis, crossAxis, children);
    }

    /// Returns a copy with main-axis alignment.
    public FlexSpec mainAxisAlignment(MainAxisAlignment alignment) {
        return new FlexSpec(modifiers, direction, gap, Objects.requireNonNull(alignment, "alignment"), crossAxis, children);
    }

    /// Returns a copy with cross-axis alignment.
    public FlexSpec crossAxisAlignment(CrossAxisAlignment alignment) {
        return new FlexSpec(modifiers, direction, gap, mainAxis, Objects.requireNonNull(alignment, "alignment"), children);
    }

    /// Returns a copy replacing children in document order.
    public FlexSpec children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public FlexSpec children(List<? extends WidgetSpec> children) {
        return new FlexSpec(modifiers, direction, gap, mainAxis, crossAxis, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        Flex flex = switch (direction) {
            case COLUMN -> Column.create();
            case ROW -> Row.create();
            case INLINE, BLOCK -> Flex.create(direction);
        };
        if (gap != null) gap.apply(flex, flex::gap);
        if (mainAxis != null) flex.mainAxisAlignment(mainAxis);
        if (crossAxis != null) flex.crossAxisAlignment(crossAxis);
        if (!children.isEmpty()) flex.children(children);
        return flex;
    }
}
