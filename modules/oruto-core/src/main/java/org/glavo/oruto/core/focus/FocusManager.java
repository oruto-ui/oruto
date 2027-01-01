package org.glavo.oruto.core.focus;

import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountGuard;
import java.util.IdentityHashMap;
import org.jetbrains.annotations.Unmodifiable;
import org.glavo.oruto.core.scroll.BringIntoViewOptions;
import org.glavo.oruto.core.scroll.ScrollableViewport;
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
    /// Most recent live focus target inside a {@link FocusScopeRole#PRIMARY} scope.
    private @Nullable SavedFocus lastPrimaryFocus;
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

    /// Resolves the effective {@link FocusPolicy} by walking ancestors until a non-{@code INHERIT} value is found.
    public static FocusPolicy effectiveFocusPolicy(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            FocusPolicy policy = w.focusScope().focusPolicy();
            if (policy != FocusPolicy.INHERIT) return policy;
        }
        return FocusPolicy.STANDARD;
    }

    /// Resolves the effective {@link FocusScopeRole} by walking ancestors until a non-{@code INHERIT} value is found.
    public static FocusScopeRole effectiveScopeRole(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            FocusScopeRole role = w.focusScope().role();
            if (role != FocusScopeRole.INHERIT) return role;
        }
        return FocusScopeRole.PRIMARY;
    }

    /// Reports whether pointer presses on {@code widget} must preserve existing keyboard focus.
    public static boolean preservesFocusOnPointerDown(Widget widget) {
        FocusPolicy policy = effectiveFocusPolicy(widget);
        return policy == FocusPolicy.KEYBOARD_ONLY
                || policy == FocusPolicy.NEVER_ACTIVATE
                || effectiveScopeRole(widget) == FocusScopeRole.AUXILIARY;
    }

    /// Reports whether {@code widget} or any ancestor omits its subtree from sequential {@code Tab} order.
    private static boolean hasTabNavigationNone(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w.focusScope().tabNavigation() == TabNavigationMode.NONE) return true;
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
    /// Host hooks notified after a focus or edit-mode transition.
    private final java.util.List<Runnable> focusListeners = new java.util.ArrayList<>(2);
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

    /// Recomputes focused values from the focused widget upward (nearest ancestor wins;
    /// {@link FocusedValues#GAMEPAD_HINTS} merges additively with innermost winning per trigger).
    /// When the current focus lies inside an {@link FocusScopeRole#AUXILIARY} scope, missing keys
    /// fall back to {@link #lastPrimaryFocus()}'s ancestor chain so workspace commands stay active.
    public void refreshFocusedValues() {
        var current = focused;
        FocusedValues next;
        if (current == null || !current.widget().isMounted()) {
            next = FocusedValues.EMPTY;
        } else {
            var resolved = new IdentityHashMap<FocusedValueKey<?>, Object>();
            @Nullable var mergedHints = mergeFocusedValues(current.widget(), resolved, null);
            if (effectiveScopeRole(current.widget()) == FocusScopeRole.AUXILIARY) {
                @Nullable var primary = lastPrimaryFocus();
                if (primary != null && primary.widget() != current.widget()) {
                    mergedHints = mergeFocusedValues(primary.widget(), resolved, mergedHints);
                }
            }
            if (mergedHints != null && !mergedHints.isEmpty()) {
                resolved.put(FocusedValues.GAMEPAD_HINTS, List.copyOf(mergedHints.values()));
            }
            next = FocusedValues.snapshot(resolved);
        }
        if (!next.equals(focusedValues.peek())) {
            focusedValues.set(next);
        }
    }

    /// Merges missing focused values along {@code start -> parent()}, keeping the first value seen per key.
    private static @Nullable java.util.LinkedHashMap<PromptTrigger, GamepadHint> mergeFocusedValues(
            Widget start, IdentityHashMap<FocusedValueKey<?>, Object> resolved,
            @Nullable java.util.LinkedHashMap<PromptTrigger, GamepadHint> mergedHints) {
        for (@Nullable Widget w = start; w != null; w = w.parent()) {
            var local = w.localFocusedValuesMap();
            if (!local.isEmpty()) {
                for (var entry : local.entrySet()) {
                    if (entry.getKey() == FocusedValues.GAMEPAD_HINTS) {
                        @SuppressWarnings("unchecked")
                        var hints = (List<GamepadHint>) entry.getValue();
                        if (!hints.isEmpty()) {
                            if (mergedHints == null) {
                                mergedHints = new java.util.LinkedHashMap<>();
                            }
                            for (var hint : hints) {
                                mergedHints.putIfAbsent(hint.trigger(), hint);
                            }
                        }
                    } else {
                        resolved.putIfAbsent(entry.getKey(), entry.getValue());
                    }
                }
            }
        }
        return mergedHints;
    }

    /// Registers a listener notified after a focus or edit-mode transition and returns its unsubscribe hook.
    public Runnable addFocusListener(Runnable listener) {
        runtime.checkThread();
        Objects.requireNonNull(listener, "listener");
        focusListeners.add(listener);
        return () -> {
            runtime.checkThread();
            focusListeners.remove(listener);
        };
    }

    /// Notifies all registered focus listeners over a snapshot so listeners may safely unsubscribe.
    private void notifyFocusListeners() {
        if (focusListeners.isEmpty()) return;
        if (focusListeners.size() == 1) {
            focusListeners.getFirst().run();
            return;
        }
        var snapshot = focusListeners.toArray(Runnable[]::new);
        for (var listener : snapshot) listener.run();
    }

    /// Connects a runtime and its internal restoration path.
    public FocusManager(UIRuntime runtime, BiConsumer<Widget, Boolean> restore) {
        this.runtime = Objects.requireNonNull(runtime);
        this.restore = Objects.requireNonNull(restore);
        this.groupCoordinator = new NavigationGroupFocusCoordinator(runtime, this);
    }

    /// Current logical focus, absent after the focused mount retires.
    public @Nullable FocusTarget currentFocus() {
        runtime.checkThread();
        return focused;
    }

    /// Returns the most recent live, active, unblocked focus target inside a {@link FocusScopeRole#PRIMARY} scope.
    public @Nullable FocusTarget lastPrimaryFocus() {
        runtime.checkThread();
        var saved = lastPrimaryFocus;
        if (saved == null || !saved.guard().isAlive()) return null;
        var target = saved.target();
        var widget = target.widget();
        if (!widget.isMounted() || !isActiveInTree(widget) || isInert(widget)) return null;
        @Nullable var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot != null) {
            if (snapshot.isBlocked(widget, target.partId(), runtime.visualPose())
                    || !enabled(snapshot, widget, target.partId())) {
                return null;
            }
            @Nullable var scope = trap(snapshot);
            if (scope != null && !within(widget, scope)) return null;
        }
        return target;
    }

    /// Restores focus to {@link #lastPrimaryFocus()} using {@code cause}, honoring active modal traps.
    public boolean restorePrimaryFocus(FocusOrigin cause) {
        runtime.checkThread();
        Objects.requireNonNull(cause, "cause");
        @Nullable var target = lastPrimaryFocus();
        return target != null && requestFocus(target, cause);
    }

    /// Restores focus to {@link #lastPrimaryFocus()}, preserving ring visibility from the saved or active focus.
    public boolean restorePrimaryFocus() {
        runtime.checkThread();
        var saved = lastPrimaryFocus;
        @Nullable var target = lastPrimaryFocus();
        if (saved == null || target == null) return false;
        boolean showRing = saved.visible() || visible;
        return requestFocus(target, visible ? FocusOrigin.KEYBOARD : FocusOrigin.PROGRAMMATIC, showRing);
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
        @Nullable var editable = target == null ? null : target.widget().resolvedFocusEditable();
        if (guarded() || target == null || snapshot == null
                || snapshot.isBlocked(target.widget(), target.partId(), runtime.visualPose())
                || !enabled(snapshot, target.widget(), target.partId())
                || editable == null
                || !editable.supportsEditMode(target.partId())) return false;
        if (!editing) {
            setEditing(target, true);
            notifyFocusListeners();
        }
        return true;
    }

    /// Returns the appropriate {@link FocusOrigin} for newly opened overlays so gamepad/keyboard
    /// focus rings remain visible immediately instead of hiding under {@link FocusOrigin#PROGRAMMATIC}.
    public FocusOrigin initialOverlayFocusOrigin() {
        runtime.checkThread();
        @Nullable Widget root = runtime.root();
        if (root != null && root.environment().get(org.glavo.oruto.core.environment.Environment.INPUT_MODALITY)
                == org.glavo.oruto.core.input.InputModality.GAMEPAD) {
            return FocusOrigin.GAMEPAD;
        }
        if (origin == FocusOrigin.GAMEPAD) return FocusOrigin.GAMEPAD;
        if (origin == FocusOrigin.ENCODER) return FocusOrigin.ENCODER;
        return visible ? FocusOrigin.KEYBOARD : FocusOrigin.PROGRAMMATIC;
    }

    /// Leaves edit mode without moving focus.
    public boolean exitEditMode() {
        runtime.checkThread();
        if (!editing) return false;
        setEditing(Objects.requireNonNull(focused), false);
        notifyFocusListeners();
        return true;
    }

    /// Snapshot of one active group cursor overlay ring rendered in the unclipped top overlay.
    @NotNullByDefault
    public record GroupOverlayRing(NavigationGroupId group, FocusTarget target, @Nullable FocusVisualStyle style) {}

    /// Coordinator owning lazy per-group navigation cursors and overlay ring snapshots.
    private final NavigationGroupFocusCoordinator groupCoordinator;

    /// Returns the nearest ancestor (including {@code widget}) declaring a {@link NavigationGroupId}, or {@code null}.
    public static @Nullable NavigationGroupId navigationGroupOf(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            @Nullable NavigationGroupId group = w.focusScope().navigationGroup();
            if (group != null) return group;
        }
        return null;
    }

    /// Returns the reactive target signal for {@code group}.
    public ReadableSignal<@Nullable FocusTarget> groupTargetSignal(NavigationGroupId group) {
        return groupCoordinator.targetSignal(group);
    }

    /// Returns the reactive edit-mode signal for {@code group}.
    public ReadableBooleanSignal groupEditingSignal(NavigationGroupId group) {
        return groupCoordinator.editingSignal(group);
    }

    /// Returns the active cursor target for {@code group}, or {@code null}.
    public @Nullable FocusTarget groupTarget(NavigationGroupId group) {
        return groupCoordinator.target(group);
    }

    /// Returns whether {@code group} is currently editing its target.
    public boolean isGroupEditing(NavigationGroupId group) {
        return groupCoordinator.isEditing(group);
    }

    /// Returns the optional custom ring style assigned to {@code group}.
    public @Nullable FocusVisualStyle groupRingStyle(NavigationGroupId group) {
        return groupCoordinator.ringStyle(group);
    }

    /// Assigns or clears the custom unclipped focus ring style for {@code group}.
    public void setGroupRingStyle(NavigationGroupId group, @Nullable FocusVisualStyle style) {
        runtime.checkThread();
        groupCoordinator.setRingStyle(group, style);
    }

    /// Collects all live, unblocked group cursors for top-level unclipped focus ring rendering.
    public @Unmodifiable List<GroupOverlayRing> activeGroupOverlays() {
        return groupCoordinator.activeOverlays();
    }

    /// Synchronizes {@link PseudoState#EDITED} on {@code target} without clobbering overlapping owners.
    void syncEditedPseudoState(FocusTarget target) {
        boolean shouldEdit = (editing && target.equals(focused)) || groupCoordinator.isAnyEditingTarget(target);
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
        return groupCoordinator.requestFocus(group, target, cause);
    }

    /// Starts editing {@code group}'s current target if it is an unblocked, enabled {@link FocusEditable}.
    public boolean enterGroupEditMode(NavigationGroupId group) {
        runtime.checkThread();
        return groupCoordinator.enterEditMode(group);
    }

    /// Leaves edit mode for {@code group} without disturbing primary focus or other groups.
    public boolean exitGroupEditMode(NavigationGroupId group) {
        runtime.checkThread();
        return groupCoordinator.exitEditMode(group);
    }

    /// Clears {@code group}'s active cursor and releases its edit state safely.
    public void clearGroupCursor(NavigationGroupId group) {
        runtime.checkThread();
        groupCoordinator.clearCursor(group, false);
    }

    /// Validates all active group cursors against the latest or supplied hit snapshot.
    public void validateGroupCursors() {
        runtime.checkThread();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot != null) groupCoordinator.validate(snapshot);
    }

    /// Prunes retired, inert, unblocked-trap-violating, or reassigned group cursors.
    public void validateGroupCursors(HitTestSnapshot snapshot) {
        runtime.checkThread();
        groupCoordinator.validate(snapshot);
    }

    /// Returns all live, unblocked candidates inside the active trap, optionally restricted to {@code group}.
    List<FocusTarget> candidates(HitTestSnapshot snapshot, @Nullable NavigationGroupId group, boolean sequential) {
        @Nullable Widget scope = trap(snapshot);
        var result = new ArrayList<FocusTarget>();
        var pose = runtime.visualPose();
        for (var e : snapshot.documentEntries()) {
            Widget w = e.widget();
            if (group != null && !group.equals(navigationGroupOf(w))) continue;
            if (scope != null && !within(w, scope)) continue;
            if (sequential && (w.focusScope().tabIndex() < 0 || !w.isTabStop(e.partId())
                    || hasTabNavigationNone(w))) continue;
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

    /// Chooses the best directional candidate (neighbor link, {@link VirtualFocusHost}, or geometric scoring).
    @Nullable FocusTarget findDirectionalTarget(
            HitTestSnapshot snapshot, FocusTarget originTarget, @Nullable Widget scope,
            @Nullable NavigationGroupId group, boolean wrap, FocusDirection direction, FocusOrigin cause) {
        var widget = originTarget.widget();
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
                    && (group == null || group.equals(navigationGroupOf(neighbor)))) {
                return new FocusTarget(neighbor);
            }
        }
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w instanceof VirtualFocusHost host && host.moveVirtualFocus(direction, cause)) return originTarget;
            if (w == scope) break;
        }
        var pose = runtime.visualPose();
        var originBounds = Objects.requireNonNull(snapshot.visualBounds(widget, originTarget.partId(), pose));
        double bestWrap = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget wrapped = null;
        double best = Double.POSITIVE_INFINITY;
        @Nullable FocusTarget chosen = null;
        var allCandidates = candidates(snapshot, group, false);
        for (var candidate : allCandidates) {
            if (candidate.equals(originTarget)
                    || (scope != null && !within(candidate.widget(), scope))) {
                continue;
            }
            if (candidate.widget() instanceof VirtualFocusHost && hasRealizedCandidate(allCandidates, candidate.widget())) {
                continue;
            }
            var r = Objects.requireNonNull(snapshot.visualBounds(candidate.widget(), candidate.partId(), pose));
            double dx = r.centerX() - originBounds.centerX();
            double dy = r.centerY() - originBounds.centerY();
            double forward = switch (direction) {
                case LEFT -> -dx;
                case RIGHT -> dx;
                case UP -> -dy;
                case DOWN -> dy;
            };
            double side = direction == FocusDirection.UP || direction == FocusDirection.DOWN ? dx : dy;
            if (forward <= 0) {
                if (wrap) {
                    // Prefer the farthest opposite-edge target while penalizing lateral offset so grids stay in-column.
                    double wrapScore = forward + 4.0 * Math.abs(side);
                    if (wrapScore < bestWrap) {
                        bestWrap = wrapScore;
                        wrapped = candidate;
                    }
                }
                continue;
            }
            double score = forward * forward + 4 * side * side;
            if (score < best) {
                best = score;
                chosen = candidate;
            }
        }
        return chosen != null ? chosen : wrapped;
    }

    /// Reports whether {@code host} currently contains any realized focusable descendant candidate.
    private static boolean hasRealizedCandidate(List<FocusTarget> candidates, Widget host) {
        for (var c : candidates) {
            if (c.widget() != host && within(c.widget(), host)) return true;
        }
        return false;
    }

    /// Moves {@code group}'s cursor forward in document/tab order.
    public boolean moveGroupFocusNext(NavigationGroupId group, FocusOrigin cause) {
        runtime.checkThread();
        return groupCoordinator.move(group, 1, cause);
    }

    /// Moves {@code group}'s cursor backward in document/tab order.
    public boolean moveGroupFocusPrevious(NavigationGroupId group, FocusOrigin cause) {
        runtime.checkThread();
        return groupCoordinator.move(group, -1, cause);
    }

    /// Performs 2D spatial navigation restricted strictly to targets belonging to {@code group}.
    public boolean moveGroupFocusDirection(NavigationGroupId group, FocusDirection direction, FocusOrigin cause) {
        runtime.checkThread();
        return groupCoordinator.moveDirection(group, direction, cause);
    }

    /// Finds the first live, unblocked, non-inert widget declaring or belonging to {@code group}.
    public @Nullable Widget findGroupRoot(HitTestSnapshot snapshot, NavigationGroupId group) {
        return groupCoordinator.findRoot(snapshot, group);
    }

    /// Includes the ancestor itself.
    static boolean within(Widget widget, Widget ancestor) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w == ancestor) return true;
        }
        return false;
    }

    /// The topmost unblocked trap governs traversal, falling back to an enclosing trap on focus.
    @Nullable Widget trap(HitTestSnapshot snapshot) {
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
    static boolean isActiveInTree(Widget widget) {
        for (Widget cur = widget; cur.parent() != null; cur = cur.parent()) {
            if (!cur.parent().activeChildren().contains(cur)) return false;
        }
        return true;
    }

    /// Tests the part's own focus policy, independently of the host's.
    boolean enabled(HitTestSnapshot snapshot, Widget widget, @Nullable PartId part) {
        if (isInert(widget) || !isActiveInTree(widget)
                || effectiveFocusPolicy(widget) == FocusPolicy.NEVER_ACTIVATE) return false;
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
        if (widget instanceof Control<?, ?> control) {
            control.notifyFocusInteraction(part, active, active && keyboard);
        }
        widget.markDirty(DirtyDomain.SEMANTICS);
    }

    /// Retains the original pointer versus keyboard entry point.
    public boolean requestFocus(FocusTarget target, boolean keyboardOrigin) {
        return requestFocus(target, keyboardOrigin ? FocusOrigin.KEYBOARD : FocusOrigin.POINTER);
    }

    /// Requests focus with the default ring policy for the cause, active {@link org.glavo.oruto.spi.host.FocusRingPolicy},
    /// and high-contrast setting.
    public boolean requestFocus(FocusTarget target, FocusOrigin cause) {
        runtime.checkThread();
        var env = target.widget().environment();
        var policy = env.get(org.glavo.oruto.core.environment.Environment.PLATFORM_BEHAVIOR).focusRingPolicy();
        boolean showRing = env.get(org.glavo.oruto.core.environment.Environment.HIGH_CONTRAST)
                || switch (policy) {
                    case NON_POINTER_ONLY -> cause.showsFocusRing();
                    case TEXT_AND_NON_POINTER -> cause.showsFocusRing()
                            || target.widget() instanceof org.glavo.oruto.core.control.TextInputClient;
                    case ALWAYS -> true;
                };
        return requestFocus(target, cause, showRing);
    }

    /// Restores an explicit ring policy while enforcing current barriers and {@link FocusPolicy}.
    public boolean requestFocus(FocusTarget target, FocusOrigin cause, boolean ring) {
        runtime.checkThread();
        Objects.requireNonNull(cause);
        var snapshot = runtime.lastHitTestSnapshot();
        Widget widget = target.widget();
        FocusPolicy policy = effectiveFocusPolicy(widget);
        if (policy == FocusPolicy.NEVER_ACTIVATE
                || (policy == FocusPolicy.KEYBOARD_ONLY && cause == FocusOrigin.POINTER)) {
            return false;
        }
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
    boolean guarded() {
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
        if (next == null) {
            lastPrimaryFocus = null;
        } else {
            if (effectiveScopeRole(next.widget()) == FocusScopeRole.PRIMARY) {
                lastPrimaryFocus = new SavedFocus(next, ring);
            }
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
            notifyFocusListeners();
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

    /// Clears logical focus during teardown or hibernation without invoking guarded pseudo-state setters.
    public void retireFocus() {
        runtime.checkThread();
        if (focused != null) change(null, Objects.requireNonNull(origin), false, true);
    }

    /// Deactivates the editor without losing its restoration point or primary workspace context.
    public void suspendWindowFocus() {
        runtime.checkThread();
        var savedPrimary = lastPrimaryFocus;
        suspended = focused == null ? null : new SavedFocus(focused, visible);
        clearFocus();
        lastPrimaryFocus = savedPrimary;
    }

    /// Restores once, unless another target has already taken focus.
    public boolean restoreWindowFocus() {
        runtime.checkThread();
        var saved = suspended;
        suspended = null;
        return focused == null && saved != null && saved.guard().isAlive()
                && requestFocus(saved.target(), FocusOrigin.WINDOW_RESTORE, saved.visible());
    }

    /// Drops focus when the published tree no longer accepts the existing target.
    public void validateFocus() {
        runtime.checkThread();
        @Nullable HitTestSnapshot snapshot = runtime.lastHitTestSnapshot();
        if (snapshot != null) validateFocus(snapshot);
    }

    /// Drops focus against a candidate or published hit snapshot.
    public void validateFocus(HitTestSnapshot snapshot) {
        runtime.checkThread();
        groupCoordinator.validate(snapshot);
        if (focused == null) return;
        var widget = focused.widget();
        @Nullable Widget scope = trap(snapshot);
        if (!isActiveInTree(widget) || snapshot.isBlocked(widget, focused.partId(), runtime.visualPose())
                || !enabled(snapshot, widget, focused.partId())
                || scope != null && !within(widget, scope)) {
            if (effectiveScopeRole(widget) == FocusScopeRole.AUXILIARY
                    && restorePrimaryFocus(visible ? FocusOrigin.KEYBOARD : FocusOrigin.PROGRAMMATIC)) {
                return;
            }
            clearFocus();
        }
    }

    /// Retires an entire branch at once so focus cannot briefly land on another dying ancestor.
    public void onUnmount(Widget branch) {
        runtime.checkThread();
        groupCoordinator.onUnmount(branch);
        remembered.entrySet().removeIf(entry -> within(entry.getKey(), branch)
                || within(entry.getValue().target().widget(), branch));
        if (suspended != null && within(suspended.target().widget(), branch)) suspended = null;
        if (lastPrimaryFocus != null && within(lastPrimaryFocus.target().widget(), branch)) {
            lastPrimaryFocus = null;
            if (focused != null && !within(focused.widget(), branch)
                    && effectiveScopeRole(focused.widget()) == FocusScopeRole.AUXILIARY) {
                if (guarded()) runtime.scheduleAfterCommit(this::refreshFocusedValues);
                else refreshFocusedValues();
            }
        }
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
        runtime.checkThread();
        var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        if (root != null && root.focusScope().rememberLastFocus()) {
            var saved = remembered.get(root);
            if (saved != null && saved.guard().isAlive() && within(saved.target().widget(), root)
                    && requestFocus(saved.target(), cause, saved.visible() || cause.showsFocusRing())) return true;
        }
        var options = candidates(snapshot, null, false);
        options.removeIf(t -> root != null && !within(t.widget(), root));
        for (var t : options) if (t.widget().focusScope().autoFocus()) return requestFocus(t, cause);
        options.removeIf(t -> t.widget().focusScope().tabIndex() < 0 || !t.widget().isTabStop(t.partId())
                || hasTabNavigationNone(t.widget()));
        options.sort(Comparator.comparingLong(FocusManager::rank));
        return !options.isEmpty() && requestFocus(options.getFirst(), cause);
    }

    /// Positive tab indices precede the default document order.
    static long rank(FocusTarget target) {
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

    /// Traverses sequential stops inside the active boundary, collapsing {@link TabNavigationMode#ONCE} containers.
    private boolean move(int delta, FocusOrigin cause) {
        runtime.checkThread();
        var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null) return false;
        var raw = candidates(snapshot, null, true);
        var scope = boundary();
        if (scope != null) raw.removeIf(t -> !within(t.widget(), scope));
        if (raw.isEmpty()) return false;
        raw.sort(Comparator.comparingLong(FocusManager::rank));
        var targets = collapseOnceScopes(raw, scope);
        if (targets.isEmpty()) return false;
        int index = targets.indexOf(focused);
        int next = index < 0 ? (delta > 0 ? 0 : targets.size() - 1) : index + delta;
        if (scope != null && scope.focusScope().boundaryPolicy() == FocusBoundaryPolicy.CLAMP
                && (next < 0 || next >= targets.size())) return false;
        return moveTo(snapshot, targets.get(Math.floorMod(next, targets.size())), cause);
    }

    /// Returns the outermost {@link TabNavigationMode#ONCE} ancestor strictly below {@code boundary}, or {@code null}.
    private static @Nullable Widget onceScopeOf(Widget widget, @Nullable Widget boundary) {
        @Nullable Widget outermost = null;
        for (@Nullable Widget w = widget; w != null && w != boundary; w = w.parent()) {
            if (w.focusScope().tabNavigation() == TabNavigationMode.ONCE) outermost = w;
        }
        return outermost;
    }

    /// Replaces each {@link TabNavigationMode#ONCE} subtree with a single stop representing either
    /// the current focus (so {@code Tab}/{@code Shift+Tab} exits immediately) or its entry target.
    private List<FocusTarget> collapseOnceScopes(List<FocusTarget> raw, @Nullable Widget boundary) {
        var collapsed = new ArrayList<FocusTarget>(raw.size());
        @Nullable IdentityHashMap<Widget, Boolean> seen = null;
        var current = focused;
        for (var candidate : raw) {
            @Nullable Widget onceRoot = onceScopeOf(candidate.widget(), boundary);
            if (onceRoot == null) {
                collapsed.add(candidate);
                continue;
            }
            if (seen == null) seen = new IdentityHashMap<>();
            if (seen.put(onceRoot, Boolean.TRUE) != null) continue;
            if (current != null && within(current.widget(), onceRoot)) {
                collapsed.add(current);
            } else {
                collapsed.add(entryTargetForOnce(onceRoot, raw));
            }
        }
        return collapsed;
    }

    /// Chooses the remembered, auto-focused, or first sequential descendant inside {@code onceRoot}.
    private FocusTarget entryTargetForOnce(Widget onceRoot, List<FocusTarget> raw) {
        if (onceRoot.focusScope().rememberLastFocus()) {
            @Nullable var saved = remembered.get(onceRoot);
            if (saved != null && saved.guard().isAlive() && within(saved.target().widget(), onceRoot)
                    && raw.contains(saved.target())) {
                return saved.target();
            }
        }
        @Nullable FocusTarget first = null;
        for (var t : raw) {
            if (!within(t.widget(), onceRoot)) continue;
            if (t.widget().focusScope().autoFocus()) return t;
            if (first == null) first = t;
        }
        return Objects.requireNonNull(first);
    }

    /// Moves spatially by keyboard.
    public boolean moveFocusDirection(FocusDirection direction) {
        return moveFocusDirection(direction, FocusOrigin.KEYBOARD);
    }

    /// Checks explicit links and virtual neighbors before geometric scoring.
    public boolean moveFocusDirection(FocusDirection direction, FocusOrigin cause) {
        runtime.checkThread();
        var snapshot = runtime.lastHitTestSnapshot();
        if (snapshot == null || focused == null) return moveFocusNext(cause);
        var widget = focused.widget();
        var current = snapshot.entry(widget, focused.partId());
        if (current == null || snapshot.isBlocked(widget, focused.partId(), runtime.visualPose())) return moveFocusNext(cause);
        var scope = boundary();
        boolean wrap = scope != null && scope.focusScope().boundaryPolicy() == FocusBoundaryPolicy.WRAP;
        var origin = focused;
        @Nullable FocusTarget chosen = findDirectionalTarget(snapshot, origin, scope, null, wrap, direction, cause);
        if (chosen == null) return false;
        if (chosen == origin) return true; // Handled by VirtualFocusHost.
        return moveTo(snapshot, chosen, cause);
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
    static void reveal(HitTestSnapshot snapshot, FocusTarget target) {
        Widget widget = target.widget();
        if (!widget.isMounted()) return;
        @Nullable var part = target.partId() == null ? null : snapshot.part(widget, target.partId());
        var options = part == null
                ? BringIntoViewOptions.MINIMAL_INSTANT
                : BringIntoViewOptions.MINIMAL_INSTANT.withTargetRect(part.localBounds());
        widget.bringIntoView(options);
    }
}
