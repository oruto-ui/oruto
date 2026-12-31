package org.glavo.oruto.core.input;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.focus.FocusDirection;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer pointer and keyboard routing over committed geometry.
/// Listener traversal borrows one cursor and the same event instance from root to target and back.
@NotNullByDefault
public final class InputDispatcher {
    /// A gesture stays bound to one mount, even if the same widget is later reattached.
    @NotNullByDefault
    private static final class Capture {
        /// Device stream.
        final int id;
        /// Logical receiver of subsequent samples.
        final FocusTarget target;
        /// Whether competing gestures can interrupt the receiver.
        final PointerCaptureMode mode;
        /// Generation and surface when capture began.
        final MountId mount;
        /// Device surface that owns the interaction.
        final long surface;
        /// A delayed sample cannot belong to a gesture that started later.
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

    /// UI writer and owner of the published frame.
    private final UIRuntime runtime;
    /// One tracker keyed by mount, without a composite key per press.
    private final ClickSequenceTracker clicks = new ClickSequenceTracker();
    /// Primary hit subpart shared by all translucent branches of one press.
    private @Nullable PartId lastClickPart;
    /// Surface on which the previous press was routed.
    private long clickSurface;
    /// Arbitration across the routes visited by each press.
    private final GestureArenaManager gestureArena;
    /// Consumed composition keys keep ownership of repeats and release after a commit clears preedit.
    private final boolean[] composingKeys = new boolean[PhysicalKey.values().length];
    /// Small list of active pointers. Integer ids are never boxed.
    private final List<Capture> captures = new ArrayList<>();
    /// Tracks whether the most recent routePointer call had default prevented.
    private boolean lastPointerDefaultPrevented;
    /// Tracks whether any visited target handled focus during the current pointer dispatch.
    private boolean pointerFocusHandled;
    /// Target first, then its ancestors.
    private @Nullable Widget[] path = new @Nullable Widget[16];
    /// Pointer cursor shared across synchronous routes.
    private final RoutedEventContext<PointerEvent> pointer = new RoutedEventContext<>();
    /// Keyboard cursor shared across synchronous routes.
    private final RoutedEventContext<KeyEvent> keyboard = new RoutedEventContext<>();
    /// Hover is independent of drag capture.
    private @Nullable Widget hovered;
    /// Independent control-part hover.
    private @Nullable PartId hoveredPart;
    /// Active sample, also guarding against reentrancy.
    private @Nullable Object pending;
    /// Pose accompanying the pending sample across entry to the event batch.
    private @Nullable EvaluatedPose pendingPose;
    /// Pinned only while delivering an event or refreshing hover.
    private @Nullable EvaluatedPose activePose;
    /// Result of the current event batch.
    private boolean delivered;
    /// Whether the active key dispatch must report explicit consumption.
    private boolean keyRequireConsumption;
    /// Reused across idle-to-event transitions.
    private final Runnable process = this::processPending;

    /// Mount-scoped shortcuts for windows without a focused target.
    private final List<Predicate<KeyEvent>> unfocusedKeys = new ArrayList<>();

    /// Registers a fallback for keys without a focus route. Run the returned action to unsubscribe.
    public Runnable onUnfocusedKey(Predicate<KeyEvent> handler) {
        runtime.checkThread();
        unfocusedKeys.add(handler);
        return () -> unfocusedKeys.remove(handler);
    }

    /// Optional interceptor preceding focus resolution.
    private @Nullable Predicate<KeyEvent> keyFilter;
    /// Optional interceptor for validated, uncaptured pointer input.
    private @Nullable Predicate<PointerEvent> pointerFilter;

    /// Sets a pre-routing shortcut filter. Returning true consumes the event even without focus.
    public void setKeyFilter(@Nullable Predicate<KeyEvent> filter) {
        runtime.checkThread();
        keyFilter = filter;
    }

    /// Sets a pre-routing pointer filter. Returning true consumes the event before dispatch.
    public void setPointerFilter(@Nullable Predicate<PointerEvent> filter) {
        runtime.checkThread();
        pointerFilter = filter;
    }

    /// Uses the supplied UI writer's focus and hit snapshots.
    public InputDispatcher(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime);
        gestureArena = new GestureArenaManager(runtime, this);
    }

    /// Pointer arbitration for this writer.
    public GestureArenaManager gestureArena() {
        return gestureArena;
    }

    /// Disarms raw competitors before notifying the winner.
    void onArenaWinnerAccepted(int pointerId) {
        @Nullable var active = capture(pointerId);
        if (active != null && active.mode == PointerCaptureMode.INTERRUPTIBLE) abort(active);
    }

