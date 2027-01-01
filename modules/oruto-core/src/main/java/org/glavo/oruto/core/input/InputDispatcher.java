package org.glavo.oruto.core.input;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.reactive.Subscription;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer pointer and keyboard routing over committed geometry.
/// Listener traversal borrows one cursor and the same event instance from root to target and back.
@NotNullByDefault
public final class InputDispatcher {
    /// UI writer and owner of the published frame.
    private final UIRuntime runtime;
    /// Arbitration across the routes visited by each press.
    private final GestureArenaManager gestureArena;
    /// Coordinates pointer capture, drag takeover, hover transitions, and causal hit validation.
    private final PointerRouteCoordinator pointers;
    /// Routes keyboard events, IME protection, navigation intents, and transient dismissals.
    private final KeyAndNavRouter keys;
    /// Target first, then its ancestors.
    private @Nullable Widget[] path = new @Nullable Widget[16];
    /// Queue for synthetic events triggered synchronously inside another event callback.
    private final ArrayDeque<Object> deferred = new ArrayDeque<>();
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
    /// Whether the pending confirmation can promote a grouped text input to primary focus.
    private boolean promoteTextInput;
    /// Reused across idle-to-event transitions.
    private final Runnable process = this::processPending;
    /// Optional diagnostic listener receiving immutable routing traces.
    private @Nullable EventTraceListener eventTraceListener;
    /// Optional predicate excluding routes whose target widget should not be traced (for example DevTools).
    private @Nullable Predicate<Widget> eventTraceExclusion;
    /// Monotonic sequence counter incremented only while {@link #eventTraceListener} is attached.
    private long eventTraceSequence;

