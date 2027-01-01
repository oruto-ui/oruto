package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.KeepAliveController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Access-ordered branch retention shared by switches and dynamic tab panels.
@NotNullByDefault
final class KeepAliveCache<K> implements KeepAliveController.Target<K> {
    /// Host of the cached and uncached branches.
    private final Widget owner;
    /// Maximum number of cacheable branches retained simultaneously.
    int maxCached = Integer.MAX_VALUE;
    /// Keys that can remain mounted while inactive.
    Predicate<? super K> cacheIf = _ -> true;
    /// Only selecting a key updates its LRU position.
    private final LinkedHashMap<K, ActivityWidget> cached = new LinkedHashMap<>(16, 0.75f, true);
    /// Currently visible branch, cached or temporary.
    @Nullable Widget active;
    /// Temporary branch retired on the next selection.
    private @Nullable Widget uncached;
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

    /// Drops keys removed from a dynamic model, even when the selection has not changed.
    void retain(Set<K> keys) {
        dirty |= cached.keySet().retainAll(keys);
        if (active != null && !keys.contains(key)) rebuild = true;
    }

    /// Hides all panels while the model has no enabled selection.
    void hide() {
        @Nullable var previous = active;
        dirty |= uncached != null;
        uncached = null;
        syncChildren();
        if (previous != null) activate(null, null);
    }

    /// Reuses hibernated branches and lazily materializes the newly selected key.
    void select(K next, Function<? super K, ? extends WidgetSource> builder) {
        if (!rebuild && active != null && Objects.equals(key, next)) {
            syncChildren();
            return;
        }
        boolean cacheable = cacheIf.test(next);
        @Nullable ActivityWidget target = cacheable ? cached.get(next) : null;
        dirty |= uncached != null;
        if (target == null) {
            var branch = owner.host().initialize(() -> builder.apply(next).materialize());
            dirty = true;
            if (cacheable) {
                target = ActivityWidget.of(ActivityMode.VISIBLE, branch);
                cached.put(next, target);
                while (cached.size() > maxCached) cached.pollFirstEntry();
            } else {
                uncached = branch;
            }
        }
        if (target != null) uncached = null;
        syncChildren();
        activate(next, target != null ? target : Objects.requireNonNull(uncached));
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
            CoreInternalAccess.setActivityVisible(previous, false);
        }
        if (branch instanceof ActivityWidget target && branch != uncached) {
            CoreInternalAccess.setActivityVisible(target, true);
        }
        key = next;
        active = branch;
        rebuild = false;
        owner.host().markDirtyInternal(owner, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Releases all retained references when the owner unmounts.
    void clear() {
        cached.clear();
        active = uncached = null;
        key = null;
        dirty = rebuild = false;
    }

    /// Requests one structural pass after imperative eviction.
    private void invalidate() {
        dirty = true;
        owner.host().structure(owner);
    }

    /// Evicts a matching key and remounts it if active.
    @Override public boolean evict(K targetKey) {
        owner.checkMutation();
        boolean current = active != null && Objects.equals(key, targetKey);
        if (cached.remove(targetKey) == null && !current) return false;
        rebuild |= current;
        invalidate();
        return true;
    }

    /// Disposes all retained branches except the visible one.
    @Override public int evictInactive() {
        owner.checkMutation();
        int count = cached.size();
        if (cached.values().removeIf(branch -> branch != active)) invalidate();
        return count - cached.size();
    }

    /// Drops all branches, including a temporary active panel.
    @Override public int evictAll() {
        owner.checkMutation();
        int count = cached.size() + (uncached != null ? 1 : 0);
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
