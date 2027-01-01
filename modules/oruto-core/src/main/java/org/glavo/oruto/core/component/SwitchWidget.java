package org.glavo.oruto.core.component;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.DeferredSignal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.saveable.SaveableStateHolder;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Selects one lazy branch by value equality, optionally keeping visited branches hibernated via {@link ActivityWidget}.
@NotNullByDefault
public final class SwitchWidget<K> extends Widget {
    /// Reactive branch key.
    private final ReadableSignal<K> selector;
    /// Generates only the selected branch.
    private final Function<? super K, ? extends WidgetSource> builder;
    /// Whether visited branches stay mounted and hibernated instead of unmounting.
    private boolean keepAlive;
    /// Whether selector updates defer branch reconciliation to the next frame.
    private boolean deferred;
    /// Optional listener notified when deferred selector staleness changes.
    private @Nullable Consumer<Boolean> onStale;
    /// Deferred wrapper active while mounted when {@link #deferred} is enabled.
    private @Nullable DeferredSignal<K> deferredSelector;
    /// Retained branches and optional dynamic key set.
    private final KeepAliveCache<K> cache = new KeepAliveCache<>(this);
    /// Available model keys, including temporarily disabled choices.
    private @Nullable ReadableSignal<? extends Set<K>> retainedKeys;
    /// Whether the model currently has an enabled selection.
    private @Nullable ReadableBooleanSignal selectionAvailable;
    /// Optional imperative controller attached while this switch is mounted.
    private @Nullable KeepAliveController<K> cacheController;
    /// Last successfully mounted key.
    private @Nullable K key;

    /// Captures the selection sources.
    private SwitchWidget(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSource> builder,
                         boolean keepAlive, boolean deferred) {
        this.selector = Objects.requireNonNull(selector);
        this.builder = Objects.requireNonNull(builder);
        this.keepAlive = keepAlive;
        this.deferred = deferred;
        this.cache.retentionPolicy = keepAlive ? BranchRetentionPolicy.KEEP_ALIVE : BranchRetentionPolicy.DISPOSE;
    }

    /// Creates an exhaustive selector.
    public static <K> SwitchWidget<K> of(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSource> builder) {
        return new SwitchWidget<>(selector, builder, false, false);
    }

    /// Creates a selector that lazily caches visited branches inside hibernating {@link ActivityWidget}s.
    public static <K> SwitchWidget<K> keepAlive(ReadableSignal<K> selector,
                                                Function<? super K, ? extends WidgetSource> builder) {
        return new SwitchWidget<>(selector, builder, true, false);
    }

    /// Creates a selector whose branch reconciliation yields to urgent work and runs on the next frame.
    public static <K> SwitchWidget<K> deferred(ReadableSignal<K> selector,
                                               Function<? super K, ? extends WidgetSource> builder) {
        return new SwitchWidget<>(selector, builder, false, true);
    }

    /// Creates a keyed selector with an explicit default branch.
    public static <K> SwitchWidget<K> of(ReadableSignal<K> selector, Map<K, Supplier<? extends WidgetSource>> cases,
                                   Supplier<? extends WidgetSource> fallback) {
        var snapshot = Map.copyOf(cases);
        return of(selector, k -> snapshot.getOrDefault(k, fallback).get());
    }

    /// Configures whether visited branches stay mounted and hibernated instead of unmounting.
    public SwitchWidget<K> keepAlive(boolean enabled) {
        checkBeforeMount();
        keepAlive = enabled;
        if (!enabled) {
            cache.retentionPolicy = BranchRetentionPolicy.DISPOSE;
        } else if (cache.retentionPolicy == BranchRetentionPolicy.DISPOSE) {
            cache.retentionPolicy = BranchRetentionPolicy.KEEP_ALIVE;
        }
        return this;
    }

    /// Selects the retention tier for inactive branches ({@code DISPOSE}, {@code SAVEABLE}, or {@code KEEP_ALIVE}).
    public SwitchWidget<K> retentionPolicy(BranchRetentionPolicy policy) {
        checkBeforeMount();
        Objects.requireNonNull(policy, "policy");
        cache.retentionPolicy = policy;
        keepAlive = policy != BranchRetentionPolicy.DISPOSE;
        return this;
    }

    /// Controls whether evicted or uncached branches automatically snapshot and restore saveable state.
    public SwitchWidget<K> saveEvictedState(boolean enabled) {
        checkBeforeMount();
        cache.saveEvictedStateOverride = enabled;
        return this;
    }

    /// Installs an external {@link SaveableStateHolder} persisting snapshots across remounts of this switch.
    public SwitchWidget<K> saveableStateHolder(@Nullable SaveableStateHolder<K> holder) {
        checkBeforeMount();
        cache.externalHolder = holder;
        return this;
    }

