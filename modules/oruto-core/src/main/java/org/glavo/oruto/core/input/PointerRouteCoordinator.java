package org.glavo.oruto.core.input;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Manages pointer captures, drag takeover, hover boundary transitions, and causal hit validation.
@NotNullByDefault
final class PointerRouteCoordinator {
    /// A gesture stays bound to one mount, even if the same widget is later reattached.
    @NotNullByDefault
    private static final class Capture {
        /// Device stream identifier.
        final int id;
        /// Logical receiver of subsequent samples.
        final FocusTarget target;
        /// Whether competing gestures can interrupt the receiver.
        final PointerCaptureMode mode;
        /// Generation when capture began.
        final MountId mount;
        /// Surface owning the interaction.
        final long surface;
        /// Earliest presented commit version eligible for this capture.
        final long firstVersion;
        /// Sample used to synthesize cancellation.
        @Nullable PointerEvent last;

        /// Captures the receiver and current input lifetime.
        Capture(int id, Widget widget, @Nullable PartId part, PointerCaptureMode mode,
                long surface, @Nullable PointerEvent last) {
            this.id = id;
            this.mode = mode;
            target = new FocusTarget(widget, part);
            mount = widget.mountId();
            this.surface = surface;
            this.last = last;
            firstVersion = last == null ? 0 : last.presentedCommitVersion();
        }
    }

    /// Owning dispatcher providing traversal, pose, and dismissal hooks.
    private final InputDispatcher dispatcher;
    /// UI writer owning published snapshots and focus.
    private final UIRuntime runtime;
    /// One tracker keyed by mount, without a composite key per press.
    private final ClickSequenceTracker clicks = new ClickSequenceTracker();
    /// Primary hit subpart shared by all translucent branches of one press.
    private @Nullable PartId lastClickPart;
    /// Surface on which the previous press was routed.
    private long clickSurface;
    /// Scope-bound listener notified when a pointer press lands outside {@link #widget}.
    @NotNullByDefault
    private static final class OutsidePressEntry {
        /// Lifetime governing automatic unregistration and pause gating.
        final EffectScope scope;
        /// Target widget defining the "inside" subtree.
        final Widget widget;
        /// Listener invoked when an unblocked outside press occurs.
        final Consumer<PointerEvent> listener;
        /// False once removed via unsubscribe or scope disposal.
        boolean active = true;

        /// Creates a live outside-press registration.
        OutsidePressEntry(EffectScope scope, Widget widget, Consumer<PointerEvent> listener) {
            this.scope = scope;
            this.widget = widget;
            this.listener = listener;
        }
    }

    /// Small list of active pointers. Integer IDs are never boxed.
    private final List<Capture> captures = new ArrayList<>();
    /// Scope-bound outside-press observers checked only on uncaptured pointer downs.
    private final ArrayList<OutsidePressEntry> outsidePressObservers = new ArrayList<>();
    /// Pointer cursor shared across synchronous routes.
    private final RoutedEventContext<PointerEvent> pointer = new RoutedEventContext<>();
    /// Tracks whether the most recent routePointer call had default prevented.
    private boolean lastPointerDefaultPrevented;
    /// Tracks whether any visited target handled focus during the current pointer dispatch.
    private boolean pointerFocusHandled;
    /// Hover is independent of drag capture.
    private @Nullable Widget hovered;
    /// Independent control-part hover.
    private @Nullable PartId hoveredPart;
    /// Deferred until traversal finishes so cancellation can reuse the route cursor.
    private @Nullable Widget dragClaim;
    /// Optional interceptor for validated, uncaptured pointer input.
    private @Nullable Predicate<PointerEvent> pointerFilter;

    /// Creates a coordinator bound to {@code dispatcher}.
    PointerRouteCoordinator(InputDispatcher dispatcher, UIRuntime runtime) {
        this.dispatcher = dispatcher;
        this.runtime = runtime;
    }