    /// Delivers a pointer sample. Stale, blocked and speculative scroll clicks return false.
    public boolean dispatch(PointerEvent event) {
        return dispatch(event, null);
    }

    /// Routes the sample against one presentation, preserving its viewport coordinates.
    public boolean dispatch(PointerEvent event, @Nullable EvaluatedPose visualPose) {
        if (event.action() == PointerAction.DOWN) runtime.accessKeyManager().onPointerDown();
        return dispatchEvent(event, visualPose);
    }

    /// Pose pinned to the synchronous route, or null outside delivery.
    public @Nullable EvaluatedPose activePose() {
        runtime.checkThread();
        return activePose;
    }

    /// Routes a key to the focused widget or performs focus traversal.
    public boolean dispatch(KeyEvent event) {
        return dispatchEvent(event, null);
    }

    /// Routes a key and reports whether a handler prevented its default action.
    public boolean dispatchConsumed(KeyEvent event) {
        runtime.checkThread();
        if (pending != null) throw new IllegalStateException("Reentrant input dispatch");
        keyRequireConsumption = true;
        try {
            return dispatchEvent(event, null);
        } finally {
            keyRequireConsumption = false;
        }
    }

    /// Queue for synthetic events triggered synchronously inside another event callback (e.g. OSK keycaps).
    private final java.util.ArrayDeque<Object> deferred = new java.util.ArrayDeque<>();
    /// Routes a key immediately when idle, or appends it to drain synchronously after the active event.
    public boolean dispatchOrEnqueue(KeyEvent event) {
        runtime.checkThread();
        if (pending == null) {
            return dispatch(event);
        }
        deferred.addLast(Objects.requireNonNull(event));
        return true;
    }

    /// A host can dispatch several samples inside one explicit batch.
    private boolean dispatchEvent(Object event, @Nullable EvaluatedPose pose) {
        runtime.checkThread();
        if (pending != null) throw new IllegalStateException("Reentrant input dispatch");
        pending = Objects.requireNonNull(event);
        pendingPose = pose;
        try {
            if (runtime.currentPhase() == CommitPhase.EVENT_BATCH) processPending();
            else runtime.runEventBatch(process);
            boolean firstDelivered = delivered;
            while (!deferred.isEmpty()) {
                pending = deferred.removeFirst();
                pendingPose = null;
                if (runtime.currentPhase() == CommitPhase.EVENT_BATCH) processPending();
                else runtime.runEventBatch(process);
            }
            return firstDelivered;
        } finally {
            deferred.clear();
            pendingPose = null;
            pending = null;
        }
    }

    /// Processes the active sample under event-phase permissions.
    private void processPending() {
        activePose = pendingPose == null ? runtime.visualPose() : pendingPose;
        try {
            delivered = pending instanceof PointerEvent event ? pointerEvent(event)
                    : pending instanceof UINavigationEvent intent ? navigation(intent)
                    : keyEvent((KeyEvent) Objects.requireNonNull(pending), keyRequireConsumption);
        } finally {
            activePose = null;
        }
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
    public @Nullable FocusTarget capturedTarget(int pointerId) {
        runtime.checkThread();
        @Nullable Capture capture = capture(pointerId);
        return capture == null ? null : capture.target;
    }

    /// Deferred until traversal finishes so cancellation can reuse the route cursor.
    private @Nullable Widget dragClaim;

    /// Claims the current move for an ancestor after cancelling the pressed child.
    public void claimPointerDrag(Widget receiver) {
        tryClaimPointerDrag(receiver);
    }

    /// Requests drag takeover and reports whether the receiver may start moving content.
    public boolean tryClaimPointerDrag(Widget receiver) {
        runtime.checkThread();
        if (!(pending instanceof PointerEvent event) || event.action() != PointerAction.MOVE)
            throw new IllegalStateException("A drag requires a pointer move");
        if (pointer.currentTarget() != receiver) throw new IllegalArgumentException("Expected current receiver");
        @Nullable var previous = capture(event.pointerId());
        if (previous != null && previous.mode == PointerCaptureMode.EXCLUSIVE && previous.target.widget() != receiver) {
            return false;
        }
        dragClaim = receiver;
        return true;
    }

    /// Exclusively captures subsequent samples, including those outside the original hit box.
    public void setPointerCapture(int pointerId, Widget widget, @Nullable PartId partId) {
        setPointerCapture(pointerId, widget, partId, PointerCaptureMode.EXCLUSIVE);
    }

    /// Captures subsequent samples with an explicit gesture takeover policy.
    public void setPointerCapture(int pointerId, Widget widget, @Nullable PartId partId, PointerCaptureMode mode) {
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
            gestureArena.onExclusiveCaptureAcquired(pointerId, widget);
        }
    }

