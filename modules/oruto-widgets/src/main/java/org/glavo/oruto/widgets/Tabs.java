package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for {@link TabsWidget}.
@NotNullByDefault
public final class Tabs<K> extends AbstractWidgetSpec<Tabs<K>> {
    /// Immutable tab items snapshot.
    private final @Unmodifiable List<TabItem<K>> items;
    /// Initial selection for uncontrolled tabs.
    private final @Nullable K initial;
    /// Optional external reactive selection signal.
    private final @Nullable ReadableSignal<K> selected;
    /// Optional change listener.
    private final @Nullable Consumer<K> onChange;
    /// Optional tab close request listener.
    private final @Nullable Consumer<K> onClose;
    /// Optional new-tab action handler.
    private final @Nullable Runnable onAdd;
    /// Optional scrollable tab-strip toggle.
    private final @Nullable Boolean scrollable;
    /// Optional keep-alive panel hibernation toggle.
    private final @Nullable Boolean keepAlive;
    /// Optional drag-reorder handler receiving (fromIndex, toIndex).
    private final @Nullable BiConsumer<Integer, Integer> onReorder;
    /// Optional keyboard activation mode.
    private final @Nullable TabActivationMode activationMode;

    /// Optional dynamic tab item source when tabs are added, removed, or reordered at runtime.
    private final @Nullable ReadableSignal<List<TabItem<K>>> dynamicItems;
    /// Optional test tag forwarded directly to the tab bar.
    private final @Nullable String barTestTag;

    /// Constructs a tabs spec.
    private Tabs(WidgetModifiers modifiers, @Unmodifiable List<TabItem<K>> items,
                 @Nullable ReadableSignal<List<TabItem<K>>> dynamicItems,
                 @Nullable K initial, @Nullable ReadableSignal<K> selected,
                 @Nullable Consumer<K> onChange, @Nullable Consumer<K> onClose,
                 @Nullable Runnable onAdd, @Nullable Boolean scrollable,
                 @Nullable Boolean keepAlive,
                 @Nullable BiConsumer<Integer, Integer> onReorder,
                 @Nullable TabActivationMode activationMode,
                 @Nullable String barTestTag) {
        super(modifiers);
        this.items = items;
        this.dynamicItems = dynamicItems;
        this.initial = initial;
        this.selected = selected;
        this.onChange = onChange;
        this.onClose = onClose;
        this.onAdd = onAdd;
        this.scrollable = scrollable;
        this.keepAlive = keepAlive;
        this.onReorder = onReorder;
        this.activationMode = activationMode;
        this.barTestTag = barTestTag;
    }

    /// Creates an uncontrolled tabs spec.
    public static <K> Tabs<K> of(List<TabItem<K>> items, K initial) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.copyOf(items), null,
                Objects.requireNonNull(initial, "initial"), null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled tabs spec.
    public static <K> Tabs<K> controlled(List<TabItem<K>> items, ReadableSignal<K> selected,
                                         Consumer<K> onChange) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.copyOf(items), null, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null);
    }

    /// Creates a controlled tabs spec whose tab list updates reactively.
    public static <K> Tabs<K> dynamic(ReadableSignal<List<TabItem<K>>> items, ReadableSignal<K> selected,
                                      Consumer<K> onChange) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.of(), Objects.requireNonNull(items, "items"), null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null);
    }

    @Override
    protected Tabs<K> withModifiers(WidgetModifiers next) {
        return new Tabs<>(next, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, onReorder, activationMode, barTestTag);
    }

    /// Returns a copy attaching a selection change listener.
    public Tabs<K> onChange(Consumer<K> listener) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, Objects.requireNonNull(listener, "listener"),
                onClose, onAdd, scrollable, keepAlive, onReorder, activationMode, barTestTag);
    }

    /// Returns a copy attaching a tab close request handler.
    public Tabs<K> onClose(@Nullable Consumer<K> handler) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, handler, onAdd,
                scrollable, keepAlive, onReorder, activationMode, barTestTag);
    }

    /// Returns a copy attaching a new-tab action button.
    public Tabs<K> onAdd(@Nullable Runnable action) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, action,
                scrollable, keepAlive, onReorder, activationMode, barTestTag);
    }

    /// Returns a copy enabling or disabling natural-width scrolling on the tab bar.
    public Tabs<K> scrollable(boolean enabled) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                enabled, keepAlive, onReorder, activationMode, barTestTag);
    }

    /// Returns a copy configuring whether visited tab panels remain mounted and hibernated when inactive.
    public Tabs<K> keepAlive(boolean enabled) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, enabled, onReorder, activationMode, barTestTag);
    }

    /// Returns a copy enabling drag reordering with callback {@code (fromIndex, toIndex)}.
    public Tabs<K> onReorder(@Nullable BiConsumer<Integer, Integer> handler) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, handler, activationMode, barTestTag);
    }

    /// Returns a copy configuring keyboard activation mode.
    public Tabs<K> activationMode(TabActivationMode mode) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, onReorder, Objects.requireNonNull(mode, "mode"), barTestTag);
    }

    /// Returns a copy assigning an automation test tag directly to the tab bar.
    public Tabs<K> barTestTag(@Nullable String tag) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, onReorder, activationMode, tag);
    }

    @Override
    protected Widget createWidget() {
        TabsWidget<K> widget = dynamicItems != null
                ? TabsWidget.dynamic(dynamicItems, Objects.requireNonNull(selected), Objects.requireNonNull(onChange))
                : selected != null
                ? TabsWidget.controlled(items, selected, Objects.requireNonNull(onChange))
                : TabsWidget.of(items, Objects.requireNonNull(initial));
        if (selected == null && onChange != null) widget.onChange(onChange);
        if (onClose != null) widget.onClose(onClose);
        if (onAdd != null) widget.onAdd(onAdd);
        if (scrollable != null) widget.scrollable(scrollable);
        if (keepAlive != null) widget.keepAlive(keepAlive);
        if (onReorder != null) widget.onReorder(onReorder);
        if (activationMode != null) widget.activationMode(activationMode);
        if (barTestTag != null) widget.bar().testTag(barTestTag);
        return widget;
    }
}
