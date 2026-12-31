package org.glavo.oruto.core.component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.DeferredSignal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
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
    /// Cached hibernating wrappers keyed by visited selector value when {@link #keepAlive} is enabled.
    private final Map<K, ActivityWidget> cachedBranches = new LinkedHashMap<>();
    /// Currently visible branch wrapper when {@link #keepAlive} is enabled.
    private @Nullable ActivityWidget activeBranch;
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

    /// Marks the branch for structural evaluation.
    @Override
    void attach() {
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

    /// Changes the branch only when its key changes.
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
        if (activeBranch != null && Objects.equals(key, next)) {
            return;
        }
        @Nullable ActivityWidget target = cachedBranches.get(next);
        if (target == null) {
            var branch = host().initialize(() -> builder.apply(next).materialize());
            target = ActivityWidget.of(ActivityMode.VISIBLE, branch);
            var nextChildren = new java.util.ArrayList<Widget>(cachedBranches.size() + 1);
            nextChildren.addAll(cachedBranches.values());
            nextChildren.add(target);
            host().replace(this, List.copyOf(nextChildren));
            cachedBranches.put(next, target);
        }
        for (var entry : cachedBranches.entrySet()) {
            CoreInternalAccess.setActivityVisible(entry.getValue(), Objects.equals(entry.getKey(), next));
        }
        activeBranch = target;
        key = next;
        host().markDirtyInternal(this, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Releases the selection, cached branches, and generated description.
    @Override
    void detach() {
        deferredSelector = null;
        cachedBranches.clear();
        activeBranch = null;
        key = null;
        clearGenerated();
    }
}