    /// Releases a capture, if present.
    public void releasePointerCapture(int pointerId) {
        runtime.checkThread();
        @Nullable Capture active = capture(pointerId);
        if (active != null) captures.remove(active);
    }

    /// Drops every reference to the retiring generation before running cancellation listeners.
    public void onUnmount(Widget widget) {
        runtime.checkThread();
        clicks.resetIfKey(widget.mountId());
        if (clicks.count() == 0) lastClickPart = null;
        if (hovered == widget) {
            hovered = null;
            hoveredPart = null;
        }
        @Nullable Throwable failure = null;
        try {
            gestureArena.onUnmount(widget);
        } catch (RuntimeException | Error ex) {
            failure = ex;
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
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Re-evaluates hover state for a stationary pointer after layout, scroll, or overlay changes.
    public void refreshHover(float x, float y, PointerKind kind, long timestampNanos) {
        runtime.checkThread();
        refreshHover(x, y, kind, timestampNanos, runtime.lastHitTestSnapshot(), runtime.visualPose());
    }

    /// Re-evaluates hover against the geometry and transforms of the same presentation.
    public void refreshHover(float x, float y, PointerKind kind, long timestampNanos,
                             @Nullable HitTestSnapshot frame, @Nullable EvaluatedPose pose) {
        runtime.checkThread();
        if (kind == PointerKind.TOUCH || pending != null || frame == null
                || frame.surfaceGeneration() != runtime.surfaceGeneration()) return;
        int index = frame.hitIndex(x, y, kind, frame.entries().size(), pose);
        var sample = new PointerEvent(1, kind, PointerAction.MOVE, x, y, timestampNanos,
                frame.surfaceGeneration(), frame.commitVersion());
        pending = sample;
        activePose = pose;
        try {
            var entry = index >= 0 ? frame.entries().get(index) : null;
            if (runtime.currentPhase() == CommitPhase.IDLE) runtime.runEventBatch(() -> hover(entry));
            else hover(entry);
        } finally {
            activePose = null;
            pending = null;
        }
    }

    /// Clears hover and cancels all active pointer captures (for example on window deactivation).
    public void cancelAllInteractions() {
        runtime.checkThread();
        clicks.reset();
        lastClickPart = null;
        Arrays.fill(composingKeys, false);
        @Nullable Throwable failure = null;
        try {
            gestureArena.cancelAll();
        } catch (RuntimeException | Error ex) {
            failure = ex;
        }
        try {
            Signal.batch(() -> {
                runtime.dragManager().cancel();
                if (hovered != null) hover(null);
            });
        } catch (RuntimeException | Error ex) {
            if (failure == null) failure = ex;
            else if (failure != ex) failure.addSuppressed(ex);
        }
        for (int i = captures.size() - 1; i >= 0; i--) {
            if (i >= captures.size()) continue;
            try {
                abort(captures.get(i));
            } catch (RuntimeException | Error ex) {
                if (failure == null) failure = ex;
                else if (failure != ex) failure.addSuppressed(ex);
            }
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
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
        @Nullable HitTestEntry prior = old.hitTest(event.x(), event.y(), event.kind(), activePose);
        if (index < 0) return prior == null;
        var next = frame.entries().get(index);
        return prior != null && prior.widget() == next.widget() && prior.mountId().equals(next.mountId())
                && prior.partId() == next.partId() && !prior.disabled()
                && (event.action() != PointerAction.DOWN && event.action() != PointerAction.UP
                        || frame.sameScrollContext(old, next.widget()));
    }

    /// A drag can finish outside its target. A delayed release must not turn a miss into a click.
    private boolean validRelease(PointerEvent event, HitTestSnapshot frame, Capture capture, int index) {
        if (speculativeClick(event, frame, capture.target.widget())) return false;
        if (event.action() != PointerAction.UP || event.presentedCommitVersion() == frame.commitVersion()) return true;
        @Nullable HitTestSnapshot old = runtime.hitTestSnapshot(event.presentedCommitVersion());
        if (old == null || old.surfaceGeneration() != event.surfaceGeneration()
                || !frame.sameScrollContext(old, capture.target.widget())) return false;
        @Nullable HitTestEntry prior = old.hitTest(event.x(), event.y(), event.kind(), activePose);
        @Nullable HitTestEntry now = index < 0 ? null : frame.entries().get(index);
        if (now != null && now.widget() == capture.target.widget()) {
            return prior != null && prior.widget() == capture.target.widget();
        }
        if (prior != null && prior.widget() == capture.target.widget()) {
            return presented(event, frame, index);
        }
        return now == null || now.policy() != HitTestPolicy.MODAL_BARRIER;
    }

    /// Resolves current hit geometry before applying capture and translucent pass-through.
    private boolean pointerEvent(PointerEvent event) {
        @Nullable HitTestSnapshot frame = runtime.lastHitTestSnapshot();
        boolean transform = event.action() == PointerAction.MAGNIFY || event.action() == PointerAction.ROTATE;
        @Nullable Capture active = transform ? null : capture(event.pointerId());
        if (frame == null || event.surfaceGeneration() != runtime.surfaceGeneration()
                || event.surfaceGeneration() != frame.surfaceGeneration()) {
            if (transform) return false;
            clicks.reset();
            lastClickPart = null;
            gestureArena.cancelPointer(event.pointerId());
            if (active != null && active.surface != runtime.surfaceGeneration()) {
                abort(active);
            }
            return false;
        }
        if (event.presentedCommitVersion() > frame.commitVersion()
                || active != null && event.presentedCommitVersion() < active.firstVersion) return false;
        if (transform) return routeRawPointer(event, frame, null);
        int id = event.pointerId();
        if (event.action() == PointerAction.DOWN) {
            gestureArena.cancelPointer(id);
            if (active != null) abort(active);
            try {
                boolean routed = routeRawPointer(event, frame, capture(id));
                @Nullable var cap = capture(id);
                boolean exclusive = cap != null && cap.mode == PointerCaptureMode.EXCLUSIVE;
                gestureArena.closeEnrollment(id, exclusive ? cap.target.widget() : null, cap != null && !exclusive);
                return routed;
            } catch (RuntimeException | Error ex) {
                gestureArena.cancelPointer(id);
                throw ex;
            } finally {
                gestureArena.clearEnrollment();
            }
        }
        if (!gestureArena.hasAnyActiveArena() || event.action() != PointerAction.MOVE
                && event.action() != PointerAction.UP && event.action() != PointerAction.CANCEL) {
            return routeRawPointer(event, frame, active);
        }
        try {
            if (gestureArena.dispatch(event)) {
                if (event.action() != PointerAction.MOVE) releasePointerCapture(id);
                return true;
            }
            return routeRawPointer(event, frame, capture(id));
        } finally {
            if (event.action() == PointerAction.UP) gestureArena.finishUp(id);
            else if (event.action() == PointerAction.CANCEL) gestureArena.cancelPointer(id);
        }
    }

    /// Preserves raw drag, hover and control behavior for unclaimed samples.
    private boolean routeRawPointer(PointerEvent event, HitTestSnapshot frame, @Nullable Capture active) {
        int index = frame.hitIndex(event.x(), event.y(), event.kind(), frame.entries().size(), activePose);
        if (active != null && (active.surface != event.surfaceGeneration()
                || !active.mount.equals(active.target.widget().mountId())
                || frame.isBlocked(active.target.widget(), active.target.partId(), activePose)
                || !validRelease(event, frame, active, index))) {
            abort(active);
            return false;
        }
        if (active == null && !presented(event, frame, index)) return false;
        if (active == null && pointerFilter != null && pointerFilter.test(event)) return true;
        if (active == null && event.action() == PointerAction.DOWN) {
            @Nullable Widget target = index < 0 ? null : frame.entries().get(index).widget();
            for (var overlay : frame.overlays()) {
                if (!overlay.isMounted() || frame.isBlocked(overlay, null, activePose)) continue;
                @Nullable Widget owner = target;
                while (owner != null && owner != overlay) owner = owner.parent();
                if (owner == null) overlay.onOutsidePress();
            }
        }
        boolean transform = event.action() == PointerAction.MAGNIFY || event.action() == PointerAction.ROTATE;
        if (!transform && event.kind() != PointerKind.TOUCH) {
            boolean leave = event.action() == PointerAction.LEAVE || event.action() == PointerAction.CANCEL;
            hover(!leave && index >= 0 ? frame.entries().get(index) : null);
        }
        if (event.action() == PointerAction.DOWN || event.action() == PointerAction.SCROLL) dismissHints();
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
                gestureArena.enrollBranch(event, entry.widget(), entry.partId());
            }
            boolean stopped = routePointer(event, entry.widget(), entry.partId(), true, !passThrough);
            downPrevented |= lastPointerDefaultPrevented;
            if (!passThrough || stopped || !transform && capture(event.pointerId()) != null
                    || frame.commitVersion() != event.presentedCommitVersion()) {
                pointerFocusHandled = true;
                break;
            }
            index = frame.hitIndex(event.x(), event.y(), event.kind(), index, activePose);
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

    /// Runs the listener route before any target behavior. A prevented release still disarms the control.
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
        try {
            traverse(pointer, Widget::deliverPointer);
            if (dragClaim != null) {
                var receiver = dragClaim;
                dragClaim = null;
                @Nullable var previous = capture(event.pointerId());
                if (previous == null || previous.target.widget() == receiver
                        || previous.mode == PointerCaptureMode.INTERRUPTIBLE) {
                    if (previous != null && previous.target.widget() != receiver) abort(previous);
                    setPointerCapture(event.pointerId(), receiver, null);
                    lastPointerDefaultPrevented = true;
                    return true;
                }
            }
            boolean stopped = pointer.isPropagationStopped();
            if (defaults && (event.action() == PointerAction.DOWN || event.action() == PointerAction.UP)) {
                for (@Nullable Widget w = target; w != null; w = w.parent()) {
                    if (w.isDisabled()) {
                        if (event.action() == PointerAction.DOWN) return true;
                        pointer.preventDefault();
                        break;
                    }
                }
            }
            if (defaults && target instanceof Control<?, ?> control) {
                pointerFocusHandled = true;
                pointer.visit(target, EventPhase.AT_TARGET);
                if (event.action() == PointerAction.CANCEL || !pointer.isDefaultPrevented()) {
                    control.handlePointer(pointer);
                } else if (event.action() == PointerAction.UP) {
                    var cancel = new PointerEvent(event.pointerId(), event.kind(), event.tool(),
                            PointerAction.CANCEL, event.x(), event.y(), 0, 0, 0, false,
                            event.button(), event.buttonsMask(), event.modifiersMask(),
                            event.timestampNanos(), event.surfaceGeneration(),
                            event.presentedCommitVersion(), event.predictedScrollEpoch(),
                            event.scrollEpoch());
                    pointer.begin(cancel, target, part);
                    control.handlePointer(pointer);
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
                    } else if (isInsideFocusTrap(target)) {
                        pointerFocusHandled = true;
                    } else if (allowClearFocus) {
                        pointerFocusHandled = true;
                        runtime.focusManager().clearFocus();
                    }
                }
            }
            lastPointerDefaultPrevented = pointer.isDefaultPrevented();
            return stopped || pointer.isPropagationStopped();
        } finally {
            dragClaim = null;
            pointer.end();
        }
    }

    /// Composition commands belong exclusively to the active IME target.
    private boolean keyEvent(KeyEvent event) { return keyEvent(event, false); }

    /// Semantic cancel needs to distinguish consumed keys from merely delivered ones.
    private boolean keyEvent(KeyEvent event, boolean requireConsumption) {
        if (runtime.accessKeyManager().onKeyEvent(event)) return true;
        if (event.action() == KeyAction.DOWN && event.physicalKey() == PhysicalKey.ESCAPE) {
            if (runtime.focusManager().exitEditMode()) return true;
            dismissHints();
            if (runtime.dragManager().cancelOnEscape()) return true;
        }
        if (keyFilter != null && keyFilter.test(event)) return true;
        int key = event.physicalKey().ordinal();
        if (composingKeys[key]) {
            if (event.action() != KeyAction.REPEAT) composingKeys[key] = false;
            if (event.action() != KeyAction.DOWN) return true;
        }
        @Nullable FocusTarget focus = runtime.focusManager().currentFocus();
        @Nullable HitTestSnapshot frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()) return false;
        if (focus == null) {
            for (int i = unfocusedKeys.size() - 1; i >= 0; i--)
                if (unfocusedKeys.get(i).test(event)) return true;
            if (event.action() == KeyAction.DOWN && runtime.tryDispatchAccelerator(event, null, frame)) return true;
            return navigate(event);
        }
        if (frame.isBlocked(focus.widget(), focus.partId(), activePose)) return navigate(event);
        Widget target = focus.widget();
        keyboard.begin(event, target, focus.partId());
        try {
            if (target instanceof TextInputClient input && input.hasPreedit() && switch (event.physicalKey()) {
                case ENTER, ESCAPE, SPACE -> true;
                default -> false;
            }) {
                composingKeys[key] = event.action() != KeyAction.UP;
                input.handleKey(keyboard);
                return true;
            }
            if (event.action() == KeyAction.DOWN && !(target instanceof TextInputClient editor && editor.hasPreedit())) {
                for (@Nullable Widget w = target; w != null; w = w.parent()) {
                    var handle = w.focusHandle();
                    int primaryMask = w.environment().get(Environment.PRIMARY_MODIFIER_MASK);
                    if (handle != null && handle.matchesShortcut(event, primaryMask)) {
                        if (w != target && isShortcutOverridden(event, target, w)) break;
                        if (handle.runShortcut(event, primaryMask)) return true;
                    }
                }
            }
            traverse(keyboard, Widget::deliverKey);
            if (frame.isBlocked(target, focus.partId(), activePose)) return true;
            if (!keyboard.isDefaultPrevented() && target instanceof Control<?, ?> control) {
                keyboard.visit(target, EventPhase.AT_TARGET);
                control.handleKey(keyboard);
            }
            if (!keyboard.isDefaultPrevented() && event.action() == KeyAction.DOWN
                    && runtime.tryDispatchAccelerator(event, focus, frame)) {
                keyboard.preventDefault();
                return true;
            }
            if (!keyboard.isDefaultPrevented()) navigate(event);
            return !requireConsumption || keyboard.isDefaultPrevented();
        } finally {
            keyboard.end();
        }
    }

