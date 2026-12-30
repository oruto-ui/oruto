package org.glavo.oruto.core.focus;

import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountGuard;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.style.PseudoState;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer navigation over the geometry of the latest accepted frame.
@NotNullByDefault
public final class FocusManager {
    /// A remembered target cannot outlive its mount generation.
    @NotNullByDefault
    private record SavedFocus(FocusTarget target, MountGuard guard, boolean visible) {
        /// Captures the current generation.
        SavedFocus(FocusTarget target, boolean visible) {
            this(target, target.widget().mountGuard(), visible);
        }
    }

    /// Last descendant of each opted-in pane.
    private final IdentityHashMap<Widget, SavedFocus> remembered = new IdentityHashMap<>();
    /// Focus retained during native deactivation.
    private @Nullable SavedFocus suspended;
    /// Cause of the current focus.
    private @Nullable FocusOrigin origin;

    /// Cause of the current focus, absent without focus.
    public @Nullable FocusOrigin currentFocusOrigin() { return origin; }

    /// Whether the current target displays a focus ring.
    public boolean isFocusVisible() { return visible; }

    /// Inertness is inherited independently of disabled styling.
    public static boolean isInert(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w.focusScope().inert()) return true;
        }
        return false;
    }

    /// Owning writer.
    private final UIRuntime runtime;
    /// Narrow host permission for an ancestor surviving a guarded teardown.
    private final BiConsumer<Widget, Boolean> restore;
    /// Current widget or subpart.
    private @Nullable FocusTarget focused;
    /// Captures navigation steps for the current target only.
    private boolean editing;
    /// Keyboard modality survives focus restoration.
    private boolean visible;
    /// Optional host hook for native text connections.
    private @Nullable Runnable focusListener;
    /// Reactive snapshot of contextual values along the active focus chain.
    private final Signal<FocusedValues> focusedValues = Signal.of(FocusedValues.EMPTY);

    /// Returns the current focused-value snapshot on the UI thread.
    public FocusedValues focusedValues() {
        runtime.checkThread();
        return focusedValues.peek();
    }

    /// Exposes the reactive snapshot of contextual values along the active focus chain.
    public ReadableSignal<FocusedValues> focusedValuesSignal() {
        return focusedValues;
    }

    /// Exposes a deduplicated derived signal for a single focused-value key.
    public <T> ReadableSignal<@Nullable T> focusedValueSignal(FocusedValueKey<T> key) {
        Objects.requireNonNull(key, "key");
        return Signal.computed(() -> focusedValues.get().get(key));
    }

    /// Reports whether {@code widget} is currently focused or is an ancestor of the focused widget.
    public boolean isAncestorOrSelfFocused(Widget widget) {
        Objects.requireNonNull(widget, "widget");
        return focused != null && within(focused.widget(), widget);
    }

    /// Recomputes focused values from the focused widget upward (nearest ancestor wins).
    public void refreshFocusedValues() {
        var current = focused;
        FocusedValues next;
        if (current == null || !current.widget().isMounted()) {
            next = FocusedValues.EMPTY;
        } else {
            var resolved = new IdentityHashMap<FocusedValueKey<?>, Object>();
            for (@Nullable Widget w = current.widget(); w != null; w = w.parent()) {
                var local = w.localFocusedValuesMap();
                if (!local.isEmpty()) {
                    for (var entry : local.entrySet()) {
                        resolved.putIfAbsent(entry.getKey(), entry.getValue());
                    }
                }
            }
            next = FocusedValues.snapshot(resolved);
        }
        if (!next.equals(focusedValues.peek())) {
            focusedValues.set(next);
        }
    }

    /// Replaces the surface listener notified after a focus transition.
    public void setFocusListener(@Nullable Runnable listener) {
        runtime.checkThread();
        focusListener = listener;
    }

    /// Connects a runtime and its internal restoration path.
    public FocusManager(UIRuntime runtime, BiConsumer<Widget, Boolean> restore) {
        this.runtime = Objects.requireNonNull(runtime);
        this.restore = Objects.requireNonNull(restore);
    }

    /// Current logical focus, absent after the focused mount retires.
    public @Nullable FocusTarget currentFocus() {
        runtime.checkThread();
        return focused;
    }

    /// Whether navigation steps currently edit the focused value.
    public boolean isEditing() {
        runtime.checkThread();
        return editing;
    }

    /// Starts editing an enabled, unblocked target that accepts adjustments.
    public boolean enterEditMode() {
        runtime.checkThread();
        @Nullable var target = focused;
        @Nullable var snapshot = runtime.lastHitTestSnapshot();
        if (guarded() || target == null || snapshot == null
                || snapshot.isBlocked(target.widget(), target.partId(), runtime.visualPose())
                || !enabled(snapshot, target.widget(), target.partId())
                || !(target.widget() instanceof FocusEditable editable)
                || !editable.supportsEditMode(target.partId())) return false;
        if (!editing) {
            setEditing(target, true);
            if (focusListener != null) focusListener.run();
        }
        return true;
    }

    /// Leaves edit mode without moving focus.
    public boolean exitEditMode() {
        runtime.checkThread();
        if (!editing) return false;
        setEditing(Objects.requireNonNull(focused), false);
        if (focusListener != null) focusListener.run();
        return true;
    }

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

    /// Snapshot of one active group cursor overlay ring rendered in the unclipped top overlay.
    @NotNullByDefault
    public record GroupOverlayRing(NavigationGroupId group, FocusTarget target, @Nullable FocusVisualStyle style) {}

    /// Lazy registry of active navigation group cursors ({@code null} when no group is used).
    private @Nullable Map<NavigationGroupId, GroupCursor> groupCursors;

    /// Returns the nearest ancestor (including {@code widget}) declaring a {@link NavigationGroupId}, or {@code null}.
    public static @Nullable NavigationGroupId navigationGroupOf(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            @Nullable NavigationGroupId group = w.focusScope().navigationGroup();
            if (group != null) return group;
        }
        return null;
    }

    /// Returns the existing cursor for {@code group}, or allocates one lazily.
    private GroupCursor cursorFor(NavigationGroupId group) {
        if (groupCursors == null) groupCursors = new LinkedHashMap<>();
        return groupCursors.computeIfAbsent(group, _ -> new GroupCursor());
    }

    /// Returns the reactive target signal for {@code group}.
    public ReadableSignal<@Nullable FocusTarget> groupTargetSignal(NavigationGroupId group) {
        runtime.checkThread();
        return cursorFor(Objects.requireNonNull(group, "group")).targetSignal;
    }

    /// Returns the reactive edit-mode signal for {@code group}.
    public ReadableBooleanSignal groupEditingSignal(NavigationGroupId group) {
        runtime.checkThread();
        return cursorFor(Objects.requireNonNull(group, "group")).editingSignal;
    }

    /// Returns the active cursor target for {@code group}, or {@code null}.
    public @Nullable FocusTarget groupTarget(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = groupCursors == null ? null : groupCursors.get(group);
        return cursor == null ? null : cursor.target;
    }

    /// Returns whether {@code group} is currently editing its target.
    public boolean isGroupEditing(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = groupCursors == null ? null : groupCursors.get(group);
        return cursor != null && cursor.editing;
    }

    /// Returns the optional custom ring style assigned to {@code group}.
    public @Nullable FocusVisualStyle groupRingStyle(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = groupCursors == null ? null : groupCursors.get(group);
        return cursor == null ? null : cursor.ringStyle;
    }

    /// Assigns or clears the custom unclipped focus ring style for {@code group}.
    public void setGroupRingStyle(NavigationGroupId group, @Nullable FocusVisualStyle style) {
        runtime.checkThread();
        Objects.requireNonNull(group, "group");
        if (groupCursors == null && style == null) return;
        GroupCursor cursor = cursorFor(group);
        if (Objects.equals(cursor.ringStyle, style)) return;
        cursor.ringStyle = style;
        if (cursor.target != null && cursor.target.widget().isMounted()) {
            cursor.target.widget().markDirty(DirtyDomain.PAINT);
        }
    }

    /// Collects all live, unblocked group cursors for top-level unclipped focus ring rendering.
    public @Unmodifiable List<GroupOverlayRing> activeGroupOverlays() {
        if (groupCursors == null || groupCursors.isEmpty()) return List.of();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        var pose = runtime.visualPose();
        @Nullable Widget scope = snapshot == null ? null : trap(snapshot);
        List<GroupOverlayRing> result = new ArrayList<>(groupCursors.size());
        for (var entry : groupCursors.entrySet()) {
            GroupCursor cursor = entry.getValue();
            @Nullable FocusTarget target = cursor.target;
            if (target == null || !target.widget().isMounted()) continue;
            if (scope != null && !within(target.widget(), scope)) continue;
            if (snapshot != null && snapshot.isBlocked(target.widget(), target.partId(), pose)) continue;
            result.add(new GroupOverlayRing(entry.getKey(), target, cursor.ringStyle));
        }
        return List.copyOf(result);
    }

    /// Reports whether any bound group cursor is currently editing {@code target}.
    private boolean isAnyGroupEditingTarget(FocusTarget target) {
        if (groupCursors == null) return false;
        for (var cursor : groupCursors.values()) {
            if (cursor.editing && target.equals(cursor.target)) return true;
        }
        return false;
    }

    /// Synchronizes {@link PseudoState#EDITED} on {@code target} without clobbering overlapping owners.
    private void syncEditedPseudoState(FocusTarget target) {
        boolean shouldEdit = (editing && target.equals(focused)) || isAnyGroupEditingTarget(target);
        var widget = target.widget();
        if (!widget.isMounted()) return;
        if (target.partId() != null && widget instanceof Control<?, ?> control) {
            control.setPartPseudoState(target.partId(), PseudoState.EDITED, shouldEdit);
        } else {
            widget.setPseudoState(PseudoState.EDITED, shouldEdit);
            widget.markDirty(DirtyDomain.PAINT);
            widget.markDirty(DirtyDomain.SEMANTICS);
        }
    }

    /// Updates the active part before notifying focus observers without clobbering group edit states.
    private void setEditing(FocusTarget target, boolean active) {
        editing = active;
        syncEditedPseudoState(target);
    }

    /// Moves {@code group}'s independent cursor to {@code target} when unblocked and inside {@code group}.
    public boolean requestGroupFocus(NavigationGroupId group, FocusTarget target, FocusOrigin cause) {
        runtime.checkThread();
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(cause, "cause");
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        Widget widget = target.widget();
        if (snapshot == null || !widget.isMounted()
                || !group.equals(navigationGroupOf(widget))
                || snapshot.isBlocked(widget, target.partId(), runtime.visualPose())
                || !enabled(snapshot, widget, target.partId())) {
            return false;
        }
        @Nullable Widget scope = trap(snapshot);
        if (scope != null && !within(widget, scope)) return false;
        GroupCursor cursor = cursorFor(group);
        @Nullable FocusTarget old = cursor.target;
        if (Objects.equals(old, target)) return true;
        if (old != null && cursor.editing) {
            cursor.editing = false;
            cursor.editingSignal.set(false);
            syncEditedPseudoState(old);
        }
        if (old != null && old.widget().isMounted()) old.widget().markDirty(DirtyDomain.PAINT);
        cursor.target = target;
        cursor.guard = widget.mountGuard();
        cursor.targetSignal.set(target);
        widget.markDirty(DirtyDomain.PAINT);
        return true;
    }

    /// Starts editing {@code group}'s current target if it is an unblocked, enabled {@link FocusEditable}.
    public boolean enterGroupEditMode(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = groupCursors == null ? null : groupCursors.get(group);
        @Nullable FocusTarget target = cursor == null ? null : cursor.target;
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (guarded() || cursor == null || target == null || snapshot == null
                || snapshot.isBlocked(target.widget(), target.partId(), runtime.visualPose())
                || !enabled(snapshot, target.widget(), target.partId())
                || !(target.widget() instanceof FocusEditable editable)
                || !editable.supportsEditMode(target.partId())) {
            return false;
        }
        if (!cursor.editing) {
            cursor.editing = true;
            cursor.editingSignal.set(true);
            syncEditedPseudoState(target);
        }
        return true;
    }

    /// Leaves edit mode for {@code group} without disturbing primary focus or other groups.
    public boolean exitGroupEditMode(NavigationGroupId group) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = groupCursors == null ? null : groupCursors.get(group);
        if (cursor == null || !cursor.editing) return false;
        cursor.editing = false;
        cursor.editingSignal.set(false);
        if (cursor.target != null) syncEditedPseudoState(cursor.target);
        return true;
    }

    /// Clears {@code group}'s active cursor and releases its edit state safely.
    public void clearGroupCursor(NavigationGroupId group) {
        clearGroupCursor(group, false);
    }

    /// Clears {@code group}'s active cursor; skips widget mutation while tearing down a retiring subtree.
    private void clearGroupCursor(NavigationGroupId group, boolean retiring) {
        runtime.checkThread();
        @Nullable GroupCursor cursor = groupCursors == null ? null : groupCursors.get(group);
        if (cursor == null || cursor.target == null) return;
        FocusTarget old = cursor.target;
        boolean wasEditing = cursor.editing;
        cursor.target = null;
        cursor.guard = null;
        cursor.editing = false;
        cursor.editingSignal.set(false);
        cursor.targetSignal.set(null);
        if (retiring) return;
        if (wasEditing) syncEditedPseudoState(old);
        if (old.widget().isMounted()) old.widget().markDirty(DirtyDomain.PAINT);
    }

    /// Validates all active group cursors against the latest or supplied hit snapshot.
    public void validateGroupCursors() {
        if (groupCursors == null) return;
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot != null) validateGroupCursors(snapshot);
    }

    /// Prunes retired, inert, unblocked-trap-violating, or reassigned group cursors.
    public void validateGroupCursors(HitTestSnapshot snapshot) {
        if (groupCursors == null) return;
        @Nullable Widget scope = trap(snapshot);
        var pose = runtime.visualPose();
        for (var entry : groupCursors.entrySet()) {
            GroupCursor cursor = entry.getValue();
            @Nullable FocusTarget target = cursor.target;
            if (target == null) continue;
            Widget w = target.widget();
            if (!w.isMounted() || (cursor.guard != null && !cursor.guard.isAlive())
                    || !isActiveInTree(w)
                    || !entry.getKey().equals(navigationGroupOf(w))
                    || snapshot.isBlocked(w, target.partId(), pose)
                    || !enabled(snapshot, w, target.partId())
                    || (scope != null && !within(w, scope))) {
                clearGroupCursor(entry.getKey());
            }
        }
    }

    /// Collects live, unblocked focusable candidates belonging strictly to {@code group}.
    private List<FocusTarget> groupCandidates(HitTestSnapshot snapshot, NavigationGroupId group, boolean sequential) {
        @Nullable Widget scope = trap(snapshot);
        var result = new ArrayList<FocusTarget>();
        var pose = runtime.visualPose();
        for (var e : snapshot.documentEntries()) {
            Widget w = e.widget();
            if (!group.equals(navigationGroupOf(w))) continue;
            if (scope != null && !within(w, scope)) continue;
            if (sequential && (w.focusScope().tabIndex() < 0 || !w.isTabStop(e.partId()))) continue;
            if (e.worldBounds().isEmpty() || !enabled(snapshot, w, e.partId())
                    || snapshot.isBlocked(w, e.partId(), pose)) continue;
            boolean isVisible = snapshot.hasVisualTransforms()
                    ? !Objects.requireNonNull(snapshot.visualClippedBounds(w, e.partId(), pose)).isEmpty()
                    : e.worldBounds().intersects(e.clipBounds());
            if (isVisible || scrollable(w)) {
                result.add(new FocusTarget(w, e.partId()));
            }
        }
        return result;
    }

    /// Resolves the boundary policy of {@code group}'s root or active target.
    private FocusBoundaryPolicy groupBoundaryPolicy(NavigationGroupId group, @Nullable FocusTarget target) {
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

    /// Moves {@code group}'s cursor forward in document/tab order.
    public boolean moveGroupFocusNext(NavigationGroupId group, FocusOrigin cause) {
        return moveGroup(group, 1, cause);
    }

    /// Moves {@code group}'s cursor backward in document/tab order.
    public boolean moveGroupFocusPrevious(NavigationGroupId group, FocusOrigin cause) {
        return moveGroup(group, -1, cause);
    }

    /// Sequential traversal restricted strictly to {@code group}.
    private boolean moveGroup(NavigationGroupId group, int delta, FocusOrigin cause) {
        runtime.checkThread();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        var targets = groupCandidates(snapshot, group, true);
        if (targets.isEmpty()) return false;
        targets.sort(Comparator.comparingLong(FocusManager::rank));
        @Nullable FocusTarget current = groupTarget(group);
        int index = current == null ? -1 : targets.indexOf(current);
        int next = index < 0 ? (delta > 0 ? 0 : targets.size() - 1) : index + delta;
        if (groupBoundaryPolicy(group, current) == FocusBoundaryPolicy.CLAMP
                && (next < 0 || next >= targets.size())) {
            return false;
        }
        FocusTarget chosen = targets.get(Math.floorMod(next, targets.size()));
        if (!requestGroupFocus(group, chosen, cause)) return false;
        reveal(snapshot, chosen);
        return true;
    }

    /// Performs 2D spatial navigation restricted strictly to targets belonging to {@code group}.
    public boolean moveGroupFocusDirection(NavigationGroupId group, FocusDirection direction, FocusOrigin cause) {
        runtime.checkThread();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        @Nullable FocusTarget current = groupTarget(group);
        if (current == null || snapshot.entry(current.widget(), current.partId()) == null
                || snapshot.isBlocked(current.widget(), current.partId(), runtime.visualPose())) {
            return moveGroupFocusNext(group, cause);
        }
        var pose = runtime.visualPose();
        var originBounds = Objects.requireNonNull(snapshot.visualBounds(current.widget(), current.partId(), pose));
        boolean wrap = groupBoundaryPolicy(group, current) == FocusBoundaryPolicy.WRAP;
        double edge = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget wrapped = null;
        double best = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget chosen = null;
        for (var candidate : groupCandidates(snapshot, group, false)) {
            if (candidate.equals(current) || candidate.widget() instanceof VirtualListWidget<?>) continue;
            var r = Objects.requireNonNull(snapshot.visualBounds(candidate.widget(), candidate.partId(), pose));
            double dx = r.centerX() - originBounds.centerX();
            double dy = r.centerY() - originBounds.centerY();
            double forward = switch (direction) {
                case LEFT -> -dx;
                case RIGHT -> dx;
                case UP -> -dy;
                case DOWN -> dy;
            };
            if (forward <= 0) {
                if (wrap && forward < edge) {
                    edge = forward;
                    wrapped = candidate;
                }
                continue;
            }
            double side = direction == FocusDirection.UP || direction == FocusDirection.DOWN ? dx : dy;
            double score = forward * forward + 4 * side * side;
            if (score < best) {
                best = score;
                chosen = candidate;
            }
        }
        if (chosen == null) chosen = wrapped;
        if (chosen == null || !requestGroupFocus(group, chosen, cause)) return false;
        reveal(snapshot, chosen);
        return true;
    }

    /// Finds the first live, unblocked, non-inert widget declaring or belonging to {@code group}.
    public @Nullable Widget findGroupRoot(HitTestSnapshot snapshot, NavigationGroupId group) {
        @Nullable Widget scope = trap(snapshot);
        var pose = runtime.visualPose();
        for (var e : snapshot.entries()) {
            if (e.partId() != null) continue;
            Widget w = e.widget();
            if (scope != null && !within(w, scope)) continue;
            if (!group.equals(w.focusScope().navigationGroup())) continue;
            if (!isInert(w) && isActiveInTree(w) && !snapshot.isBlocked(w, null, pose)) return w;
        }
        return null;
    }

    /// Includes the ancestor itself.
    private static boolean within(Widget widget, Widget ancestor) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w == ancestor) return true;
        }
        return false;
    }

    /// The topmost unblocked trap governs traversal, falling back to an enclosing trap on focus.
    private @Nullable Widget trap(HitTestSnapshot snapshot) {
        return trap(snapshot, null);
    }

    /// Resolves the active trap, optionally ignoring a branch that is currently unmounting.
    private @Nullable Widget trap(HitTestSnapshot snapshot, @Nullable Widget ignoredBranch) {
        var pose = runtime.visualPose();
        var entries = snapshot.entries();
        for (int i = entries.size() - 1; i >= 0; i--) {
            var e = entries.get(i);
            if (ignoredBranch != null && within(e.widget(), ignoredBranch)) continue;
            if (e.partId() == null && e.widget().focusScope().trapFocus() && !isInert(e.widget())
                    && !(ignoredBranch == null ? snapshot.isBlocked(e.widget(), null, pose)
                            : snapshot.isBlockedIgnoring(e.widget(), null, ignoredBranch, pose))) {
                return e.widget();
            }
        }
        if (focused != null && (ignoredBranch == null || !within(focused.widget(), ignoredBranch))
                && !(ignoredBranch == null ? snapshot.isBlocked(focused.widget(), focused.partId(), pose)
                        : snapshot.isBlockedIgnoring(focused.widget(), focused.partId(), ignoredBranch, pose))) {
            for (@Nullable Widget w = focused.widget(); w != null; w = w.parent()) {
                if (w.focusScope().trapFocus() && !isInert(w)) return w;
            }
        }
        return null;
    }

    /// Reports whether {@code widget} is reachable from its root via {@link Widget#activeChildren()}.
    private static boolean isActiveInTree(Widget widget) {
        for (Widget cur = widget; cur.parent() != null; cur = cur.parent()) {
            if (!cur.parent().activeChildren().contains(cur)) return false;
        }
        return true;
    }

    /// Tests the part's own focus policy, independently of the host's.
    private boolean enabled(HitTestSnapshot snapshot, Widget widget, @Nullable PartId part) {
        if (isInert(widget) || !isActiveInTree(widget)) return false;
        if (part == null) return widget.isFocusable();
        @Nullable SubPart descriptor = snapshot.part(widget, part);
        return descriptor != null && descriptor.focusable();
    }

    /// Applies modality to a single focus target.
    private static void flags(FocusTarget target, boolean active, boolean keyboard) {
        Widget widget = target.widget();
        @Nullable PartId part = target.partId();
        if (part != null && widget instanceof Control<?, ?> control) {
            control.setPartPseudoState(part, PseudoState.FOCUSED, active);
            control.setPartPseudoState(part, PseudoState.FOCUS_VISIBLE, active && keyboard);
        } else {
            widget.setPseudoState(PseudoState.FOCUSED, active);
            widget.setPseudoState(PseudoState.FOCUS_VISIBLE, active && keyboard);
        }
        widget.markDirty(DirtyDomain.SEMANTICS);
    }

    /// Retains the original pointer versus keyboard entry point.
    public boolean requestFocus(FocusTarget target, boolean keyboardOrigin) {
        return requestFocus(target, keyboardOrigin ? FocusOrigin.KEYBOARD : FocusOrigin.POINTER);
    }

    /// Requests focus with the default ring policy for the cause.
    public boolean requestFocus(FocusTarget target, FocusOrigin cause) {
        return requestFocus(target, cause, cause.showsFocusRing());
    }

    /// Restores an explicit ring policy while enforcing current barriers.
    public boolean requestFocus(FocusTarget target, FocusOrigin cause, boolean ring) {
        Objects.requireNonNull(cause);
        var snapshot = runtime.lastHitTestSnapshot();
        Widget widget = target.widget();
        if (snapshot == null || !widget.isMounted() || snapshot.isBlocked(widget, target.partId(), runtime.visualPose())
                || !enabled(snapshot, widget, target.partId())) return false;
        var scope = trap(snapshot);
        if (scope != null && !within(widget, scope)) return false;
        suspended = null;
        if (!target.equals(focused) || cause != origin || ring != visible) change(target, cause, ring, false);
        return true;
    }

    /// Captures the bubbling route before reconciliation severs any parent links.
    private static @Unmodifiable List<Widget> route(@Nullable FocusTarget target) {
        if (target == null) return List.of();
        var nodes = new ArrayList<Widget>();
        for (@Nullable Widget w = target.widget(); w != null; w = w.parent()) nodes.add(w);
        return List.copyOf(nodes);
    }

    /// Defer reactive cleanup when a slot is retired by layout.
    void resetHandle(FocusHandle handle) {
        if (runtime.isClosed() || !guarded()) handle.update(false, false, false);
        else runtime.scheduleAfterCommit(() -> {
            if (handle.owner() == null) handle.update(false, false, false);
        });
    }

    /// Focus observers may only write state outside the publication barrier.
    private boolean guarded() {
        return switch (runtime.currentPhase()) {
            case IDLE, EVENT_BATCH, POST_COMMIT_EFFECTS -> false;
            default -> true;
        };
    }

    /// Brings a newly attached handle up to date.
    void sync(Widget widget) {
        var handle = widget.focusHandle();
        if (handle == null) return;
        boolean direct = focused != null && focused.widget() == widget;
        handle.update(direct, (widget.pseudoStateMask() & PseudoState.FOCUS_WITHIN.mask()) != 0, direct && visible);
    }

    /// Updates the distinct route prefixes and direct targets before notifying observers.
    private void change(@Nullable FocusTarget next, FocusOrigin cause, boolean ring, boolean retiring) {
        var old = focused;
        var from = route(old);
        var to = route(next);
        boolean moved = !Objects.equals(old, next);
        int left = from.size(), right = to.size();
        while (left > 0 && right > 0 && from.get(left - 1) == to.get(right - 1)) {
            left--;
            right--;
        }
        boolean guarded = guarded();
        if (old != null && moved && editing) {
            // Retiring mounts clear transient widget and part states during teardown.
            if (retiring) editing = false;
            else setEditing(old, false);
        }
        if (old != null && moved && !retiring) flags(old, false, false);
        if (next != null) {
            if (retiring) restore.accept(next.widget(), ring);
            else flags(next, true, ring);
        }
        focused = next;
        origin = next == null ? null : cause;
        visible = next != null && ring;
        if (next != null) {
            for (var node : to) {
                if (node.focusScope().rememberLastFocus() && !(retiring && node == next.widget())) {
                    remembered.put(node, new SavedFocus(next, ring));
                }
            }
        }
        int exits = left, entries = right;
        Runnable notify = () -> {
            refreshFocusedValues();
            for (int i = 0; i < exits; i++) {
                var node = from.get(i);
                if (!guarded || node.isMounted() && (focused == null || !within(focused.widget(), node)))
                    node.setPseudoState(PseudoState.FOCUS_WITHIN, false);
            }
            for (int i = 0; i < entries; i++) {
                var node = to.get(i);
                if (!guarded || node.isMounted()) node.setPseudoState(PseudoState.FOCUS_WITHIN, true);
            }
            for (var node : from) if ((!guarded || node.isMounted()) && node.focusHandle() != null) sync(node);
            for (var node : to) if ((!guarded || node.isMounted()) && node.focusHandle() != null) sync(node);
            if (moved && old != null && old.widget() instanceof TextInputClient field) field.focusLost();
            if (focusListener != null) focusListener.run();
            if (!moved) return;
            if (old != null) {
                if (!guarded || old.widget().isMounted()) {
                    old.widget().deliverFocus(new FocusEvent(FocusEventKind.BLUR, old, next, cause));
                }
                var out = new FocusEvent(FocusEventKind.FOCUS_OUT, old, next, cause);
                for (var node : from) if (!guarded || node.isMounted()) node.deliverFocus(out);
            }
            if (next != null) {
                if (!guarded || next.widget().isMounted()) {
                    next.widget().deliverFocus(new FocusEvent(FocusEventKind.FOCUS, next, old, cause));
                }
                var in = new FocusEvent(FocusEventKind.FOCUS_IN, next, old, cause);
                for (var node : to) if (!guarded || node.isMounted()) node.deliverFocus(in);
            }
        };
        if (guarded) runtime.scheduleAfterCommit(notify);
        else notify.run();
    }

    /// Ends composition and clears logical focus.
    public void clearFocus() {
        runtime.checkThread();
        if (focused != null) change(null, Objects.requireNonNull(origin), false, false);
    }

    /// Deactivates the editor without losing its restoration point.
    public void suspendWindowFocus() {
        suspended = focused == null ? null : new SavedFocus(focused, visible);
        clearFocus();
    }

    /// Restores once, unless another target has already taken focus.
    public boolean restoreWindowFocus() {
        var saved = suspended;
        suspended = null;
        return focused == null && saved != null && saved.guard().isAlive()
                && requestFocus(saved.target(), FocusOrigin.WINDOW_RESTORE, saved.visible());
    }

    /// Drops focus when the published tree no longer accepts the existing target.
    public void validateFocus() {
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot != null) validateFocus(snapshot);
    }

    /// Drops focus against a candidate or published hit snapshot.
    public void validateFocus(HitTestSnapshot snapshot) {
        if (groupCursors != null) validateGroupCursors(snapshot);
        if (focused == null) return;
        var widget = focused.widget();
        @Nullable Widget scope = trap(snapshot);
        if (!isActiveInTree(widget) || snapshot.isBlocked(widget, focused.partId(), runtime.visualPose())
                || !enabled(snapshot, widget, focused.partId())
                || scope != null && !within(widget, scope)) {
            clearFocus();
        }
    }

    /// Retires an entire branch at once so focus cannot briefly land on another dying ancestor.
    public void onUnmount(Widget branch) {
        runtime.checkThread();
        if (groupCursors != null) {
            for (var entry : List.copyOf(groupCursors.entrySet())) {
                @Nullable FocusTarget target = entry.getValue().target;
                if (target != null && within(target.widget(), branch)) {
                    clearGroupCursor(entry.getKey(), true);
                }
            }
        }
        remembered.entrySet().removeIf(entry -> within(entry.getKey(), branch)
                || within(entry.getValue().target().widget(), branch));
        if (suspended != null && within(suspended.target().widget(), branch)) suspended = null;
        if (focused == null || !within(focused.widget(), branch)) return;
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        @Nullable Widget scope = snapshot == null ? null : trap(snapshot, branch);
        for (@Nullable Widget parent = branch.parent(); parent != null; parent = parent.parent()) {
            if (!parent.isFocusable() || !parent.isMounted()) continue;
            if (scope != null && !within(parent, scope)) continue;
            if (snapshot != null && snapshot.entry(parent, null) != null
                    && snapshot.isBlockedIgnoring(parent, null, branch, runtime.visualPose())) continue;
            boolean disabled = false;
            for (@Nullable Widget p = parent; p != null; p = p.parent()) disabled |= p.isDisabled();
            if (disabled || isInert(parent)) continue;
            change(new FocusTarget(parent), Objects.requireNonNull(origin), visible, true);
            return;
        }
        change(null, Objects.requireNonNull(origin), false, true);
    }

    /// Enters a scope through a remembered, preferred or first sequential target.
    public boolean focusInitial(@Nullable Widget root, FocusOrigin cause) {
        var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        if (root != null && root.focusScope().rememberLastFocus()) {
            var saved = remembered.get(root);
            if (saved != null && saved.guard().isAlive() && within(saved.target().widget(), root)
                    && requestFocus(saved.target(), cause, saved.visible() || cause.showsFocusRing())) return true;
        }
        var options = candidates(snapshot, false);
        options.removeIf(t -> root != null && !within(t.widget(), root));
        for (var t : options) if (t.widget().focusScope().autoFocus()) return requestFocus(t, cause);
        options.removeIf(t -> t.widget().focusScope().tabIndex() < 0 || !t.widget().isTabStop(t.partId()));
        options.sort(Comparator.comparingLong(FocusManager::rank));
        return !options.isEmpty() && requestFocus(options.getFirst(), cause);
    }

    /// Selects live, visible targets in the active scope.
    private List<FocusTarget> candidates(HitTestSnapshot snapshot, boolean sequential) {
        @Nullable Widget scope = trap(snapshot);
        var result = new ArrayList<FocusTarget>();
        var pose = runtime.visualPose();
        for (var e : snapshot.documentEntries()) {
            Widget w = e.widget();
            if (scope != null && !within(w, scope) || sequential && (w.focusScope().tabIndex() < 0 || !w.isTabStop(e.partId()))) continue;
            if (e.worldBounds().isEmpty() || !enabled(snapshot, w, e.partId())
                    || snapshot.isBlocked(w, e.partId(), pose)) continue;
            boolean visible = snapshot.hasVisualTransforms()
                    ? !Objects.requireNonNull(snapshot.visualClippedBounds(w, e.partId(), pose)).isEmpty()
                    : e.worldBounds().intersects(e.clipBounds());
            if (visible || scrollable(w)) {
                result.add(new FocusTarget(w, e.partId()));
            }
        }
        return result;
    }

    /// Positive tab indices precede the default document order.
    private static long rank(FocusTarget target) {
        int index = target.widget().focusScope().tabIndex();
        return index == 0 ? Long.MAX_VALUE : index;
    }

    /// Moves forward in stable keyboard order.
    public boolean moveFocusNext() { return moveFocusNext(FocusOrigin.KEYBOARD); }

    /// Moves backward in stable keyboard order.
    public boolean moveFocusPrevious() { return moveFocusPrevious(FocusOrigin.KEYBOARD); }

    /// Moves forward with an explicit source.
    public boolean moveFocusNext(FocusOrigin cause) { return move(1, cause); }

    /// Moves backward with an explicit source.
    public boolean moveFocusPrevious(FocusOrigin cause) { return move(-1, cause); }

    /// Ordinary scopes let traversal reach the enclosing boundary.
    private @Nullable Widget boundary() {
        for (@Nullable Widget w = focused == null ? null : focused.widget(); w != null; w = w.parent()) {
            if (w.focusScope().boundaryPolicy() != FocusBoundaryPolicy.EXIT_TO_PARENT || w.focusScope().trapFocus()) return w;
        }
        return null;
    }

    /// Traverses sequential stops inside the active boundary.
    private boolean move(int delta, FocusOrigin cause) {
        var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        var targets = candidates(snapshot, true);
        var scope = boundary();
        if (scope != null) targets.removeIf(t -> !within(t.widget(), scope));
        if (targets.isEmpty()) return false;
        targets.sort(Comparator.comparingLong(FocusManager::rank));
        int index = targets.indexOf(focused);
        int next = index < 0 ? (delta > 0 ? 0 : targets.size() - 1) : index + delta;
        if (scope != null && scope.focusScope().boundaryPolicy() == FocusBoundaryPolicy.CLAMP
                && (next < 0 || next >= targets.size())) return false;
        return moveTo(snapshot, targets.get(Math.floorMod(next, targets.size())), cause);
    }

    /// Moves spatially by keyboard.
    public boolean moveFocusDirection(FocusDirection direction) {
        return moveFocusDirection(direction, FocusOrigin.KEYBOARD);
    }

    /// Checks explicit links and virtual neighbors before geometric scoring.
    public boolean moveFocusDirection(FocusDirection direction, FocusOrigin cause) {
        var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null || focused == null) return moveFocusNext(cause);
        var widget = focused.widget();
        var current = snapshot.entry(widget, focused.partId());
        if (current == null || snapshot.isBlocked(widget, focused.partId(), runtime.visualPose())) return moveFocusNext(cause);
        var scope = boundary();
        var links = widget.focusNeighbors();
        if (links != null) {
            var link = switch (direction) {
                case UP -> links.up();
                case DOWN -> links.down();
                case LEFT -> links.left();
                case RIGHT -> links.right();
            };
            var neighbor = link == null ? null : link.owner();
            if (neighbor != null && (scope == null || within(neighbor, scope))
                    && moveTo(snapshot, new FocusTarget(neighbor), cause)) return true;
        }
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w instanceof VirtualFocusHost host && host.moveVirtualFocus(direction, cause)) return true;
            if (w == scope) break;
        }
        var pose = runtime.visualPose();
        var origin = Objects.requireNonNull(snapshot.visualBounds(widget, focused.partId(), pose));
        double edge = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget wrapped = null;
        double best = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget chosen = null;
        for (var candidate : candidates(snapshot, false)) {
            if (candidate.equals(focused) || scope != null && !within(candidate.widget(), scope)
                    || candidate.widget() instanceof VirtualListWidget<?>) continue;
            var r = Objects.requireNonNull(snapshot.visualBounds(candidate.widget(), candidate.partId(), pose));
            double dx = r.centerX() - origin.centerX(), dy = r.centerY() - origin.centerY();
            double forward = switch (direction) {
                case LEFT -> -dx;
                case RIGHT -> dx;
                case UP -> -dy;
                case DOWN -> dy;
            };
            if (forward <= 0) {
                if (scope != null && scope.focusScope().boundaryPolicy() == FocusBoundaryPolicy.WRAP && forward < edge) {
                    edge = forward;
                    wrapped = candidate;
                }
                continue;
            }
            double side = direction == FocusDirection.UP || direction == FocusDirection.DOWN ? dx : dy;
            double score = forward * forward + 4 * side * side;
            if (score < best) {
                best = score;
                chosen = candidate;
            }
        }
        if (chosen == null) chosen = wrapped;
        return chosen != null && moveTo(snapshot, chosen, cause);
    }

    /// Only traversal scrolls. Programmatic restoration preserves explicit offsets.
    private boolean moveTo(HitTestSnapshot snapshot, FocusTarget target, FocusOrigin cause) {
        if (!requestFocus(target, cause)) return false;
        reveal(snapshot, target);
        return true;
    }

    /// Routes unfocused intents to the active trap before the application root.
    public @Nullable Widget navigationRoot(HitTestSnapshot snapshot) {
        @Nullable var scope = trap(snapshot);
        return scope == null ? runtime.root() : scope;
    }

    /// Offscreen mounted descendants can be revealed by focus traversal.
    private static boolean scrollable(Widget widget) {
        for (@Nullable var p = widget.parent(); p != null; p = p.parent()) {
            if (p instanceof ScrollableViewport || p instanceof VirtualFocusHost) return true;
        }
        return false;
    }

    /// Scrolls nested viewports from inside out via the bubbling bring-into-view protocol.
    private static void reveal(HitTestSnapshot snapshot, FocusTarget target) {
        Widget widget = target.widget();
        if (!widget.isMounted()) return;
        @Nullable var part = target.partId() == null ? null : snapshot.part(widget, target.partId());
        var options = part == null
                ? BringIntoViewOptions.MINIMAL_INSTANT
                : BringIntoViewOptions.MINIMAL_INSTANT.withTargetRect(part.localBounds());
        widget.bringIntoView(options);
    }
}