    /// Uses the supplied UI writer's focus and hit snapshots.
    public InputDispatcher(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime);
        this.gestureArena = new GestureArenaManager(runtime, this);
        this.pointers = new PointerRouteCoordinator(this, runtime);
        this.keys = new KeyAndNavRouter(this, runtime);
    }

    /// Registers a fallback for keys without a focus route. Run the returned action to unsubscribe.
    public Runnable onUnfocusedKey(Predicate<KeyEvent> handler) {
        runtime.checkThread();
        return keys.onUnfocusedKey(handler);
    }

    /// Sets a pre-routing shortcut filter. Returning true consumes the event even without focus.
    public void setKeyFilter(@Nullable Predicate<KeyEvent> filter) {
        runtime.checkThread();
        keys.setKeyFilter(filter);
    }

    /// Sets a pre-routing pointer filter. Returning true consumes the event before dispatch.
    public void setPointerFilter(@Nullable Predicate<PointerEvent> filter) {
        runtime.checkThread();
        pointers.setPointerFilter(filter);
    }

    /// Installs or clears a diagnostic listener notified after each routed event completes.
    /// When {@code null}, dispatch performs a single null check and allocates zero trace objects.
    public void setEventTraceListener(@Nullable EventTraceListener listener) {
        runtime.checkThread();
        eventTraceListener = listener;
    }

    /// Returns the currently attached diagnostic event trace listener, or {@code null}.
    public @Nullable EventTraceListener eventTraceListener() {
        runtime.checkThread();
        return eventTraceListener;
    }

    /// Installs or clears a predicate excluding routes targeting matching widgets from tracing.
    public void setEventTraceExclusion(@Nullable Predicate<Widget> exclusion) {
        runtime.checkThread();
        eventTraceExclusion = exclusion;
    }

    /// Reports whether an event trace listener is currently attached.
    boolean isTracing() {
        return eventTraceListener != null;
    }

    /// Checks whether a trace targeting {@code widget} should be suppressed by {@link #eventTraceExclusion}.
    private boolean isTraceExcluded(@Nullable Widget widget) {
        @Nullable var exclusion = eventTraceExclusion;
        return exclusion != null && widget != null && exclusion.test(widget);
    }

    /// Starts a per-route trace recorder when tracing is enabled and {@code target} is not excluded.
    @Nullable EventTraceRecorder beginTrace(EventRouteKind kind, long timestampNanos, String summary,
                                            Widget target, @Nullable PartId part) {
        if (eventTraceListener == null || isTraceExcluded(target)) return null;
        return new EventTraceRecorder(++eventTraceSequence, timestampNanos, kind, summary, target.mountId(), part);
    }

    /// Emits a completed trace if a listener is still attached.
    void emitTrace(@Nullable EventTraceRecorder recorder) {
        @Nullable var listener = eventTraceListener;
        if (recorder != null && listener != null) {
            listener.onEventRouted(recorder.build());
        }
    }

    /// Emits a trace for an event consumed before normal tree traversal.
    void emitPreRouted(EventRouteKind kind, long timestampNanos, String summary,
                       @Nullable Widget target, @Nullable PartId part,
                       String consumerTag, @Nullable Widget consumer, @Nullable EventPhase phase,
                       boolean prevented) {
        @Nullable var listener = eventTraceListener;
        if (listener == null || isTraceExcluded(target)) return;
        var recorder = new EventTraceRecorder(++eventTraceSequence, timestampNanos, kind, summary,
                target == null ? null : target.mountId(), part);
        recorder.markConsumed(consumerTag, consumer, phase, prevented);
        listener.onEventRouted(recorder.build());
    }

    /// Registers an {@link EffectScope}-bound listener invoked when a pointer press lands outside {@code widget}.
    public Subscription onOutsidePointerPress(EffectScope scope, Widget widget, Consumer<PointerEvent> listener) {
        runtime.checkThread();
        return pointers.registerOutsidePress(scope, widget, listener);
    }

    /// Pointer arbitration for this writer.
    public GestureArenaManager gestureArena() {
        return gestureArena;
    }

    /// Disarms raw competitors before notifying the winner.
    void onArenaWinnerAccepted(int pointerId) {
        pointers.onArenaWinnerAccepted(pointerId);
    }

    /// Package-private accessor returning the pose pinned to the active synchronous route.
    @Nullable EvaluatedPose currentActivePose() {
        return activePose;
    }

    /// Package-private hook forwarding transient hint dismissal between coordinators.
    void dismissHints() {
        keys.dismissHints();
    }

    /// Delivers a pointer sample. Stale, blocked and speculative scroll clicks return false.
    public boolean dispatch(PointerEvent event) {
        return dispatch(event, null);
    }

    /// Routes the sample against one presentation, preserving its viewport coordinates.
    public boolean dispatch(PointerEvent event, @Nullable EvaluatedPose visualPose) {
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

    /// Routes a key immediately when idle, or appends it to drain synchronously after the active event.
    public boolean dispatchOrEnqueue(KeyEvent event) {
        runtime.checkThread();
        if (pending == null) return dispatch(event);
        deferred.addLast(Objects.requireNonNull(event));
        return true;
    }

    /// Routes a semantic intent immediately when idle, or appends it to drain synchronously after the active event.
    public boolean dispatchOrEnqueue(UINavigationEvent event) {
        runtime.checkThread();
        if (pending == null) return dispatch(event);
        deferred.addLast(Objects.requireNonNull(event));
        return true;
    }

    /// Routes a semantic intent within the current focus scope or bound navigation group.
    public boolean dispatch(UINavigationEvent event) {
        return dispatch(event, true);
    }

    /// Routes a semantic intent with explicit control over promoting confirmed text inputs to primary focus.
    public boolean dispatch(UINavigationEvent event, boolean promoteTextInput) {
        return dispatchEvent(event, null, promoteTextInput);
    }

    /// Routes a raw gamepad button event along the active focus chain before UI navigation synthesis.
    /// Returns {@code true} when any listener called {@link RoutedEventContext#preventDefault()}.
    public boolean dispatch(GamepadButtonEvent event) {
        return dispatchEvent(event, null);
    }

    /// Routes a raw gamepad axis event along the active focus chain before UI navigation synthesis.
    /// Returns {@code true} when any listener called {@link RoutedEventContext#preventDefault()}.
    public boolean dispatch(GamepadAxisEvent event) {
        return dispatchEvent(event, null);
    }

    /// Current receiver for a pointer, if captured.
    public @Nullable FocusTarget capturedTarget(int pointerId) {
        runtime.checkThread();
        return pointers.capturedTarget(pointerId);
    }

    /// Requests drag takeover and reports whether the receiver may start moving content.
    public boolean tryClaimPointerDrag(Widget receiver) {
        runtime.checkThread();
        return pointers.tryClaimPointerDrag(receiver, pending);
    }

    /// Exclusively captures subsequent samples, including those outside the original hit box.
    public void setPointerCapture(int pointerId, Widget widget, @Nullable PartId partId) {
        setPointerCapture(pointerId, widget, partId, PointerCaptureMode.EXCLUSIVE);
    }

    /// Captures subsequent samples with an explicit gesture takeover policy.
    public void setPointerCapture(int pointerId, Widget widget, @Nullable PartId partId, PointerCaptureMode mode) {
        pointers.setPointerCapture(pointerId, widget, partId, mode, pending, gestureArena);
    }

    /// Releases a capture, if present.
    public void releasePointerCapture(int pointerId) {
        runtime.checkThread();
        pointers.releasePointerCapture(pointerId);
    }

    /// Drops every reference to the retiring generation before running cancellation listeners.
    public void onUnmount(Widget widget) {
        runtime.checkThread();
        @Nullable Throwable failure = null;
        try {
            gestureArena.onUnmount(widget);
        } catch (RuntimeException | Error ex) {
            failure = ex;
        }
        failure = pointers.onUnmount(widget, failure);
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
        pending = new PointerEvent(1, kind, PointerAction.MOVE, x, y, timestampNanos,
                frame.surfaceGeneration(), frame.commitVersion());
        activePose = pose;
        try {
            if (runtime.currentPhase() == CommitPhase.IDLE) {
                runtime.runEventBatch(() -> pointers.updateHoverFromHit(frame, x, y, kind, pose));
            } else {
                pointers.updateHoverFromHit(frame, x, y, kind, pose);
            }
        } finally {
            activePose = null;
            pending = null;
        }
    }

    /// Clears hover and cancels all active pointer captures (for example on window deactivation).
    public void cancelAllInteractions() {
        runtime.checkThread();
        keys.resetComposingKeys();
        @Nullable Throwable failure = null;
        try {
            gestureArena.cancelAll();
        } catch (RuntimeException | Error ex) {
            failure = ex;
        }
        try {
            Signal.batch(() -> {
                @Nullable Throwable dragError = null;
                try {
                    runtime.dragManager().cancel();
                } catch (RuntimeException | Error ex) {
                    dragError = ex;
                }
                @Nullable Throwable pointerError = pointers.cancelAll(dragError);
                if (pointerError instanceof RuntimeException ex) throw ex;
                if (pointerError instanceof Error ex) throw ex;
            });
        } catch (RuntimeException | Error ex) {
            if (failure == null) failure = ex;
            else if (failure != ex) failure.addSuppressed(ex);
        }
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Registers a hint dismissal listener until the scope closes or the subscription is released.
    public Subscription subscribeTransientDismiss(EffectScope scope, Runnable listener) {
        runtime.checkThread();
        return keys.onTransientDismiss(scope, listener);
    }

    /// Registers an {@link EffectScope}-bound Escape cancellation hook consulted before drag/window fallback.
    public Subscription subscribeEscapeCancel(EffectScope scope, BooleanSupplier handler) {
        runtime.checkThread();
        return keys.onEscapeCancel(scope, handler);
    }

    /// Dispatches with the default focus promotion policy.
    private boolean dispatchEvent(Object event, @Nullable EvaluatedPose pose) {
        return dispatchEvent(event, pose, true);
    }

    /// A host can dispatch several samples inside one explicit batch.
    private boolean dispatchEvent(Object event, @Nullable EvaluatedPose pose, boolean promoteTextInput) {
        runtime.checkThread();
        if (pending != null) throw new IllegalStateException("Reentrant input dispatch");
        pending = Objects.requireNonNull(event);
        pendingPose = pose;
        this.promoteTextInput = promoteTextInput;
        try {
            if (runtime.currentPhase() == CommitPhase.EVENT_BATCH) processPending();
            else runtime.runEventBatch(process);
            boolean firstDelivered = delivered;
            while (!deferred.isEmpty()) {
                pending = deferred.removeFirst();
                pendingPose = null;
                this.promoteTextInput = true;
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
            delivered = pending instanceof PointerEvent event ? pointers.pointerEvent(event, gestureArena)
                    : pending instanceof UINavigationEvent intent ? keys.navigation(intent, promoteTextInput)
                    : pending instanceof GamepadButtonEvent button ? keys.gamepadButton(button)
                    : pending instanceof GamepadAxisEvent axis ? keys.gamepadAxis(axis)
                    : keys.keyEvent((KeyEvent) Objects.requireNonNull(pending), keyRequireConsumption);
        } finally {
            activePose = null;
        }
    }

    /// Borrows one path for both directions; handler exceptions cannot retain the tree.
    /// Returns whether any widget along the route has registered a post-route observer.
    <E> boolean traverse(RoutedEventContext<E> cx, BiConsumer<Widget, RoutedEventContext<E>> deliver) {
        return traverse(cx, deliver, null);
    }

    /// Borrows one path for both directions and records hops into {@code trace} when non-null.
    <E> boolean traverse(RoutedEventContext<E> cx, BiConsumer<Widget, RoutedEventContext<E>> deliver,
                         @Nullable EventTraceRecorder trace) {
        int count = 0;
        boolean anyObservers = false;
        try {
            for (@Nullable Widget widget = cx.target(); widget != null; widget = widget.parent()) {
                if (count == path.length) path = Arrays.copyOf(path, count * 2);
                path[count++] = widget;
                if (widget.hasObservedListeners()) anyObservers = true;
            }
            if (trace == null) {
                for (int i = count - 1; i > 0; i--) {
                    var widget = Objects.requireNonNull(path[i]);
                    cx.visit(widget, EventPhase.CAPTURING);
                    deliver.accept(widget, cx);
                    if (cx.isPropagationStopped()) return anyObservers;
                }
                cx.visit(cx.target(), EventPhase.AT_TARGET);
                deliver.accept(cx.target(), cx);
                for (int i = 1; i < count && !cx.isPropagationStopped(); i++) {
                    var widget = Objects.requireNonNull(path[i]);
                    cx.visit(widget, EventPhase.BUBBLING);
                    deliver.accept(widget, cx);
                }
                return anyObservers;
            }
            for (int i = count - 1; i > 0; i--) {
                var widget = Objects.requireNonNull(path[i]);
                cx.visit(widget, EventPhase.CAPTURING);
                deliverTraced(widget, EventPhase.CAPTURING, cx, deliver, trace, false);
                if (cx.isPropagationStopped()) return anyObservers;
            }
            cx.visit(cx.target(), EventPhase.AT_TARGET);
            deliverTraced(cx.target(), EventPhase.AT_TARGET, cx, deliver, trace, false);
            for (int i = 1; i < count && !cx.isPropagationStopped(); i++) {
                var widget = Objects.requireNonNull(path[i]);
                cx.visit(widget, EventPhase.BUBBLING);
                deliverTraced(widget, EventPhase.BUBBLING, cx, deliver, trace, false);
            }
            return anyObservers;
        } finally {
            Arrays.fill(path, 0, count, null);
        }
    }

    /// Invokes one routed handler while recording whether it executed and flipped stop/prevent flags.
    private static <E> void deliverTraced(Widget widget, EventPhase phase, RoutedEventContext<E> cx,
                                          BiConsumer<Widget, RoutedEventContext<E>> deliver,
                                          EventTraceRecorder trace, boolean observing) {
        boolean hasListener = org.glavo.oruto.core.internal.CoreInternalAccess.hasEventListener(
                widget, trace.kind(), phase, observing);
        boolean wasStopped = cx.isPropagationStopped();
        boolean wasPrevented = cx.isDefaultPrevented();
        deliver.accept(widget, cx);
        trace.recordHop(widget, phase, hasListener,
                !wasStopped && cx.isPropagationStopped(),
                !wasPrevented && cx.isDefaultPrevented(),
                observing);
    }

    /// Walks target to root in read-only observation mode without allocating.
    <E> void observe(RoutedEventContext<E> cx, BiConsumer<Widget, RoutedEventContext<E>> deliver) {
        observe(cx, deliver, null);
    }

    /// Walks target to root in read-only observation mode and records hops into {@code trace} when non-null.
    <E> void observe(RoutedEventContext<E> cx, BiConsumer<Widget, RoutedEventContext<E>> deliver,
                     @Nullable EventTraceRecorder trace) {
        cx.beginObserve();
        try {
            @Nullable Widget widget = cx.target();
            boolean first = true;
            while (widget != null) {
                @Nullable Widget next = widget.parent();
                if (widget.hasObservedListeners()) {
                    var phase = first ? EventPhase.AT_TARGET : EventPhase.BUBBLING;
                    cx.visit(widget, phase);
                    if (trace == null) {
                        deliver.accept(widget, cx);
                    } else {
                        deliverTraced(widget, phase, cx, deliver, trace, true);
                    }
                }
                first = false;
                widget = next;
            }
        } finally {
            cx.endObserve();
        }
    }
}
