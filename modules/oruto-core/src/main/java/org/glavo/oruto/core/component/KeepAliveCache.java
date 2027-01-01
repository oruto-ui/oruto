package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.saveable.BranchRetentionPolicy;
import org.glavo.oruto.core.saveable.SaveableStateHolder;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Access-ordered branch retention and saveable-state degradation shared by switches and dynamic tab panels.
@NotNullByDefault
final class KeepAliveCache<K> implements KeepAliveController.Target<K> {
    /// Host of the cached and uncached branches.
    private final Widget owner;
    /// Active retention tier governing whether inactive branches hibernate, save snapshots, or dispose.
    BranchRetentionPolicy retentionPolicy = BranchRetentionPolicy.DISPOSE;
    /// Maximum number of cacheable branches retained simultaneously.
    int maxCached = Integer.MAX_VALUE;
    /// Keys that can remain mounted while inactive.
    Predicate<? super K> cacheIf = _ -> true;
    /// Whether callers installed a custom {@link #cacheIf} predicate.
    boolean hasCustomCacheIf;
    /// Optional explicit override enabling or disabling state saving for evicted/uncached branches.
    @Nullable Boolean saveEvictedStateOverride;
    /// Optional externally owned holder surviving parent switch remounts.
    @Nullable SaveableStateHolder<K> externalHolder;
    /// Lazily created holder used when no external holder is supplied.
    private @Nullable SaveableStateHolder<K> localHolder;
    /// Only selecting a key updates its LRU position.
    private final LinkedHashMap<K, ActivityWidget> cached = new LinkedHashMap<>(16, 0.75f, true);
    /// Currently visible branch, cached or temporary.
    @Nullable Widget active;
    /// Temporary branch retired on the next selection.
    private @Nullable Widget uncached;
    /// Key of the currently mounted temporary branch.
    private @Nullable K uncachedKey;
    /// Whether {@link #uncachedKey} should be snapshotted when retired (cleared on explicit removal/eviction).
    private boolean uncachedRetained;
    /// Identity of the active branch.
    private @Nullable K key;
    /// Pending controller or model eviction.
    private boolean dirty;
    /// Whether an evicted active branch must be replaced.
    private boolean rebuild;

    /// Tracks branches under a single structural owner.
    KeepAliveCache(Widget owner) {
        this.owner = owner;
    }

    /// Reports whether this cache should open saveable registries and snapshot evicted branches.
    boolean usesSaveableState() {
        return switch (retentionPolicy) {
            case DISPOSE -> false;
            case SAVEABLE -> true;
            case KEEP_ALIVE -> saveEvictedStateOverride != null
                    ? saveEvictedStateOverride
                    : (maxCached < Integer.MAX_VALUE || hasCustomCacheIf || externalHolder != null);
        };
    }

    /// Returns the active {@link SaveableStateHolder}, creating {@link #localHolder} lazily when needed.
    private @Nullable SaveableStateHolder<K> activeHolder() {
        if (!usesSaveableState()) return null;
        if (externalHolder != null) return externalHolder;
        if (localHolder == null) localHolder = SaveableStateHolder.create();
        return localHolder;
    }

    /// Drops keys removed from a dynamic model, even when the selection has not changed.
    void retain(Set<K> keys) {
        dirty |= cached.keySet().retainAll(keys);
        if (uncachedKey != null && !keys.contains(uncachedKey)) {
            uncachedRetained = false;
        }
        @Nullable var holder = activeHolder();
        if (holder != null) holder.retainKeys(keys);
        if (active != null && !keys.contains(key)) rebuild = true;
    }

    /// Hides all panels while the model has no enabled selection.
    void hide() {
        @Nullable var previous = active;
        if (uncached != null && uncachedRetained && uncachedKey != null) {
            @Nullable var holder = activeHolder();
            if (holder != null) holder.saveAndClose(uncachedKey);
        }
        dirty |= uncached != null;
        uncached = null;
        uncachedKey = null;
        uncachedRetained = false;
        syncChildren();
        if (previous != null) activate(null, null);
    }

    /// Reuses hibernated branches, snapshots evicted or uncached branches, and materializes {@code next}.
    void select(K next, Function<? super K, ? extends WidgetSource> builder) {
        if (!rebuild && active != null && Objects.equals(key, next)) {
            syncChildren();
            return;
        }
        @Nullable var holder = activeHolder();
        // Snapshot the outgoing temporary branch while it is still mounted.
        if (uncached != null && uncachedRetained && uncachedKey != null && holder != null) {
            holder.saveAndClose(uncachedKey);
            uncachedRetained = false;
        }
        boolean cacheable = retentionPolicy == BranchRetentionPolicy.KEEP_ALIVE && cacheIf.test(next);
        @Nullable ActivityWidget target = cacheable ? cached.get(next) : null;
        dirty |= uncached != null;
        boolean materialized = false;
        if (target == null) {
            var branch = materializeBranch(next, builder, holder);
            materialized = true;
            dirty = true;
            if (cacheable) {
                target = ActivityWidget.of(ActivityMode.VISIBLE, branch);
                cached.put(next, target);
                while (cached.size() > maxCached) {
                    var eldest = cached.pollFirstEntry();
                    // Snapshot eldest while its widget tree is still mounted before syncChildren() disposes it.
                    if (eldest != null && holder != null) {
                        holder.saveAndClose(eldest.getKey());
                    }
                }
            } else {
                uncached = branch;
                uncachedKey = next;
                uncachedRetained = true;
            }
        }
        if (target != null) {
            uncached = null;
            uncachedKey = null;
            uncachedRetained = false;
        }
        syncChildren();
        if (materialized && holder != null) {
            holder.commitOpen(next);
        }
        activate(next, target != null ? target : Objects.requireNonNull(uncached));
    }