    /// Unclaimed physical navigation keys move the keyboard focus.
    private boolean navigate(KeyEvent event) {
        if (event.action() == KeyAction.UP) return false;
        int mods = event.modifiersMask();
        if ((mods & (KeyEvent.CTRL | KeyEvent.ALT | KeyEvent.META)) != 0) return false;
        boolean shift = (mods & KeyEvent.SHIFT) != 0;
        var focus = runtime.focusManager();
        return switch (event.physicalKey()) {
            case TAB -> !shift ? focus.moveFocusNext() : focus.moveFocusPrevious();
            case LEFT -> !shift && focus.moveFocusDirection(FocusDirection.LEFT);
            case RIGHT -> !shift && focus.moveFocusDirection(FocusDirection.RIGHT);
            case UP -> !shift && focus.moveFocusDirection(FocusDirection.UP);
            case DOWN -> !shift && focus.moveFocusDirection(FocusDirection.DOWN);
            default -> false;
        };
    }

    /// Borrows one path for both directions. Handler exceptions cannot retain the tree.
    private <E> void traverse(RoutedEventContext<E> cx, BiConsumer<Widget, RoutedEventContext<E>> deliver) {
        int count = 0;
        try {
            for (@Nullable Widget widget = cx.target(); widget != null; widget = widget.parent()) {
                if (count == path.length) path = Arrays.copyOf(path, count * 2);
                path[count++] = widget;
            }
            for (int i = count - 1; i > 0; i--) {
                var widget = Objects.requireNonNull(path[i]);
                cx.visit(widget, EventPhase.CAPTURING);
                deliver.accept(widget, cx);
                if (cx.isPropagationStopped()) return;
            }
            cx.visit(cx.target(), EventPhase.AT_TARGET);
            deliver.accept(cx.target(), cx);
            for (int i = 1; i < count && !cx.isPropagationStopped(); i++) {
                var widget = Objects.requireNonNull(path[i]);
                cx.visit(widget, EventPhase.BUBBLING);
                deliver.accept(widget, cx);
            }
        } finally {
            Arrays.fill(path, 0, count, null);
        }
    }

