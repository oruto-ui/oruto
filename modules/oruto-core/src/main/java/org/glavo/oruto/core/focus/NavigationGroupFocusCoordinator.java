package org.glavo.oruto.core.focus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountGuard;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Coordinates independent device-bound navigation group cursors, edit modes, and overlay ring snapshots.
@NotNullByDefault
final class NavigationGroupFocusCoordinator {
    /// Per-group independent cursor state, allocated lazily only when navigation groups are used.
    @NotNullByDefault
    private static final class GroupCursor {
        /// Current cursor target within the group.
        @Nullable FocusTarget target;
        /// Mount generation of {@link #target} for teardown validation.
        @Nullable MountGuard guard;
        /// Whether this group cursor is currently editing its target independently of primary focus.
        boolean editing;
        /// Optional distinct dual-ring visual style bound to this group.
        @Nullable FocusVisualStyle ringStyle;
        /// Reactive snapshot of {@link #target}.
        final Signal<@Nullable FocusTarget> targetSignal = Signal.of(null);
        /// Reactive snapshot of {@link #editing}.
        final BooleanSignal editingSignal = Signal.ofBoolean(false);
    }

    /// Owning runtime.
    private final UIRuntime runtime;
    /// Owning focus manager providing shared trap, enablement, and candidate helpers.
    private final FocusManager owner;
    /// Lazy registry of active navigation group cursors ({@code null} when no group is used).
    private @Nullable Map<NavigationGroupId, GroupCursor> cursors;

    /// Creates a coordinator bound to {@code runtime} and {@code owner}.
    NavigationGroupFocusCoordinator(UIRuntime runtime, FocusManager owner) {
        this.runtime = runtime;
        this.owner = owner;
    }

    /// Returns the existing cursor for {@code group}, or allocates one lazily.
    private GroupCursor cursorFor(NavigationGroupId group) {
        if (cursors == null) cursors = new LinkedHashMap<>();
        return cursors.computeIfAbsent(group, _ -> new GroupCursor());
    }

    /// Returns the reactive target signal for {@code group}.
    ReadableSignal<@Nullable FocusTarget> targetSignal(NavigationGroupId group) {
        runtime.checkThread();
        return cursorFor(Objects.requireNonNull(group, "group")).targetSignal;
    }

    /// Returns the reactive edit-mode signal for {@code group}.
    ReadableBooleanSignal editingSignal(NavigationGroupId group) {
        runtime.checkThread();
        return cursorFor(Objects.requireNonNull(group, "group")).editingSignal;
    }

    /// Returns the active cursor target for {@code group}, or {@code null}.
    @Nullable FocusTarget target(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = cursors == null ? null : cursors.get(group);
        return cursor == null ? null : cursor.target;
    }

    /// Returns whether {@code group} is currently editing its target.
    boolean isEditing(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = cursors == null ? null : cursors.get(group);
        return cursor != null && cursor.editing;
    }

    /// Returns the optional custom ring style assigned to {@code group}.
    @Nullable FocusVisualStyle ringStyle(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = cursors == null ? null : cursors.get(group);
        return cursor == null ? null : cursor.ringStyle;
    }

    /// Assigns or clears the custom unclipped focus ring style for {@code group}.
    void setRingStyle(NavigationGroupId group, @Nullable FocusVisualStyle style) {
        runtime.checkThread();
        Objects.requireNonNull(group, "group");
        if (cursors == null && style == null) return;
        GroupCursor cursor = cursorFor(group);
        if (Objects.equals(cursor.ringStyle, style)) return;
        cursor.ringStyle = style;
        if (cursor.target != null && cursor.target.widget().isMounted()) {
            cursor.target.widget().markDirty(DirtyDomain.PAINT);
        }
    }

    /// Collects all live, unblocked group cursors for top-level unclipped focus ring rendering.
    @Unmodifiable List<FocusManager.GroupOverlayRing> activeOverlays() {
        if (cursors == null || cursors.isEmpty()) return List.of();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        var pose = runtime.visualPose();
        @Nullable Widget scope = snapshot == null ? null : owner.trap(snapshot);
        List<FocusManager.GroupOverlayRing> result = new ArrayList<>(cursors.size());
        for (var entry : cursors.entrySet()) {
            GroupCursor cursor = entry.getValue();
            @Nullable FocusTarget target = cursor.target;
            if (target == null || !target.widget().isMounted()) continue;
            if (scope != null && !FocusManager.within(target.widget(), scope)) continue;
            if (snapshot != null && snapshot.isBlocked(target.widget(), target.partId(), pose)) continue;
            result.add(new FocusManager.GroupOverlayRing(entry.getKey(), target, cursor.ringStyle));
        }
        return List.copyOf(result);
    }

