package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.widgets.KeepAliveController;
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
    /// Optional explicit retention tier for inactive tab panels.
    private final @Nullable BranchRetentionPolicy retentionPolicy;
    /// Optional explicit override controlling state saving for evicted or uncached tab panels.
    private final @Nullable Boolean saveEvictedState;
    /// Optional maximum cached panel count for LRU eviction.
    private final @Nullable Integer maxCached;
    /// Optional predicate deciding whether a tab key may occupy the keep-alive cache.
    private final @Nullable Predicate<? super K> cacheIf;
    /// Optional imperative keep-alive cache controller.
    private final @Nullable KeepAliveController<K> cacheController;
    /// Optional drag-reorder handler receiving (fromIndex, toIndex).
    private final @Nullable BiConsumer<Integer, Integer> onReorder;
    /// Optional keyboard activation mode.
    private final @Nullable TabActivationMode activationMode;
    /// Optional visual tab bar hierarchy style.
    private final @Nullable TabStyle tabStyle;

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
                 @Nullable BranchRetentionPolicy retentionPolicy,
                 @Nullable Boolean saveEvictedState,
                 @Nullable Integer maxCached,
                 @Nullable Predicate<? super K> cacheIf,
                 @Nullable KeepAliveController<K> cacheController,
                 @Nullable BiConsumer<Integer, Integer> onReorder,
                 @Nullable TabActivationMode activationMode,
                 @Nullable TabStyle tabStyle,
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
        this.retentionPolicy = retentionPolicy;
        this.saveEvictedState = saveEvictedState;
        this.maxCached = maxCached;
        this.cacheIf = cacheIf;
        this.cacheController = cacheController;
        this.onReorder = onReorder;
        this.activationMode = activationMode;
        this.tabStyle = tabStyle;
        this.barTestTag = barTestTag;
    }

    /// Creates an uncontrolled tabs spec.
    public static <K> Tabs<K> of(List<TabItem<K>> items, K initial) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.copyOf(items), null,
                Objects.requireNonNull(initial, "initial"), null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled tabs spec.
    public static <K> Tabs<K> controlled(List<TabItem<K>> items, ReadableSignal<K> selected,
                                         Consumer<K> onChange) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.copyOf(items), null, null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled tabs spec whose tab list updates reactively.
    public static <K> Tabs<K> dynamic(ReadableSignal<List<TabItem<K>>> items, ReadableSignal<K> selected,
                                      Consumer<K> onChange) {
        return new Tabs<>(WidgetModifiers.EMPTY, List.of(), Objects.requireNonNull(items, "items"), null,
                Objects.requireNonNull(selected, "selected"), Objects.requireNonNull(onChange, "onChange"),
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    protected Tabs<K> withModifiers(WidgetModifiers next) {
        return new Tabs<>(next, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy attaching a selection change listener.
    public Tabs<K> onChange(Consumer<K> listener) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, Objects.requireNonNull(listener, "listener"),
                onClose, onAdd, scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf,
                cacheController, onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy attaching a tab close request handler.
    public Tabs<K> onClose(@Nullable Consumer<K> handler) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, handler, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy attaching a new-tab action button.
    public Tabs<K> onAdd(@Nullable Runnable action) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, action,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy enabling or disabling natural-width scrolling on the tab bar.
    public Tabs<K> scrollable(boolean enabled) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                enabled, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy configuring whether visited tab panels remain mounted and hibernated when inactive.
    public Tabs<K> keepAlive(boolean enabled) {
        BranchRetentionPolicy nextPolicy = enabled
                ? (retentionPolicy == BranchRetentionPolicy.SAVEABLE ? BranchRetentionPolicy.SAVEABLE : BranchRetentionPolicy.KEEP_ALIVE)
                : BranchRetentionPolicy.DISPOSE;
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, enabled, nextPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy selecting the retention tier for inactive tab panels.
    public Tabs<K> retentionPolicy(BranchRetentionPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, policy != BranchRetentionPolicy.DISPOSE, policy, saveEvictedState, maxCached, cacheIf,
                cacheController, onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy controlling whether evicted or uncached tab panels save and restore snapshots.
    public Tabs<K> saveEvictedState(boolean enabled) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, enabled, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy limiting cached tab panels via LRU eviction and implicitly enabling keep-alive.
    public Tabs<K> maxCached(int maxCached) {
        if (maxCached < 1) {
            throw new IllegalArgumentException("maxCached must be >= 1, got " + maxCached);
        }
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, Boolean.TRUE, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy filtering which tab keys may occupy the keep-alive cache and implicitly enabling keep-alive.
    public Tabs<K> cacheIf(Predicate<? super K> predicate) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, Boolean.TRUE, retentionPolicy, saveEvictedState, maxCached,
                Objects.requireNonNull(predicate, "predicate"), cacheController, onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy binding an optional {@link KeepAliveController} for imperative eviction and inspection.
    public Tabs<K> cacheController(@Nullable KeepAliveController<K> controller) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, controller,
                onReorder, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy enabling drag reordering with callback {@code (fromIndex, toIndex)}.
    public Tabs<K> onReorder(@Nullable BiConsumer<Integer, Integer> handler) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                handler, activationMode, tabStyle, barTestTag);
    }

    /// Returns a copy configuring keyboard activation mode.
    public Tabs<K> activationMode(TabActivationMode mode) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, Objects.requireNonNull(mode, "mode"), tabStyle, barTestTag);
    }

    /// Returns a copy configuring the tab bar visual hierarchy style (defaults to {@link TabStyle#PRIMARY}).
    public Tabs<K> tabStyle(TabStyle style) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, Objects.requireNonNull(style, "style"), barTestTag);
    }

    /// Returns a copy assigning an automation test tag directly to the tab bar.
    public Tabs<K> barTestTag(@Nullable String tag) {
        return new Tabs<>(modifiers, items, dynamicItems, initial, selected, onChange, onClose, onAdd,
                scrollable, keepAlive, retentionPolicy, saveEvictedState, maxCached, cacheIf, cacheController,
                onReorder, activationMode, tabStyle, tag);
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
        if (maxCached != null) widget.maxCached(maxCached);
        if (cacheIf != null) widget.cacheIf(cacheIf);
        if (cacheController != null) widget.cacheController(cacheController);
        if (saveEvictedState != null) widget.saveEvictedState(saveEvictedState);
        // Apply explicit retention policy after maxCached/cacheIf so SAVEABLE and DISPOSE always win.
        if (retentionPolicy != null) widget.retentionPolicy(retentionPolicy);
        else if (keepAlive != null) widget.keepAlive(keepAlive);
        if (onReorder != null) widget.onReorder(onReorder);
        if (activationMode != null) widget.activationMode(activationMode);
        if (tabStyle != null) widget.tabStyle(tabStyle);
        if (barTestTag != null) widget.bar().testTag(barTestTag);
        return widget;
    }
}