    /// Whether the currently dispatched group navigation event may promote a TextInputClient to primary focus.
    private boolean promoteGroupTextInput = true;

    /// Routes a semantic intent within the current focus scope or bound navigation group.
    public boolean dispatch(UINavigationEvent event) {
        return dispatch(event, true);
    }

    /// Routes a semantic intent with explicit control over promoting confirmed text inputs to primary focus.
    public boolean dispatch(UINavigationEvent event, boolean promoteTextInput) {
        boolean prev = this.promoteGroupTextInput;
        this.promoteGroupTextInput = promoteTextInput;
        try {
            return dispatchEvent(event, null);
        } finally {
            this.promoteGroupTextInput = prev;
        }
    }

    /// Allows routed handlers to replace defaults before focus or activation changes.
    private boolean navigation(UINavigationEvent event) {
        var manager = runtime.focusManager();
        @Nullable var frame = runtime.lastHitTestSnapshot();
        if (frame == null || frame.surfaceGeneration() != runtime.surfaceGeneration()) return false;
        if (event.targetGroup() != null) {
            return groupNavigation(event, event.targetGroup(), frame, manager);
        }
        manager.validateFocus();
        @Nullable var focus = manager.currentFocus();
        @Nullable var target = focus == null ? manager.navigationRoot(frame) : focus.widget();
        if (target == null || frame.isBlocked(target, focus == null ? null : focus.partId(), activePose)) return false;
        var context = new RoutedEventContext<UINavigationEvent>();
        context.begin(event, target, focus == null ? null : focus.partId());
        try {
            traverse(context, Widget::deliverNavigation);
            if (context.isDefaultPrevented()) return true;
        } finally { context.end(); }
        manager.validateFocus();
        focus = manager.currentFocus();
        if (manager.isEditing()) {
            if (focus != null && focus.widget() instanceof FocusEditable editable) {
                int steps = event.stepCount();
                return switch (event.action()) {
                    case STEP_NEXT, RIGHT, UP -> editable.handleEditStep(focus.partId(), steps);
                    case STEP_PREV, LEFT, DOWN -> editable.handleEditStep(focus.partId(), -steps);
                    case CONFIRM, CANCEL -> manager.exitEditMode();
                    default -> false;
                };
            }
            manager.exitEditMode();
        }
        return switch (event.action()) {
            case STEP_NEXT -> {
                boolean moved = false;
                for (int i = 0; i < event.stepCount(); i++) {
                    if (manager.moveFocusNext(FocusOrigin.ENCODER)) moved = true;
                    else break;
                }
                yield moved;
            }
            case STEP_PREV -> {
                boolean moved = false;
                for (int i = 0; i < event.stepCount(); i++) {
                    if (manager.moveFocusPrevious(FocusOrigin.ENCODER)) moved = true;
                    else break;
                }
                yield moved;
            }
            case UP, DOWN, LEFT, RIGHT -> manager.moveFocusDirection(FocusDirection.valueOf(event.action().name()), FocusOrigin.GAMEPAD);
            case CONFIRM -> {
                if (focus == null) yield manager.moveFocusNext(FocusOrigin.GAMEPAD);
                if (focus.widget() instanceof FocusEditable editable && editable.supportsEditMode(focus.partId()))
                    yield manager.enterEditMode();
                yield activate(PhysicalKey.ENTER, event);
            }
            case CANCEL -> {
                boolean handled = activate(PhysicalKey.ESCAPE, event);
                if (!handled && target instanceof TextInputClient) manager.clearFocus();
                yield handled || target instanceof TextInputClient;
            }
            default -> false;
        };
    }