    /// Reports whether any bound group cursor is currently editing {@code target}.
    boolean isAnyEditingTarget(FocusTarget target) {
        if (cursors == null) return false;
        for (var cursor : cursors.values()) {
            if (cursor.editing && target.equals(cursor.target)) return true;
        }
        return false;
    }

    /// Moves {@code group}'s independent cursor to {@code target} when unblocked and inside {@code group}.
    boolean requestFocus(NavigationGroupId group, FocusTarget target, FocusOrigin cause) {
        runtime.checkThread();
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(cause, "cause");
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        Widget widget = target.widget();
        if (snapshot == null || !widget.isMounted()
                || !group.equals(FocusManager.navigationGroupOf(widget))
                || snapshot.isBlocked(widget, target.partId(), runtime.visualPose())
                || !owner.enabled(snapshot, widget, target.partId())) {
            return false;
        }
        @Nullable Widget scope = owner.trap(snapshot);
        if (scope != null && !FocusManager.within(widget, scope)) return false;
        GroupCursor cursor = cursorFor(group);
        @Nullable FocusTarget old = cursor.target;
        if (Objects.equals(old, target)) return true;
        if (old != null && cursor.editing) {
            cursor.editing = false;
            cursor.editingSignal.set(false);
            owner.syncEditedPseudoState(old);
        }
        if (old != null && old.widget().isMounted()) old.widget().markDirty(DirtyDomain.PAINT);
        cursor.target = target;
        cursor.guard = widget.mountGuard();
        cursor.targetSignal.set(target);
        widget.markDirty(DirtyDomain.PAINT);
        return true;
    }

    /// Starts editing {@code group}'s current target if it is an unblocked, enabled {@link FocusEditable}.
    boolean enterEditMode(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = cursors == null ? null : cursors.get(group);
        @Nullable FocusTarget target = cursor == null ? null : cursor.target;
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        @Nullable var editable = target == null ? null : target.widget().resolvedFocusEditable();
        if (owner.guarded() || cursor == null || target == null || snapshot == null
                || snapshot.isBlocked(target.widget(), target.partId(), runtime.visualPose())
                || !owner.enabled(snapshot, target.widget(), target.partId())
                || editable == null
                || !editable.supportsEditMode(target.partId())) {
            return false;
        }
        if (!cursor.editing) {
            cursor.editing = true;
            cursor.editingSignal.set(true);
            owner.syncEditedPseudoState(target);
        }
        return true;
    }

    /// Leaves edit mode for {@code group} without disturbing primary focus or other groups.
    boolean exitEditMode(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = cursors == null ? null : cursors.get(group);
        if (cursor == null || !cursor.editing) return false;
        cursor.editing = false;
        cursor.editingSignal.set(false);
        if (cursor.target != null) owner.syncEditedPseudoState(cursor.target);
        return true;
    }