    /// Materializes {@code next}, wrapping it with a scoped saveable registry when saveable state is active.
    private Widget materializeBranch(K next, Function<? super K, ? extends WidgetSource> builder,
                                     @Nullable SaveableStateHolder<K> holder) {
        if (holder == null) {
            return owner.host().initialize(() -> builder.apply(next).materialize());
        }
        var registry = holder.openRegistry(next);
        try {
            var inner = owner.host().initialize(() -> builder.apply(next).materialize());
            return new EnvironmentProvider(
                    Environment.empty().with(Environment.SAVEABLE_STATE_REGISTRY, registry), inner);
        } catch (RuntimeException | Error ex) {
            holder.closeWithoutSave(next);
            throw ex;
        }
    }

    /// Reconciles retained children only when the set of mounted branches changed.
    private void syncChildren() {
        if (!dirty) return;
        var children = new ArrayList<Widget>(cached.size() + 1);
        children.addAll(cached.values());
        if (uncached != null) children.add(uncached);
        owner.host().replace(owner, List.copyOf(children));
        dirty = false;
    }

    /// Keeps layout, semantics and hibernation aligned with the new selection.
    private void activate(@Nullable K next, @Nullable Widget branch) {
        if (active instanceof ActivityWidget previous && previous != branch && previous.isMounted()) {
            org.glavo.oruto.core.internal.CoreInternalAccess.setActivityVisible(previous, false);
        }
        if (branch instanceof ActivityWidget target && branch != uncached) {
            org.glavo.oruto.core.internal.CoreInternalAccess.setActivityVisible(target, true);
        }
        key = next;
        active = branch;
        rebuild = false;
        owner.host().markDirtyInternal(owner, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Snapshots active and cached branches into an external holder before children begin unmounting.
    void saveBeforeUnmount() {
        if (externalHolder == null) return;
        for (K cachedKey : cached.keySet()) {
            externalHolder.saveAndClose(cachedKey);
        }
        if (uncached != null && uncachedRetained && uncachedKey != null) {
            externalHolder.saveAndClose(uncachedKey);
            uncachedRetained = false;
        }
    }

    /// Releases all retained references when the owner unmounts, saving any remaining branches into an external holder.
    void clear() {
        saveBeforeUnmount();
        cached.clear();
        active = uncached = null;
        key = uncachedKey = null;
        uncachedRetained = false;
        localHolder = null;
        dirty = rebuild = false;
    }

    /// Requests one structural pass after imperative eviction.
    private void invalidate() {
        dirty = true;
        owner.host().structure(owner);
    }

    /// Evicts a matching key while keeping any saved snapshot for restoration.
    @Override public boolean evict(K targetKey) {
        return evict(targetKey, false);
    }

    /// Evicts a matching key, optionally discarding its saved snapshot.
    @Override public boolean evict(K targetKey, boolean clearSavedState) {
        owner.checkMutation();
        @Nullable var holder = activeHolder();
        boolean current = active != null && Objects.equals(key, targetKey);
        boolean wasCached = cached.containsKey(targetKey);
        boolean wasUncached = uncached != null && Objects.equals(uncachedKey, targetKey);
        boolean hadSaved = holder != null && holder.hasSavedState(targetKey);
        if (!wasCached && !wasUncached && !current && !(clearSavedState && hadSaved)) return false;

        if (holder != null) {
            if (clearSavedState) {
                holder.removeState(targetKey);
            } else {
                holder.saveAndClose(targetKey);
            }
        }
        if (wasCached) cached.remove(targetKey);
        if (wasUncached) uncachedRetained = false;
        if (wasCached || wasUncached || current) {
            rebuild |= current;
            invalidate();
        }
        return true;
    }

    /// Clears saved snapshot state for {@code targetKey} without disturbing a mounted branch.
    @Override public boolean clearSavedState(K targetKey) {
        owner.checkMutation();
        @Nullable var holder = activeHolder();
        if (holder == null || !holder.hasSavedState(targetKey)) return false;
        holder.removeState(targetKey);
        return true;
    }

    /// Returns the number of keys currently holding saved snapshot maps.
    @Override public int savedStateCount() {
        @Nullable var holder = externalHolder != null ? externalHolder : localHolder;
        return holder == null ? 0 : holder.savedCount();
    }

    /// Disposes all retained branches except the visible one, saving snapshots first when enabled.
    @Override public int evictInactive() {
        owner.checkMutation();
        @Nullable var holder = activeHolder();
        int removed = 0;
        var it = cached.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (entry.getValue() != active) {
                if (holder != null) holder.saveAndClose(entry.getKey());
                it.remove();
                removed++;
            }
        }
        if (removed > 0) invalidate();
        return removed;
    }

    /// Drops all branches, including a temporary active panel, saving snapshots first when enabled.
    @Override public int evictAll() {
        owner.checkMutation();
        @Nullable var holder = activeHolder();
        int count = cached.size() + (uncached != null ? 1 : 0);
        if (holder != null) {
            for (K cachedKey : cached.keySet()) holder.saveAndClose(cachedKey);
            if (uncached != null && uncachedRetained && uncachedKey != null) {
                holder.saveAndClose(uncachedKey);
                uncachedRetained = false;
            }
        }
        cached.clear();
        rebuild = active != null;
        if (count > 0) invalidate();
        return count;
    }

    /// Current number of retained keys.
    @Override public int cachedCount() {
        return cached.size();
    }

    /// Snapshot from least to most recently selected.
    @Override public @Unmodifiable List<K> cachedKeys() {
        return List.copyOf(cached.keySet());
    }
}
