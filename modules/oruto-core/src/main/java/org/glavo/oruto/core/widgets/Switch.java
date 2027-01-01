package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.saveable.SaveableStateHolder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for keyed {@link SwitchWidget} branching.
@NotNullByDefault
public final class Switch<K> extends AbstractWidgetSpec<Switch<K>> {
    /// Reactive branch selector.
    private final ReadableSignal<K> selector;
    /// Branch builder invoked when the selector changes.
    private final Function<? super K, ? extends WidgetSpec> builder;
    /// Whether visited branches stay mounted and hibernated instead of unmounting.
    private final boolean keepAlive;
    /// Whether selector updates defer branch reconciliation to the next frame.
    private final boolean deferred;
    /// Optional listener notified when deferred selector staleness changes.
    private final @Nullable Consumer<Boolean> onStale;
    /// Maximum number of cached branches retained simultaneously (defaults to unbounded).
    private final int maxCached;
    /// Optional predicate deciding whether a given key may occupy a keep-alive cache slot.
    private final @Nullable Predicate<? super K> cacheIf;
    /// Optional imperative controller bound while the switch is mounted.
    private final @Nullable KeepAliveController<K> cacheController;
    /// Optional explicit retention tier override.
    private final @Nullable BranchRetentionPolicy retentionPolicy;
    /// Optional explicit override controlling state saving for evicted/uncached branches.
    private final @Nullable Boolean saveEvictedState;
    /// Optional external holder surviving remounts of this switch.
    private final @Nullable SaveableStateHolder<K> saveableStateHolder;

    /// Constructs a switch spec.
    private Switch(WidgetModifiers modifiers, ReadableSignal<K> selector,
                   Function<? super K, ? extends WidgetSpec> builder,
                   boolean keepAlive, boolean deferred, @Nullable Consumer<Boolean> onStale,
                   int maxCached, @Nullable Predicate<? super K> cacheIf,
                   @Nullable KeepAliveController<K> cacheController,
                   @Nullable BranchRetentionPolicy retentionPolicy,
                   @Nullable Boolean saveEvictedState,
                   @Nullable SaveableStateHolder<K> saveableStateHolder) {
        super(modifiers);
        this.selector = Objects.requireNonNull(selector, "selector");
        this.builder = Objects.requireNonNull(builder, "builder");
        this.keepAlive = keepAlive;
        this.deferred = deferred;
        this.onStale = onStale;
        this.maxCached = maxCached;
        this.cacheIf = cacheIf;
        this.cacheController = cacheController;
        this.retentionPolicy = retentionPolicy;
        this.saveEvictedState = saveEvictedState;
        this.saveableStateHolder = saveableStateHolder;
    }