    /// Routes a navigation intent strictly inside {@code group} without disturbing primary keyboard/IME focus.
    private boolean groupNavigation(UINavigationEvent event,
                                    org.glavo.oruto.core.focus.NavigationGroupId group,
                                    HitTestSnapshot frame,
                                    org.glavo.oruto.core.focus.FocusManager manager) {
        manager.validateGroupCursors(frame);
        @Nullable FocusTarget focus = manager.groupTarget(group);
        @Nullable Widget target = focus != null ? focus.widget() : manager.findGroupRoot(frame, group);
        @Nullable PartId part = focus == null ? null : focus.partId();
        if (target == null || org.glavo.oruto.core.focus.FocusManager.isInert(target)
                || frame.isBlocked(target, part, activePose)) {
            return false;
        }
        var context = new RoutedEventContext<UINavigationEvent>();
        context.begin(event, target, part);
        try {
            traverse(context, Widget::deliverNavigation);
            if (context.isDefaultPrevented()) return true;
        } finally {
            context.end();
        }
        manager.validateGroupCursors(frame);
        focus = manager.groupTarget(group);
        if (manager.isGroupEditing(group)) {
            if (focus != null && focus.widget() instanceof FocusEditable editable) {
                int steps = event.stepCount();
                return switch (event.action()) {
                    case STEP_NEXT, RIGHT, UP -> editable.handleEditStep(focus.partId(), steps);
                    case STEP_PREV, LEFT, DOWN -> editable.handleEditStep(focus.partId(), -steps);
                    case CONFIRM, CANCEL -> manager.exitGroupEditMode(group);
                    default -> false;
                };
            }
            manager.exitGroupEditMode(group);
        }
        return switch (event.action()) {
            case STEP_NEXT -> {
                boolean moved = false;
                for (int i = 0; i < event.stepCount(); i++) {
                    if (manager.moveGroupFocusNext(group, FocusOrigin.ENCODER)) moved = true;
                    else break;
                }
                yield moved;
            }
            case STEP_PREV -> {
                boolean moved = false;
                for (int i = 0; i < event.stepCount(); i++) {
                    if (manager.moveGroupFocusPrevious(group, FocusOrigin.ENCODER)) moved = true;
                    else break;
                }
                yield moved;
            }
            case UP, DOWN, LEFT, RIGHT -> manager.moveGroupFocusDirection(
                    group, FocusDirection.valueOf(event.action().name()), FocusOrigin.GAMEPAD);
            case CONFIRM -> {
                if (focus == null) yield manager.moveGroupFocusNext(group, FocusOrigin.GAMEPAD);
                if (promoteGroupTextInput && focus.widget() instanceof TextInputClient) {
                    yield manager.requestFocus(focus, FocusOrigin.GAMEPAD);
                }
                if (focus.widget() instanceof FocusEditable editable && editable.supportsEditMode(focus.partId())) {
                    yield manager.enterGroupEditMode(group);
                }
                yield activateTarget(focus, PhysicalKey.ENTER, event);
            }
            case CANCEL -> {
                if (focus == null) yield false;
                yield activateTarget(focus, PhysicalKey.ESCAPE, event);
            }
            default -> false;
        };
    }