    /// Clears {@code group}'s active cursor; skips widget mutation while tearing down a retiring subtree.
    void clearCursor(NavigationGroupId group, boolean retiring) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = cursors == null ? null : cursors.get(group);
        if (cursor == null || cursor.target == null) return;
        FocusTarget old = cursor.target;
        boolean wasEditing = cursor.editing;
        cursor.target = null;
        cursor.guard = null;
        cursor.editing = false;
        cursor.editingSignal.set(false);
        cursor.targetSignal.set(null);
        if (retiring) return;
        if (wasEditing) owner.syncEditedPseudoState(old);
        if (old.widget().isMounted()) old.widget().markDirty(DirtyDomain.PAINT);
    }

    /// Prunes retired, inert, trap-violating, or reassigned group cursors.
    void validate(HitTestSnapshot snapshot) {
        if (cursors == null) return;
        @Nullable Widget scope = owner.trap(snapshot);
        var pose = runtime.visualPose();
        for (var entry : cursors.entrySet()) {
            GroupCursor cursor = entry.getValue();
            @Nullable FocusTarget target = cursor.target;
            if (target == null) continue;
            Widget w = target.widget();
            if (!w.isMounted() || (cursor.guard != null && !cursor.guard.isAlive())
                    || !FocusManager.isActiveInTree(w)
                    || !entry.getKey().equals(FocusManager.navigationGroupOf(w))
                    || snapshot.isBlocked(w, target.partId(), pose)
                    || !owner.enabled(snapshot, w, target.partId())
                    || (scope != null && !FocusManager.within(w, scope))) {
                clearCursor(entry.getKey(), false);
            }
        }
    }

    /// Clears any group cursors anchored within a branch being unmounted.
    void onUnmount(Widget branch) {
        if (cursors == null) return;
        for (var entry : List.copyOf(cursors.entrySet())) {
            @Nullable FocusTarget target = entry.getValue().target;
            if (target != null && FocusManager.within(target.widget(), branch)) {
                clearCursor(entry.getKey(), true);
            }
        }
    }

    /// Resolves the boundary policy of {@code group}'s root or active target.
    private static FocusBoundaryPolicy boundaryPolicy(NavigationGroupId group, @Nullable FocusTarget target) {
        if (target != null) {
            for (@Nullable Widget w = target.widget(); w != null; w = w.parent()) {
                if (group.equals(w.focusScope().navigationGroup())) {
                    var policy = w.focusScope().boundaryPolicy();
                    return policy == FocusBoundaryPolicy.EXIT_TO_PARENT ? FocusBoundaryPolicy.WRAP : policy;
                }
            }
        }
        return FocusBoundaryPolicy.WRAP;
    }

    /// Sequential traversal restricted strictly to {@code group}.
    boolean move(NavigationGroupId group, int delta, FocusOrigin cause) {
        runtime.checkThread();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        var targets = owner.candidates(snapshot, group, true);
        if (targets.isEmpty()) return false;
        targets.sort(Comparator.comparingLong(FocusManager::rank));
        @Nullable FocusTarget current = target(group);
        int index = current == null ? -1 : targets.indexOf(current);
        int next = index < 0 ? (delta > 0 ? 0 : targets.size() - 1) : index + delta;
        if (boundaryPolicy(group, current) == FocusBoundaryPolicy.CLAMP
                && (next < 0 || next >= targets.size())) {
            return false;
        }
        FocusTarget chosen = targets.get(Math.floorMod(next, targets.size()));
        if (!requestFocus(group, chosen, cause)) return false;
        FocusManager.reveal(snapshot, chosen);
        return true;
    }

    /// Performs 2D spatial navigation restricted strictly to targets belonging to {@code group}.
    boolean moveDirection(NavigationGroupId group, FocusDirection direction, FocusOrigin cause) {
        runtime.checkThread();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        @Nullable FocusTarget current = target(group);
        if (current == null || snapshot.entry(current.widget(), current.partId()) == null
                || snapshot.isBlocked(current.widget(), current.partId(), runtime.visualPose())) {
            return move(group, 1, cause);
        }
        boolean wrap = boundaryPolicy(group, current) == FocusBoundaryPolicy.WRAP;
        @Nullable FocusTarget chosen = owner.findDirectionalTarget(snapshot, current, null, group, wrap, direction, cause);
        if (chosen == null) return false;
        if (chosen == current) return true; // Handled by VirtualFocusHost.
        if (!requestFocus(group, chosen, cause)) return false;
        FocusManager.reveal(snapshot, chosen);
        return true;
    }

    /// Finds the first live, unblocked, non-inert widget declaring or belonging to {@code group}.
    @Nullable Widget findRoot(HitTestSnapshot snapshot, NavigationGroupId group) {
        @Nullable Widget scope = owner.trap(snapshot);
        var pose = runtime.visualPose();
        for (var e : snapshot.entries()) {
            if (e.partId() != null) continue;
            Widget w = e.widget();
            if (scope != null && !FocusManager.within(w, scope)) continue;
            if (!group.equals(w.focusScope().navigationGroup())) continue;
            if (!FocusManager.isInert(w) && FocusManager.isActiveInTree(w) && !snapshot.isBlocked(w, null, pose)) {
                return w;
            }
        }
        return null;
    }
}
