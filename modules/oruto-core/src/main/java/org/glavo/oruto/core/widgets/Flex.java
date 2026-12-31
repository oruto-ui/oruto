package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.FloatProp;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link FlexWidget}, {@link ColumnWidget}, and {@link RowWidget}.
@NotNullByDefault
public final class Flex extends AbstractWidgetSpec<Flex> {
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
    private Flex(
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
    public static Flex column() {
        return new Flex(WidgetModifiers.EMPTY, FlexDirection.COLUMN, null, null, null, List.of());
    }

    /// Creates a vertical column flex specification containing {@code children}.
    public static Flex column(WidgetSpec... children) {
        return column().children(children);
    }

    /// Creates a vertical column flex specification containing {@code children}.
    public static Flex column(List<? extends WidgetSpec> children) {
        return column().children(children);
    }

    /// Creates a horizontal row flex specification.
    public static Flex row() {
        return new Flex(WidgetModifiers.EMPTY, FlexDirection.ROW, null, null, null, List.of());
    }

    /// Creates a horizontal row flex specification containing {@code children}.
    public static Flex row(WidgetSpec... children) {
        return row().children(children);
    }

    /// Creates a horizontal row flex specification containing {@code children}.
    public static Flex row(List<? extends WidgetSpec> children) {
        return row().children(children);
    }

    /// Creates an inline-axis flex specification respecting writing mode and RTL.
    public static Flex inline() {
        return new Flex(WidgetModifiers.EMPTY, FlexDirection.INLINE, null, null, null, List.of());
    }

    /// Creates an inline-axis flex specification containing {@code children}.
    public static Flex inline(WidgetSpec... children) {
        return inline().children(children);
    }

    /// Creates an inline-axis flex specification containing {@code children}.
    public static Flex inline(List<? extends WidgetSpec> children) {
        return inline().children(children);
    }

    /// Creates a block-axis flex specification respecting writing mode.
    public static Flex block() {
        return new Flex(WidgetModifiers.EMPTY, FlexDirection.BLOCK, null, null, null, List.of());
    }

    /// Creates a block-axis flex specification containing {@code children}.
    public static Flex block(WidgetSpec... children) {
        return block().children(children);
    }

    /// Creates a block-axis flex specification containing {@code children}.
    public static Flex block(List<? extends WidgetSpec> children) {
        return block().children(children);
    }

    /// Wraps {@code child} with a flex-grow factor for inclusion inside a {@link Flex}.
    public static FlexItem grow(float factor, WidgetSpec child) {
        return FlexItem.grow(factor, child);
    }

    @Override
    protected Flex withModifiers(WidgetModifiers next) {
        return new Flex(next, direction, gap, mainAxis, crossAxis, children);
    }

    /// Returns a copy with constant gap between children.
    public Flex gap(float value) {
        return new Flex(modifiers, direction, FloatProp.of(value), mainAxis, crossAxis, children);
    }

    /// Returns a copy binding reactive gap between children.
    public Flex gap(ReadableFloatSignal signal) {
        return new Flex(modifiers, direction, FloatProp.bind(signal), mainAxis, crossAxis, children);
    }

    /// Returns a copy with main-axis alignment.
    public Flex mainAxisAlignment(MainAxisAlignment alignment) {
        return new Flex(modifiers, direction, gap, Objects.requireNonNull(alignment, "alignment"), crossAxis, children);
    }

    /// Returns a copy with cross-axis alignment.
    public Flex crossAxisAlignment(CrossAxisAlignment alignment) {
        return new Flex(modifiers, direction, gap, mainAxis, Objects.requireNonNull(alignment, "alignment"), children);
    }

    /// Returns a copy replacing children in document order.
    public Flex children(WidgetSpec... children) {
        return children(List.of(children));
    }

    /// Returns a copy replacing children from a list snapshot.
    public Flex children(List<? extends WidgetSpec> children) {
        return new Flex(modifiers, direction, gap, mainAxis, crossAxis, List.copyOf(children));
    }

    @Override
    protected Widget createWidget() {
        FlexWidget flex = switch (direction) {
            case COLUMN -> ColumnWidget.create();
            case ROW -> RowWidget.create();
            case INLINE, BLOCK -> FlexWidget.create(direction);
        };
        if (gap != null) gap.apply(flex, flex::gap);
        if (mainAxis != null) flex.mainAxisAlignment(mainAxis);
        if (crossAxis != null) flex.crossAxisAlignment(crossAxis);
        if (!children.isEmpty()) flex.children(children);
        return flex;
    }
}