    /// Dispatches a synthetic key press/release directly to {@code focus} without altering primary focus.
    private boolean activateTarget(FocusTarget focus, PhysicalKey key, UINavigationEvent event) {
        var down = new KeyEvent(KeyAction.DOWN, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos());
        var up = new KeyEvent(KeyAction.UP, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos());
        boolean consumed = deliverSyntheticKey(focus, down);
        deliverSyntheticKey(focus, up);
        return consumed;
    }

    /// Delivers one synthetic key event strictly to {@code focus} and its ancestor chain.
    private boolean deliverSyntheticKey(FocusTarget focus, KeyEvent keyEvent) {
        var ctx = new RoutedEventContext<KeyEvent>();
        ctx.begin(keyEvent, focus.widget(), focus.partId());
        try {
            traverse(ctx, Widget::deliverKey);
            if (!ctx.isDefaultPrevented() && focus.widget() instanceof Control<?, ?> control) {
                control.handleKey(ctx);
            }
            return ctx.isDefaultPrevented();
        } finally {
            ctx.end();
        }
    }

    /// Bubbles a {@link ShortcutOverrideEvent} from {@code target} up to (excluding) {@code owner}.
    private static boolean isShortcutOverridden(KeyEvent event, Widget target, Widget owner) {
        var overrideEvent = new ShortcutOverrideEvent(event, target);
        for (@Nullable Widget cur = target; cur != null && cur != owner; cur = cur.parent()) {
            var handler = cur.shortcutOverrideHandler();
            if (handler != null) {
                handler.accept(overrideEvent);
                if (overrideEvent.isOverridden()) return true;
            }
            if (cur instanceof Control<?, ?> control && control.claimsInputMapOverride(event)) {
                return true;
            }
        }
        return false;
    }