    /// Registers an {@link EffectScope}-bound listener invoked on unblocked presses outside {@code widget}.
    Subscription registerOutsidePress(EffectScope scope, Widget widget, Consumer<PointerEvent> listener) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(widget, "widget");
        Objects.requireNonNull(listener, "listener");
        if (scope.isDisposed()) {
            throw new IllegalStateException("EffectScope is disposed");
        }
        var entry = new OutsidePressEntry(scope, widget, listener);
        outsidePressObservers.add(entry);
        Subscription cleanup = scope.onDispose(() -> removeOutsidePress(entry));
        return () -> {
            removeOutsidePress(entry);
            cleanup.unsubscribe();
        };
    }

    /// Removes an outside-press observer entry idempotently.
    private void removeOutsidePress(OutsidePressEntry entry) {
        if (!entry.active) return;
        entry.active = false;
        outsidePressObservers.remove(entry);
    }

    /// Installs or clears the pre-routing pointer filter.
    void setPointerFilter(@Nullable Predicate<PointerEvent> filter) {
        pointerFilter = filter;
    }

    /// Disarms raw competitors before notifying the gesture arena winner.
    void onArenaWinnerAccepted(int pointerId) {
        @Nullable var active = capture(pointerId);
        if (active != null && active.mode == PointerCaptureMode.INTERRUPTIBLE) abort(active);
    }

    /// Finds a live capture without allocating a map key.
    private @Nullable Capture capture(int pointerId) {
        for (int i = 0; i < captures.size(); i++) {
            var capture = captures.get(i);
            if (capture.id == pointerId) return capture;
        }
        return null;
    }

    /// Current receiver for a pointer, if captured.
    @Nullable FocusTarget capturedTarget(int pointerId) {
        @Nullable Capture capture = capture(pointerId);
        return capture == null ? null : capture.target;
    }

    /// Requests drag takeover and reports whether the receiver may start moving content.
    boolean tryClaimPointerDrag(Widget receiver, @Nullable Object pending) {
        if (!(pending instanceof PointerEvent event) || event.action() != PointerAction.MOVE) {
            throw new IllegalStateException("A drag requires a pointer move");
        }
        if (pointer.currentTarget() != receiver) throw new IllegalArgumentException("Expected current receiver");
        @Nullable var previous = capture(event.pointerId());
        if (previous != null && previous.mode == PointerCaptureMode.EXCLUSIVE && previous.target.widget() != receiver) {
            return false;
        }
        dragClaim = receiver;
        return true;
    }

    /// Captures subsequent samples with an explicit gesture takeover policy.
    void setPointerCapture(int pointerId, Widget widget, @Nullable PartId partId,
                           PointerCaptureMode mode, @Nullable Object pending, GestureArenaManager arena) {
        Objects.requireNonNull(mode);
        var phase = runtime.currentPhase();
        if (phase != CommitPhase.IDLE && phase != CommitPhase.EVENT_BATCH) {
            throw new IllegalStateException("Cannot capture while committing");
        }
        @Nullable HitTestSnapshot frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()
                || frame.entry(widget, partId) == null || frame.isBlocked(widget, partId, runtime.visualPose())) {
            throw new IllegalArgumentException("Pointer receiver is unavailable");
        }
        @Nullable PointerEvent sample = pending instanceof PointerEvent p && p.pointerId() == pointerId ? p : null;
        releasePointerCapture(pointerId);
        captures.add(new Capture(pointerId, widget, partId, mode, frame.surfaceGeneration(), sample));
        if (mode == PointerCaptureMode.EXCLUSIVE) {
            arena.onExclusiveCaptureAcquired(pointerId, widget);
        }
    }

    /// Releases a capture, if present.
    void releasePointerCapture(int pointerId) {
        @Nullable Capture active = capture(pointerId);
        if (active != null) captures.remove(active);
    }

    /// Drops every reference to the retiring generation before running cancellation listeners.
    @Nullable Throwable onUnmount(Widget widget, @Nullable Throwable failure) {
        clicks.resetIfKey(widget.mountId());
        if (clicks.count() == 0) lastClickPart = null;
        if (hovered == widget) {
            hovered = null;
            hoveredPart = null;
        }
        for (int i = captures.size() - 1; i >= 0; i--) {
            if (i >= captures.size()) continue;
            var active = captures.get(i);
            if (active.target.widget() != widget) continue;
            captures.remove(i);
            try {
                cancel(active, false);
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        return failure;
    }

    /// Clears hover state and cancels all active pointer captures.
    @Nullable Throwable cancelAll(@Nullable Throwable failure) {
        clicks.reset();
        lastClickPart = null;
        if (hovered != null) hover(null);
        for (int i = captures.size() - 1; i >= 0; i--) {
            if (i >= captures.size()) continue;
            try {
                abort(captures.get(i));
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        return failure;
    }

    /// Clears hover if {@code frame} has no enabled entry at the supplied coordinates.
    void updateHoverFromHit(HitTestSnapshot frame, float x, float y, PointerKind kind, @Nullable EvaluatedPose pose) {
        int index = frame.hitIndex(x, y, kind, frame.entries().size(), pose);
        var entry = index >= 0 ? frame.entries().get(index) : null;
        hover(entry);
    }

    /// Keeps the captured part addressable until the control has disarmed.
    private void abort(Capture active) {
        try {
            cancel(active, true);
        } finally {
            captures.remove(active);
        }
    }

    /// Uses the last actual coordinates even when teardown occurs outside the surface.
    private void cancel(Capture active, boolean defaults) {
        @Nullable PointerEvent last = active.last;
        var event = new PointerEvent(active.id, last == null ? PointerKind.MOUSE : last.kind(),
                PointerAction.CANCEL, last == null ? 0 : last.x(), last == null ? 0 : last.y(),
                last == null ? 0 : last.timestampNanos(), active.surface, runtime.commitVersion());
        routePointer(event, active.target.widget(), active.target.partId(), defaults);
    }

    /// A compositor prediction has no authoritative hit geometry for a scrolled receiver.
    private static boolean speculativeClick(PointerEvent event, HitTestSnapshot frame, Widget widget) {
        return event.predictedScrollEpoch() != 0
                && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)
                && frame.inScrollContext(widget);
    }

    /// Rejects input that would resolve to a different receiver in the current frame.
    private boolean presented(PointerEvent event, HitTestSnapshot frame, int index) {
        if (event.action() == PointerAction.LEAVE || event.action() == PointerAction.CANCEL) return true;
        if (index >= 0 && speculativeClick(event, frame, frame.entries().get(index).widget())) return false;
        if (frame.commitVersion() == event.presentedCommitVersion()) return true;
        @Nullable HitTestSnapshot old = runtime.hitTestSnapshot(event.presentedCommitVersion());
        if (old == null || old.surfaceGeneration() != event.surfaceGeneration()) return false;
        @Nullable HitTestEntry prior = old.hitTest(event.x(), event.y(), event.kind(), dispatcher.currentActivePose());
        if (index < 0) return prior == null;
        var next = frame.entries().get(index);
        return prior != null && prior.widget() == next.widget() && prior.mountId().equals(next.mountId())
                && prior.partId() == next.partId() && !prior.disabled()
                && (event.action() != PointerAction.DOWN && event.action() != PointerAction.UP
                        || frame.sameScrollContext(old, next.widget()));
    }

    /// A drag can finish outside its target; a delayed release must not turn a miss into a click.
    private boolean validRelease(PointerEvent event, HitTestSnapshot frame, Capture capture, int index) {
        if (speculativeClick(event, frame, capture.target.widget())) return false;
        if (event.action() != PointerAction.UP || event.presentedCommitVersion() == frame.commitVersion()) return true;
        @Nullable HitTestSnapshot old = runtime.hitTestSnapshot(event.presentedCommitVersion());
        if (old == null || old.surfaceGeneration() != event.surfaceGeneration()
                || !frame.sameScrollContext(old, capture.target.widget())) return false;
        @Nullable var pose = dispatcher.currentActivePose();
        @Nullable HitTestEntry prior = old.hitTest(event.x(), event.y(), event.kind(), pose);
        @Nullable HitTestEntry now = index < 0 ? null : frame.entries().get(index);
        if (now != null && now.widget() == capture.target.widget()) {
            return prior != null && prior.widget() == capture.target.widget();
        }
        if (prior != null && prior.widget() == capture.target.widget()) {
            return presented(event, frame, index);
        }
        return now == null || now.policy() != HitTestPolicy.MODAL_BARRIER;
    }

    /// Resolves current hit geometry before applying capture, gesture arenas, and pass-through.
    boolean pointerEvent(PointerEvent event, GestureArenaManager arena) {
        if (event.action() == PointerAction.DOWN) {
            runtime.accessKeyManager().onPointerDown();
            runtime.cancelPendingKeySequence();
        }
        @Nullable HitTestSnapshot frame = runtime.lastHitTestSnapshot();
        boolean transform = event.action() == PointerAction.MAGNIFY || event.action() == PointerAction.ROTATE;
        @Nullable Capture active = transform ? null : capture(event.pointerId());
        if (frame == null || event.surfaceGeneration() != runtime.surfaceGeneration()
                || event.surfaceGeneration() != frame.surfaceGeneration()) {
            if (transform) return false;
            clicks.reset();
            lastClickPart = null;
            arena.cancelPointer(event.pointerId());
            if (active != null && active.surface != runtime.surfaceGeneration()) abort(active);
            return false;
        }
        if (event.presentedCommitVersion() > frame.commitVersion()
                || active != null && event.presentedCommitVersion() < active.firstVersion) return false;
        if (transform) return routeRawPointer(event, frame, null, arena);
        int id = event.pointerId();
        if (event.action() == PointerAction.DOWN) {
            arena.cancelPointer(id);
            if (active != null) abort(active);
            try {
                boolean routed = routeRawPointer(event, frame, capture(id), arena);
                @Nullable var cap = capture(id);
                boolean exclusive = cap != null && cap.mode == PointerCaptureMode.EXCLUSIVE;
                arena.closeEnrollment(id, exclusive ? cap.target.widget() : null, cap != null && !exclusive);
                return routed;
            } catch (RuntimeException | Error ex) {
                arena.cancelPointer(id);
                throw ex;
            } finally {
                arena.clearEnrollment();
            }
        }
        if (!arena.hasAnyActiveArena() || event.action() != PointerAction.MOVE
                && event.action() != PointerAction.UP && event.action() != PointerAction.CANCEL) {
            return routeRawPointer(event, frame, active, arena);
        }
        try {
            if (arena.dispatch(event)) {
                if (event.action() != PointerAction.MOVE) releasePointerCapture(id);
                return true;
            }
            return routeRawPointer(event, frame, capture(id), arena);
        } finally {
            if (event.action() == PointerAction.UP) arena.finishUp(id);
            else if (event.action() == PointerAction.CANCEL) arena.cancelPointer(id);
        }
    }

    /// Preserves raw drag, hover and control behavior for unclaimed samples.
    private boolean routeRawPointer(PointerEvent event, HitTestSnapshot frame,
                                    @Nullable Capture active, GestureArenaManager arena) {
        @Nullable var pose = dispatcher.currentActivePose();
        int index = frame.hitIndex(event.x(), event.y(), event.kind(), frame.entries().size(), pose);
        if (active != null && (active.surface != event.surfaceGeneration()
                || !active.mount.equals(active.target.widget().mountId())
                || frame.isBlocked(active.target.widget(), active.target.partId(), pose)
                || !validRelease(event, frame, active, index))) {
            abort(active);
            return false;
        }
        if (active == null && !presented(event, frame, index)) return false;
        if (active == null && pointerFilter != null && pointerFilter.test(event)) {
            if (dispatcher.isTracing()) {
                @Nullable Widget hitTarget = index < 0 ? null : frame.entries().get(index).widget();
                @Nullable PartId hitPart = index < 0 ? null : frame.entries().get(index).partId();
                dispatcher.emitPreRouted(EventRouteKind.POINTER, event.timestampNanos(),
                        EventTraceRecorder.summarizePointer(event), hitTarget, hitPart,
                        "pointerFilter", null, null, false);
            }
            return true;
        }
        if (active == null && event.action() == PointerAction.DOWN) {
            @Nullable Widget target = index < 0 ? null : frame.entries().get(index).widget();
            for (var overlay : frame.overlays()) {
                if (!overlay.isMounted() || frame.isBlocked(overlay, null, pose)) continue;
                @Nullable Widget owner = target;
                while (owner != null && owner != overlay) owner = owner.logicalParent();
                if (owner == null) overlay.onOutsidePress();
            }
            if (!outsidePressObservers.isEmpty()) {
                var snapshot = List.copyOf(outsidePressObservers);
                for (int i = 0; i < snapshot.size(); i++) {
                    var entry = snapshot.get(i);
                    if (!entry.active || entry.scope.isDisposed() || entry.scope.isPaused()
                            || !entry.widget.isMounted() || !entry.widget.isSubtreeActive()
                            || frame.isBlocked(entry.widget, null, pose)) {
                        continue;
                    }
                    // Follow logicalParent() so presses inside portaled descendants count as inside.
                    @Nullable Widget owner = target;
                    while (owner != null && owner != entry.widget) owner = owner.logicalParent();
                    if (owner == null) entry.listener.accept(event);
                }
            }
        }
        boolean transform = event.action() == PointerAction.MAGNIFY || event.action() == PointerAction.ROTATE;
        if (!transform && event.kind() != PointerKind.TOUCH) {
            boolean leave = event.action() == PointerAction.LEAVE || event.action() == PointerAction.CANCEL;
            hover(!leave && index >= 0 ? frame.entries().get(index) : null);
        }
        if (event.action() == PointerAction.DOWN || event.action() == PointerAction.SCROLL) {
            dispatcher.dismissHints();
        }
        if (active != null) {
            active.last = event;
            boolean end = event.action() == PointerAction.UP || event.action() == PointerAction.CANCEL;
            try {
                routePointer(event, active.target.widget(), active.target.partId(), true);
                return true;
            } finally {
                if (end) captures.remove(active);
            }
        }
        if (index < 0 && event.action() == PointerAction.DOWN && event.button() <= 1) {
            runtime.focusManager().clearFocus();
        }
        boolean routed = false;
        boolean downPrevented = false;
        pointerFocusHandled = false;
        while (index >= 0) {
            var entry = frame.entries().get(index);
            if (!enabled(entry) || speculativeClick(event, frame, entry.widget())) break;
            if (!routed && event.action() == PointerAction.DOWN) {
                if (lastClickPart != entry.partId() || clickSurface != event.surfaceGeneration()) clicks.reset();
                lastClickPart = entry.partId();
                clickSurface = event.surfaceGeneration();
                clicks.record(entry.widget().mountId(), event);
            }
            routed = true;
            boolean passThrough = entry.policy() == HitTestPolicy.TRANSLUCENT;
            if (event.action() == PointerAction.DOWN) {
                arena.enrollBranch(event, entry.widget(), entry.partId());
                if (FocusManager.preservesFocusOnPointerDown(entry.widget())) {
                    pointerFocusHandled = true;
                }
            }
            boolean stopped = routePointer(event, entry.widget(), entry.partId(), true, !passThrough);
            downPrevented |= lastPointerDefaultPrevented;
            if (!passThrough || stopped || !transform && capture(event.pointerId()) != null
                    || frame.commitVersion() != event.presentedCommitVersion()) {
                pointerFocusHandled = true;
                break;
            }
            index = frame.hitIndex(event.x(), event.y(), event.kind(), index, pose);
        }
        if (event.action() == PointerAction.DOWN && downPrevented) {
            runtime.dragManager().disarmPointer(event.pointerId());
        }
        if (routed && !pointerFocusHandled && event.action() == PointerAction.DOWN && event.button() <= 1) {
            runtime.focusManager().clearFocus();
        }
        return routed;
    }

    /// A newly disabled ancestor or part also blocks input before the next publication.
    private static boolean enabled(HitTestEntry entry) {
        if (entry.disabled() || !entry.widget().isMounted() || !entry.mountId().equals(entry.widget().mountId())) {
            return false;
        }
        @Nullable PartId part = entry.partId();
        if (part != null && (entry.widget().isPartDisabled(part)
                || entry.widget() instanceof Control<?, ?> control
                        && (control.partPseudoStateMask(part) & PseudoState.DISABLED.mask()) != 0)) {
            return false;
        }
        for (@Nullable Widget w = entry.widget(); w != null; w = w.parent()) {
            if (w.isDisabled()) return false;
        }
        return true;
    }

    /// Hover tracks only the physical mouse or pen target, including independent subparts.
    private void hover(@Nullable HitTestEntry entry) {
        if (entry != null && !enabled(entry)) entry = null;
        @Nullable Widget next = entry == null ? null : entry.widget();
        @Nullable PartId part = entry == null ? null : entry.partId();
        if (hovered == next && hoveredPart == part) return;
        @Nullable Widget previous = hovered;
        @Nullable PartId previousPart = hoveredPart;
        if (previous instanceof Control<?, ?> control && previousPart != null) {
            control.setPartPseudoState(previousPart, PseudoState.HOVERED, false);
        }
        if (previous != null && previous != next) previous.setPseudoState(PseudoState.HOVERED, false);
        if (next != null && previous != next) next.setPseudoState(PseudoState.HOVERED, true);
        if (next instanceof Control<?, ?> control && part != null) {
            control.setPartPseudoState(part, PseudoState.HOVERED, true);
        }
        hovered = next;
        hoveredPart = part;
        if (previous != null) previous.notifyHoverInteraction(previousPart, false);
        if (next != null) next.notifyHoverInteraction(part, true);
        if (previous != next) {
            boundary(previous, next, false);
            boundary(next, previous, true);
        }
    }

    /// Returns true when the target sits inside a modal barrier or focus-trapped scope.
    private static boolean isInsideFocusTrap(Widget target) {
        for (@Nullable Widget w = target; w != null; w = w.parent()) {
            if (w.focusScope().trapFocus() || w.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER) return true;
        }
        return false;
    }

    /// Runs the listener route before any target behavior.
    private boolean routePointer(PointerEvent event, Widget target, @Nullable PartId part, boolean defaults) {
        return routePointer(event, target, part, defaults, true);
    }

    /// Runs the listener route with control over clearing focus during translucent pass-through steps.
    private boolean routePointer(PointerEvent event, Widget target, @Nullable PartId part, boolean defaults,
                                 boolean allowClearFocus) {
        if (event.action() == PointerAction.DOWN) {
            pointer.begin(event, target, part, clicks.count(), clicks.firstTimestampNanos(), clicks.lastTimestampNanos());
        } else {
            pointer.begin(event, target, part);
        }
        @Nullable EventTraceRecorder trace = dispatcher.isTracing()
                ? dispatcher.beginTrace(EventRouteKind.POINTER, event.timestampNanos(),
                        EventTraceRecorder.summarizePointer(event), target, part)
                : null;
        try {
            boolean anyObservers = dispatcher.traverse(pointer,
                    org.glavo.oruto.core.internal.CoreInternalAccess::deliverPointer, trace);
            if (dragClaim != null) {
                var receiver = dragClaim;
                dragClaim = null;
                @Nullable var previous = capture(event.pointerId());
                if (previous == null || previous.target.widget() == receiver
                        || previous.mode == PointerCaptureMode.INTERRUPTIBLE) {
                    if (previous != null && previous.target.widget() != receiver) abort(previous);
                    dispatcher.setPointerCapture(event.pointerId(), receiver, null);
                    lastPointerDefaultPrevented = true;
                    if (trace != null) trace.markConsumed("dragClaim", receiver, EventPhase.AT_TARGET, true);
                    if (anyObservers) dispatcher.observe(pointer,
                            org.glavo.oruto.core.internal.CoreInternalAccess::deliverPointerObserved, trace);
                    return true;
                }
            }
            boolean stopped = pointer.isPropagationStopped();
            if (defaults && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                for (@Nullable Widget w = target; w != null; w = w.parent()) {
                    if (w.isDisabled()) {
                        if (event.action() == PointerAction.DOWN) {
                            if (trace != null) trace.markConsumed("disabled", w, EventPhase.AT_TARGET, false);
                            if (anyObservers) dispatcher.observe(pointer,
                                    org.glavo.oruto.core.internal.CoreInternalAccess::deliverPointerObserved, trace);
                            return true;
                        }
                        pointer.preventDefault();
                        if (trace != null) trace.markConsumed("disabled", w, EventPhase.AT_TARGET, true);
                        break;
                    }
                }
            }
            if (defaults && target instanceof Control<?, ?> control) {
                pointerFocusHandled = true;
                pointer.visit(target, EventPhase.AT_TARGET);
                if (event.action() == PointerAction.CANCEL || !pointer.isDefaultPrevented()) {
                    boolean wasStopped = pointer.isPropagationStopped();
                    boolean wasPrevented = pointer.isDefaultPrevented();
                    control.handlePointer(pointer);
                    if (trace != null) {
                        trace.recordHop(target, EventPhase.AT_TARGET, true,
                                !wasStopped && pointer.isPropagationStopped(),
                                !wasPrevented && pointer.isDefaultPrevented(),
                                false);
                    }
                } else if (event.action() == PointerAction.UP) {
                    boolean wasStopped = pointer.isPropagationStopped();
                    var cancel = new PointerEvent(event.pointerId(), event.kind(), event.tool(),
                            PointerAction.CANCEL, event.x(), event.y(), 0, 0, 0, false,
                            event.button(), event.buttonsMask(), event.modifiersMask(),
                            event.timestampNanos(), event.surfaceGeneration(),
                            event.presentedCommitVersion(), event.predictedScrollEpoch(),
                            event.scrollEpoch());
                    pointer.begin(cancel, target, part);
                    control.handlePointer(pointer);
                    pointer.restoreRouteState(event, wasStopped, true);
                }
            } else if (defaults && event.action() == PointerAction.DOWN && event.button() <= 1) {
                if (pointer.isDefaultPrevented() || FocusManager.isInert(target)) {
                    pointerFocusHandled = true;
                } else {
                    @Nullable Widget focusable = target;
                    @Nullable PartId focusPart = part;
                    while (focusable != null && !focusable.isFocusable()) {
                        // Never climb outside a modal focus trap to focus background content.
                        if (focusable.focusScope().trapFocus()) {
                            focusable = null;
                            break;
                        }
                        focusable = focusable.parent();
                        focusPart = null;
                    }
                    if (focusable != null) {
                        pointerFocusHandled = true;
                        runtime.focusManager().requestFocus(new FocusTarget(focusable, focusPart), false);
                    } else if (isInsideFocusTrap(target) || FocusManager.preservesFocusOnPointerDown(target)) {
                        pointerFocusHandled = true;
                    } else if (allowClearFocus) {
                        pointerFocusHandled = true;
                        runtime.focusManager().clearFocus();
                    }
                }
            }
            lastPointerDefaultPrevented = pointer.isDefaultPrevented();
            if (anyObservers) dispatcher.observe(pointer,
                    org.glavo.oruto.core.internal.CoreInternalAccess::deliverPointerObserved, trace);
            return stopped || pointer.isPropagationStopped();
        } finally {
            dragClaim = null;
            pointer.end();
            dispatcher.emitTrace(trace);
        }
    }

    /// Reports hover boundary changes only below the common ancestor.
    private static void boundary(@Nullable Widget start, @Nullable Widget other, boolean entered) {
        for (@Nullable Widget w = start; w != null; w = w.parent()) {
            if (w instanceof HoverBoundary observer) {
                for (@Nullable Widget p = other; p != null; p = p.parent()) if (p == w) return;
                observer.onHoverWithin(entered);
            }
        }
    }
}
