package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.DeferredSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ActivityMode;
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
    /// Access-order LRU map of cached hibernating wrappers keyed by visited selector value.
    private final LinkedHashMap<K, ActivityWidget> cachedBranches = new LinkedHashMap<>(16, 0.75f, true);
    /// Maximum number of cacheable branches retained simultaneously (always {@code >= 1}).
    private int maxCached = Integer.MAX_VALUE;
    /// Predicate deciding whether a given selector key may occupy a keep-alive cache slot.
    private Predicate<? super K> cacheIf = _ -> true;
    /// Optional imperative controller attached while this switch is mounted.
    private @Nullable KeepAliveController<K> cacheController;
    /// Currently visible branch (cached {@link ActivityWidget} or direct uncached {@link Widget}).
    private @Nullable Widget activeBranch;
    /// Currently mounted non-cacheable branch, disposed immediately upon switching away.
    private @Nullable Widget uncachedBranch;
    /// Forces the active branch to rebuild on the next reconciliation even if its key is unchanged.
    private boolean forceRebuildActive;
    /// Marks that {@link #children} must be reconciled against {@link #cachedBranches} and {@link #uncachedBranch}.
    private boolean childrenSyncNeeded;
    /// Last successfully mounted key.
    private @Nullable K key;

    /// Captures the selection sources.
    private SwitchWidget(ReadableSignal<K> selector, Function<? super K, ? extends WidgetSource> builder,
                         boolean keepAlive, boolean deferred) {
        this.selector = Objects.requireNonNull(selector);
        this.builder = Objects.requireNonNull(builder);
        this.keepAlive = keepAlive;
        this.deferred = deferred;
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
        return this;
    }

    /// Limits cached branches to {@code maxCached} using LRU eviction and implicitly enables keep-alive.
    public SwitchWidget<K> maxCached(int maxCached) {
        checkBeforeMount();
        if (maxCached < 1) {
            throw new IllegalArgumentException("maxCached must be >= 1, got " + maxCached);
        }
        this.maxCached = maxCached;
        this.keepAlive = true;
        return this;
    }

    /// Filters which keys may occupy the keep-alive cache and implicitly enables keep-alive.
    public SwitchWidget<K> cacheIf(Predicate<? super K> predicate) {
        checkBeforeMount();
        this.cacheIf = Objects.requireNonNull(predicate, "predicate");
        this.keepAlive = true;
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
        return activeBranch == null ? List.of() : List.of(activeBranch);
    }

    /// Measures only the active branch when keeping visited branches hibernated.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (!keepAlive) return super.measure(cx, constraints);
        if (activeBranch == null) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        var metrics = cx.layout(activeBranch, constraints, cx.parentUsesBaseline());
        cx.place(activeBranch, 0f, 0f);
        return metrics;
    }

    /// Reports intrinsic size strictly from the active branch when keeping visited branches hibernated.
    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        if (!keepAlive) return super.computeIntrinsic(cx, kind, crossExtent);
        return activeBranch == null ? 0f : cx.intrinsic(activeBranch);
    }

    /// Marks the branch for structural evaluation and attaches any configured cache controller.
    @Override
    void attach() {
        if (cacheController != null) {
            var controller = cacheController;
            MountId attachedId = mountId();
            controller.attach(this, new CacheTarget());
            // Capture the active mount generation before TreeReconciler increments mountId on dispose.
            mountScope().onDispose(() -> controller.detach(this, attachedId));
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

    /// Collects all currently retained cached wrappers plus any active uncached branch.
    private @Unmodifiable List<Widget> buildMountedChildrenList() {
        int size = cachedBranches.size() + (uncachedBranch != null ? 1 : 0);
        if (size == 0) return List.of();
        var nextChildren = new ArrayList<Widget>(size);
        nextChildren.addAll(cachedBranches.values());
        if (uncachedBranch != null) nextChildren.add(uncachedBranch);
        return List.copyOf(nextChildren);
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
        if (!forceRebuildActive && activeBranch != null && Objects.equals(key, next)) {
            if (childrenSyncNeeded) {
                childrenSyncNeeded = false;
                host().replace(this, buildMountedChildrenList());
            }
            return;
        }
        @Nullable Widget previousActive = activeBranch;
        boolean cacheable = cacheIf.test(next);
        boolean structuralChange = childrenSyncNeeded || forceRebuildActive || uncachedBranch != null;
        childrenSyncNeeded = false;
        forceRebuildActive = false;
        if (cacheable) {
            @Nullable ActivityWidget target = cachedBranches.get(next);
            if (target == null) {
                var branch = host().initialize(() -> builder.apply(next).materialize());
                target = ActivityWidget.of(ActivityMode.VISIBLE, branch);
                cachedBranches.put(next, target);
                structuralChange = true;
                var it = cachedBranches.entrySet().iterator();
                while (cachedBranches.size() > maxCached && it.hasNext()) {
                    var eldest = it.next();
                    // Never evict the branch currently being activated during automatic LRU trimming.
                    if (!Objects.equals(eldest.getKey(), next)) {
                        it.remove();
                    }
                }
            }
            uncachedBranch = null;
            if (structuralChange) {
                host().replace(this, buildMountedChildrenList());
            }
            if (previousActive instanceof ActivityWidget prevAct && prevAct != target && prevAct.isMounted()) {
                CoreInternalAccess.setActivityVisible(prevAct, false);
            }
            CoreInternalAccess.setActivityVisible(target, true);
            activeBranch = target;
            key = next;
        } else {
            var branch = host().initialize(() -> builder.apply(next).materialize());
            uncachedBranch = branch;
            host().replace(this, buildMountedChildrenList());
            if (previousActive instanceof ActivityWidget prevAct && prevAct.isMounted()) {
                CoreInternalAccess.setActivityVisible(prevAct, false);
            }
            activeBranch = branch;
            key = next;
        }
        host().markDirtyInternal(this, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Releases the selection, cached branches, uncached slot, and generated description.
    @Override
    void detach() {
        deferredSelector = null;
        cachedBranches.clear();
        uncachedBranch = null;
        activeBranch = null;
        key = null;
        forceRebuildActive = false;
        childrenSyncNeeded = false;
        clearGenerated();
    }

    /// Imperative keep-alive cache binding exposed through {@link KeepAliveController}.
    @NotNullByDefault
    private final class CacheTarget implements KeepAliveController.Target<K> {
        /// Evicts {@code targetKey}, scheduling a fresh remount if it is currently active.
        @Override
        public boolean evict(K targetKey) {
            checkMutation();
            boolean isActive = activeBranch != null && Objects.equals(key, targetKey);
            boolean removed = cachedBranches.remove(targetKey) != null;
            if (!removed && !isActive) return false;
            if (isActive) {
                forceRebuildActive = true;
            }
            childrenSyncNeeded = true;
            host().structure(SwitchWidget.this);
            return true;
        }

        /// Evicts all cached branches except the currently active key.
        @Override
        public int evictInactive() {
            checkMutation();
            int evicted = 0;
            var it = cachedBranches.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                if (activeBranch == null || !Objects.equals(entry.getKey(), key)) {
                    it.remove();
                    evicted++;
                }
            }
            if (evicted > 0) {
                childrenSyncNeeded = true;
                host().structure(SwitchWidget.this);
            }
            return evicted;
        }

        /// Evicts all cached branches and schedules a fresh remount of the active branch.
        @Override
        public int evictAll() {
            checkMutation();
            int evicted = cachedBranches.size();
            cachedBranches.clear();
            if (activeBranch != null) {
                if (uncachedBranch != null) {
                    evicted++;
                }
                forceRebuildActive = true;
            }
            if (evicted > 0) {
                childrenSyncNeeded = true;
                host().structure(SwitchWidget.this);
            }
            return evicted;
        }

        /// Returns the number of cached branches, excluding any non-cacheable active branch.
        @Override
        public int cachedCount() {
            return cachedBranches.size();
        }

        /// Returns a snapshot of cached keys in LRU-to-MRU order.
        @Override
        public @Unmodifiable List<K> cachedKeys() {
            return List.copyOf(cachedBranches.keySet());
        }
    }
}