    /// Creates a switch spec selecting branches by {@code selector}.
    public static <K> Switch<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, false, false, null,
                Integer.MAX_VALUE, null, null, null, null, null);
    }

    /// Creates a switch spec that keeps visited branches mounted and hibernated when unselected.
    public static <K> Switch<K> keepAlive(ReadableSignal<K> selector,
                                          Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, true, false, null,
                Integer.MAX_VALUE, null, null, BranchRetentionPolicy.KEEP_ALIVE, null, null);
    }

    /// Creates a switch spec whose branch reconciliation yields to urgent work and runs next frame.
    public static <K> Switch<K> deferred(ReadableSignal<K> selector,
                                         Function<? super K, ? extends WidgetSpec> builder) {
        return new Switch<>(WidgetModifiers.EMPTY, selector, builder, false, true, null,
                Integer.MAX_VALUE, null, null, null, null, null);
    }

    /// Returns a copy configuring whether visited branches remain mounted and hibernated.
    public Switch<K> keepAlive(boolean enabled) {
        BranchRetentionPolicy nextPolicy = enabled
                ? (retentionPolicy == BranchRetentionPolicy.SAVEABLE ? BranchRetentionPolicy.SAVEABLE : BranchRetentionPolicy.KEEP_ALIVE)
                : BranchRetentionPolicy.DISPOSE;
        return new Switch<>(modifiers, selector, builder, enabled, deferred, onStale,
                maxCached, cacheIf, cacheController, nextPolicy, saveEvictedState, saveableStateHolder);
    }

    /// Returns a copy selecting the retention tier for inactive branches.
    public Switch<K> retentionPolicy(BranchRetentionPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return new Switch<>(modifiers, selector, builder, policy != BranchRetentionPolicy.DISPOSE,
                deferred, onStale, maxCached, cacheIf, cacheController, policy, saveEvictedState,
                saveableStateHolder);
    }

    /// Returns a copy controlling whether evicted or uncached branches save and restore snapshots.
    public Switch<K> saveEvictedState(boolean enabled) {
        return new Switch<>(modifiers, selector, builder, keepAlive, deferred, onStale,
                maxCached, cacheIf, cacheController, retentionPolicy, enabled, saveableStateHolder);
    }

    /// Returns a copy installing an external {@link SaveableStateHolder}.
    public Switch<K> saveableStateHolder(@Nullable SaveableStateHolder<K> holder) {
        return new Switch<>(modifiers, selector, builder, keepAlive, deferred, onStale,
                maxCached, cacheIf, cacheController, retentionPolicy, saveEvictedState, holder);
    }

    /// Returns a copy limiting cached branches via LRU eviction and implicitly enabling keep-alive.
    public Switch<K> maxCached(int maxCached) {
        if (maxCached < 1) {
            throw new IllegalArgumentException("maxCached must be >= 1, got " + maxCached);
        }
        return new Switch<>(modifiers, selector, builder, true, deferred, onStale,
                maxCached, cacheIf, cacheController, retentionPolicy, saveEvictedState, saveableStateHolder);
    }

    /// Returns a copy filtering which keys may occupy the keep-alive cache and implicitly enabling keep-alive.
    public Switch<K> cacheIf(Predicate<? super K> predicate) {
        return new Switch<>(modifiers, selector, builder, true, deferred, onStale,
                maxCached, Objects.requireNonNull(predicate, "predicate"), cacheController,
                retentionPolicy, saveEvictedState, saveableStateHolder);
    }

    /// Returns a copy binding an optional {@link KeepAliveController} for imperative eviction and inspection.
    public Switch<K> cacheController(@Nullable KeepAliveController<K> controller) {
        return new Switch<>(modifiers, selector, builder, keepAlive, deferred, onStale,
                maxCached, cacheIf, controller, retentionPolicy, saveEvictedState, saveableStateHolder);
    }

    /// Returns a copy configuring whether selector transitions defer branch reconciliation to the next frame.
    public Switch<K> deferred(boolean enabled) {
        return new Switch<>(modifiers, selector, builder, keepAlive, enabled, onStale,
                maxCached, cacheIf, cacheController, retentionPolicy, saveEvictedState, saveableStateHolder);
    }

    /// Returns a copy attaching a listener notified when deferred selector staleness changes.
    public Switch<K> onStale(@Nullable Consumer<Boolean> listener) {
        return new Switch<>(modifiers, selector, builder, keepAlive, deferred, listener,
                maxCached, cacheIf, cacheController, retentionPolicy, saveEvictedState, saveableStateHolder);
    }

    @Override
    protected Switch<K> withModifiers(WidgetModifiers next) {
        return new Switch<>(next, selector, builder, keepAlive, deferred, onStale,
                maxCached, cacheIf, cacheController, retentionPolicy, saveEvictedState, saveableStateHolder);
    }

    @Override
    protected Widget createWidget() {
        SwitchWidget<K> widget = keepAlive
                ? SwitchWidget.keepAlive(selector, builder)
                : SwitchWidget.of(selector, builder);
        if (maxCached != Integer.MAX_VALUE) widget.maxCached(maxCached);
        if (cacheIf != null) widget.cacheIf(cacheIf);
        if (cacheController != null) widget.cacheController(cacheController);
        if (saveEvictedState != null) widget.saveEvictedState(saveEvictedState);
        if (saveableStateHolder != null) widget.saveableStateHolder(saveableStateHolder);
        // Apply explicit retention policy after maxCached/cacheIf so SAVEABLE and DISPOSE always win.
        if (retentionPolicy != null) widget.retentionPolicy(retentionPolicy);
        else if (!keepAlive) widget.keepAlive(false);
        if (deferred) widget.deferred(true);
        if (onStale != null) widget.onStale(onStale);
        return widget;
    }
}
