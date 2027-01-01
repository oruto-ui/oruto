package org.glavo.oruto.core.widgets;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Transactional imperative controller for bounded keep-alive caches ({@code Switch}, {@code Tabs}).
///
/// Backed by {@link ControllerAttachment} so replacing a mounted container hands off cleanly (and
/// rolls back if replacement fails), rejects concurrent double attachment, enforces owning UI thread
/// affinity, and behaves as a safe no-op while detached.
@NotNullByDefault
public final class KeepAliveController<K> {
    /// Binding implemented by keep-alive containers ({@code SwitchWidget}, {@code TabsWidget}).
    @NotNullByDefault
    public interface Target<K> {
        /// Evicts {@code key}. If {@code key} is inactive, disposes its cached branch; if active,
        /// drops it from cache and schedules a fresh remount. Returns {@code true} if present.
        boolean evict(K key);

        /// Evicts {@code key}, optionally clearing its saved snapshot state as well.
        default boolean evict(K key, boolean clearSavedState) {
            return evict(key);
        }

        /// Removes any dormant saved state stored for {@code key}. Returns {@code true} if removed.
        default boolean clearSavedState(K key) {
            return false;
        }

        /// Returns the number of keys currently holding saved snapshot maps.
        default int savedStateCount() {
            return 0;
        }

        /// Disposes every cached inactive branch without disturbing the currently active branch.
        int evictInactive();

        /// Disposes every inactive branch and schedules a fresh remount of the active branch.
        int evictAll();

        /// Number of currently cached branches (excluding any non-cacheable active branch).
        int cachedCount();

        /// Currently cached keys ordered from least-recently-used to most-recently-used.
        @Unmodifiable List<K> cachedKeys();
    }

    /// Transactional attachment tracker supporting seamless replacement handoff.
    private final ControllerAttachment<Target<K>> attachment =
            new ControllerAttachment<>("KeepAliveController");

    /// Creates an unbound keep-alive cache controller.
    public KeepAliveController() {}

    /// Attaches this controller to a mounted keep-alive container target.
    public void attach(Widget owner, Target<K> target) {
        attachment.attach(owner, target);
    }

    /// Detaches only when the caller matches the current owner and mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Reports whether this controller is currently attached to a live container.
    public boolean isAttached() {
        return attachment.isAttached();
    }

    /// Evicts {@code key} from the attached cache (retaining saved snapshot state when enabled).
    /// Returns {@code false} when detached or absent.
    public boolean evict(K key) {
        return evict(key, false);
    }

    /// Evicts {@code key} from the attached cache, optionally discarding its saved snapshot state.
    /// Returns {@code false} when detached or absent.
    public boolean evict(K key, boolean clearSavedState) {
        Objects.requireNonNull(key, "key");
        attachment.checkThread();
        var target = attachment.target();
        return target != null && target.evict(key, clearSavedState);
    }

    /// Clears saved snapshot state stored for {@code key}. Returns {@code false} when detached or absent.
    public boolean clearSavedState(K key) {
        Objects.requireNonNull(key, "key");
        attachment.checkThread();
        var target = attachment.target();
        return target != null && target.clearSavedState(key);
    }

    /// Returns the number of keys currently holding saved snapshot maps, or {@code 0} when detached.
    public int savedStateCount() {
        attachment.checkThread();
        var target = attachment.target();
        return target == null ? 0 : target.savedStateCount();
    }

    /// Disposes all cached inactive branches without disturbing the active branch.
    /// Returns {@code 0} when detached.
    public int evictInactive() {
        attachment.checkThread();
        var target = attachment.target();
        return target == null ? 0 : target.evictInactive();
    }

    /// Disposes all inactive branches and schedules a fresh remount of the active branch.
    /// Returns {@code 0} when detached.
    public int evictAll() {
        attachment.checkThread();
        var target = attachment.target();
        return target == null ? 0 : target.evictAll();
    }

    /// Returns the number of currently cached branches, or {@code 0} when detached.
    public int cachedCount() {
        attachment.checkThread();
        var target = attachment.target();
        return target == null ? 0 : target.cachedCount();
    }

    /// Returns cached keys ordered from least-recently-used to most-recently-used,
    /// or an empty list when detached.
    public @Unmodifiable List<K> cachedKeys() {
        attachment.checkThread();
        var target = attachment.target();
        return target == null ? List.of() : target.cachedKeys();
    }
}
