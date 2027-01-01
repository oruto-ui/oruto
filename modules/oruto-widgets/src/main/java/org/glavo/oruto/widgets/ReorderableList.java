package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.scroll.ScrollAxis;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative specification for {@link ReorderableListWidget}.
///
/// @param <T> item value type
@NotNullByDefault
public final class ReorderableList<T> extends AbstractWidgetSpec<ReorderableList<T>> {
    /// Static item snapshot when uncontrolled.
    private final @Nullable @Unmodifiable List<T> staticItems;
    /// Optional reactive item list source.
    private final @Nullable ReadableSignal<@Unmodifiable List<T>> itemsSignal;
    /// Stable identity extractor per item.
    private final Function<T, Object> keyOf;
    /// Per-item builder receiving item data and {@link ReorderableItemScope}.
    private final BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder;
    /// Reorder commit callback receiving {@code (fromIndex, toIndex)}.
    private final BiConsumer<Integer, Integer> onReorder;
    /// Layout orientation axis.
    private final ScrollAxis axis;
    /// Gap between adjacent items in logical pixels.
    private final float gap;
    /// Whether dragging anywhere on a row initiates reordering.
    private final boolean dragAnywhere;
    /// Viewport edge zone width in logical pixels triggering auto-scroll during drag.
    private final float autoScrollEdgeExtent;

    /// Constructs an immutable reorderable list spec.
    private ReorderableList(WidgetModifiers modifiers,
                            @Nullable @Unmodifiable List<T> staticItems,
                            @Nullable ReadableSignal<@Unmodifiable List<T>> itemsSignal,
                            Function<T, Object> keyOf,
                            BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder,
                            BiConsumer<Integer, Integer> onReorder,
                            ScrollAxis axis, float gap, boolean dragAnywhere,
                            float autoScrollEdgeExtent) {
        super(modifiers);
        this.staticItems = staticItems;
        this.itemsSignal = itemsSignal;
        this.keyOf = Objects.requireNonNull(keyOf, "keyOf");
        this.itemBuilder = Objects.requireNonNull(itemBuilder, "itemBuilder");
        this.onReorder = Objects.requireNonNull(onReorder, "onReorder");
        this.axis = Objects.requireNonNull(axis, "axis");
        this.gap = gap;
        this.dragAnywhere = dragAnywhere;
        this.autoScrollEdgeExtent = autoScrollEdgeExtent;
    }

    /// Creates a reorderable list spec backed by a static list snapshot.
    public static <T> ReorderableList<T> of(List<T> items,
                                            Function<T, Object> keyOf,
                                            BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder,
                                            BiConsumer<Integer, Integer> onReorder) {
        return new ReorderableList<>(WidgetModifiers.EMPTY, List.copyOf(Objects.requireNonNull(items, "items")),
                null, keyOf, itemBuilder, onReorder, ScrollAxis.VERTICAL, 4f, false, 48f);
    }

    /// Creates a reorderable list spec backed by a reactive list signal.
    public static <T> ReorderableList<T> of(ReadableSignal<@Unmodifiable List<T>> items,
                                            Function<T, Object> keyOf,
                                            BiFunction<T, ReorderableItemScope, WidgetSpec> itemBuilder,
                                            BiConsumer<Integer, Integer> onReorder) {
        return new ReorderableList<>(WidgetModifiers.EMPTY, null, Objects.requireNonNull(items, "items"),
                keyOf, itemBuilder, onReorder, ScrollAxis.VERTICAL, 4f, false, 48f);
    }

    /// Sets vertical or horizontal layout direction (default {@link ScrollAxis#VERTICAL}).
    public ReorderableList<T> axis(ScrollAxis value) {
        return new ReorderableList<>(modifiers, staticItems, itemsSignal, keyOf, itemBuilder, onReorder,
                Objects.requireNonNull(value, "value"), gap, dragAnywhere, autoScrollEdgeExtent);
    }

    /// Sets inter-item spacing in logical pixels (default {@code 4f}).
    public ReorderableList<T> gap(float value) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("gap must be finite and >= 0: " + value);
        }
        return new ReorderableList<>(modifiers, staticItems, itemsSignal, keyOf, itemBuilder, onReorder,
                axis, value, dragAnywhere, autoScrollEdgeExtent);
    }

    /// Allows dragging from anywhere on an item row instead of requiring {@link ReorderableItemScope#dragHandle()}.
    public ReorderableList<T> dragAnywhere(boolean value) {
        return new ReorderableList<>(modifiers, staticItems, itemsSignal, keyOf, itemBuilder, onReorder,
                axis, gap, value, autoScrollEdgeExtent);
    }

    /// Sets the edge auto-scroll hot zone extent in logical pixels inside an enclosing scrollable viewport.
    public ReorderableList<T> autoScrollEdgeExtent(float value) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("autoScrollEdgeExtent must be finite and >= 0: " + value);
        }
        return new ReorderableList<>(modifiers, staticItems, itemsSignal, keyOf, itemBuilder, onReorder,
                axis, gap, dragAnywhere, value);
    }

    @Override
    protected ReorderableList<T> withModifiers(WidgetModifiers next) {
        return new ReorderableList<>(next, staticItems, itemsSignal, keyOf, itemBuilder, onReorder,
                axis, gap, dragAnywhere, autoScrollEdgeExtent);
    }

    @Override
    protected Widget createWidget() {
        var widget = itemsSignal != null
                ? ReorderableListWidget.of(itemsSignal, keyOf, itemBuilder, onReorder)
                : ReorderableListWidget.of(Objects.requireNonNull(staticItems), keyOf, itemBuilder, onReorder);
        return widget.axis(axis)
                .gap(gap)
                .dragAnywhere(dragAnywhere)
                .autoScrollEdgeExtent(autoScrollEdgeExtent);
    }
}