    /// Reuses control behavior without changing host input modality.
    private boolean activate(PhysicalKey key, UINavigationEvent event) {
        boolean consumed = keyEvent(new KeyEvent(KeyAction.DOWN, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos()), true);
        keyEvent(new KeyEvent(KeyAction.UP, key, LogicalKey.named(key), null, false, null, 0, event.timestampNanos()));
        return consumed;
    }

    /// Mounted non-activating hints that respond to global dismissal.
    private final java.util.ArrayList<Runnable> dismissals = new java.util.ArrayList<>();

    /// Registers dismissal of non-activating hints without replacing application filters.
    public void onTransientDismiss(org.glavo.oruto.base.reactive.EffectScope scope, Runnable listener) {
        dismissals.add(listener);
        scope.onDispose(() -> dismissals.remove(listener));
    }

    /// Closes transient hints without consuming the triggering event.
    private void dismissHints() {
        if (dismissals.isEmpty()) return;
        var snapshot = List.copyOf(dismissals);
        for (int i = snapshot.size() - 1; i >= 0; i--) snapshot.get(i).run();
    }

    /// Reports changes only below the common ancestor.
    private static void boundary(@Nullable Widget start, @Nullable Widget other, boolean entered) {
        for (@Nullable Widget w = start; w != null; w = w.parent()) {
            if (w instanceof HoverBoundary observer) {
                for (@Nullable Widget p = other; p != null; p = p.parent()) if (p == w) return;
                observer.onHoverWithin(entered);
            }
        }
    }

}