    /// Limits cached branches to {@code maxCached} using LRU eviction and implicitly enables keep-alive.
    public SwitchWidget<K> maxCached(int maxCached) {
        checkBeforeMount();
        if (maxCached < 1) {
            throw new IllegalArgumentException("maxCached must be >= 1, got " + maxCached);
        }
        cache.maxCached = maxCached;
        this.keepAlive = true;
        if (cache.retentionPolicy == BranchRetentionPolicy.DISPOSE) {
            cache.retentionPolicy = BranchRetentionPolicy.KEEP_ALIVE;
        }
        return this;
    }

    /// Filters which keys may occupy the keep-alive cache and implicitly enables keep-alive.
    public SwitchWidget<K> cacheIf(Predicate<? super K> predicate) {
        checkBeforeMount();
        cache.cacheIf = Objects.requireNonNull(predicate, "predicate");
        cache.hasCustomCacheIf = true;
        this.keepAlive = true;
        if (cache.retentionPolicy == BranchRetentionPolicy.DISPOSE) {
            cache.retentionPolicy = BranchRetentionPolicy.KEEP_ALIVE;
        }
        return this;
    }

    /// Prunes removed model keys and hides the deck while no enabled choice exists.
    /// Temporarily unavailable keys retain their state until removed or evicted.
    public SwitchWidget<K> retainKeys(ReadableSignal<? extends Set<K>> keys, ReadableBooleanSignal available) {
        checkBeforeMount();
        retainedKeys = Objects.requireNonNull(keys, "keys");
        selectionAvailable = Objects.requireNonNull(available, "available");
        keepAlive = true;
        if (cache.retentionPolicy == BranchRetentionPolicy.DISPOSE) {
            cache.retentionPolicy = BranchRetentionPolicy.KEEP_ALIVE;
        }
        return this;
    }

    /// Binds an optional {@link KeepAliveController} for imperative eviction and inspection.
    public SwitchWidget<K> cacheController(@Nullable KeepAliveController<K> controller) {
        checkBeforeMount();
        this.cacheController = controller;
        return this;
    }

    /// Configures whether selector transitions defer branch reconciliation to the next frame.
    public SwitchWidget<K> deferred(boolean enabled) {
        checkBeforeMount();
        deferred = enabled;
        return this;
    }

    /// Registers a listener notified when deferred selector staleness changes.
    public SwitchWidget<K> onStale(@Nullable Consumer<Boolean> listener) {
        checkBeforeMount();
        onStale = listener;
        return this;
    }

    /// Exposes only the active branch when keeping visited branches hibernated.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        if (!keepAlive) return super.activeChildren();
        return cache.active == null ? List.of() : List.of(cache.active);
    }

    /// Measures only the active branch when keeping visited branches hibernated.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (!keepAlive) return super.measure(cx, constraints);
        if (cache.active == null) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        var metrics = cx.layout(cache.active, constraints, cx.parentUsesBaseline());
        cx.place(cache.active, 0f, 0f);
        return metrics;
    }

    /// Reports intrinsic size strictly from the active branch when keeping visited branches hibernated.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        if (!keepAlive) return super.computeIntrinsic(cx, kind, crossExtent);
        return cache.active == null ? 0f : cx.intrinsic(cache.active);
    }

    /// Marks the branch for structural evaluation and attaches any configured cache controller.
    @Override
    void attach() {
        if (cacheController != null) {
            var controller = cacheController;
            MountId attachedId = mountId();
            controller.attach(this, cache);
            // Capture the active mount generation before TreeReconciler increments mountId on dispose.
            mountScope().onDispose(() -> controller.detach(this, attachedId));
        }
        if (retainedKeys != null && selectionAvailable != null) {
            mountScope().effect(() -> {
                retainedKeys.get();
                selectionAvailable.get();
                host().structure(this);
            });
        }
        if (deferred) {
            var ds = DeferredSignal.of(host().runtime(), mountScope(), selector);
            deferredSelector = ds;
            if (onStale != null) {
                var listener = onStale;
                mountScope().effect(() -> listener.accept(ds.isStale().get()));
            }
            mountScope().effect(() -> {
                ds.get();
                host().structure(this);
            });
        } else {
            mountScope().effect(() -> {
                selector.get();
                host().structure(this);
            });
        }
    }

    /// Changes the branch only when its key changes, enforcing bounded LRU and selective caching.
    @Override
    void reconcile() {
        K next = deferredSelector != null ? deferredSelector.peek() : selector.peek();
        if (!keepAlive) {
            if (children.isEmpty() || !Objects.equals(key, next)) {
                var branch = host().initialize(() -> builder.apply(next).materialize());
                host().replace(this, List.of(branch));
                key = next;
            }
            return;
        }
        if (retainedKeys != null) {
            var keys = retainedKeys.peek();
            cache.retain(keys);
            if (!Objects.requireNonNull(selectionAvailable).peek() || !keys.contains(next)) {
                cache.hide();
                return;
            }
        }
        cache.select(next, builder);
    }

    /// Snapshots live branches into an external holder before child scopes unregister their providers.
    @Override
    void beforeDisposeChildren() {
        cache.saveBeforeUnmount();
    }

    /// Releases selection and retained content on unmount.
    @Override
    void detach() {
        deferredSelector = null;
        cache.clear();
        key = null;
        clearGenerated();
    }
}
