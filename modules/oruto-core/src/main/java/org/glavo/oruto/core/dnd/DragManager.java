package org.glavo.oruto.core.dnd;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DeadlineScheduler;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.GestureArenaEntry;
import org.glavo.oruto.core.input.GestureArenaState;
import org.glavo.oruto.core.input.GestureDisposition;
import org.glavo.oruto.core.input.GestureRecognizer;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.tree.SceneNode;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer coordinator for typed in-app drag and drop, preview painting, and edge auto-scrolling.
@NotNullByDefault
public final class DragManager {
    /// Default drag activation distance for mouse and pen pointers.
    public static final float DEFAULT_MOUSE_THRESHOLD_DP = 5f;
    /// Default drag activation distance for direct touch pointers.
    public static final float DEFAULT_TOUCH_THRESHOLD_DP = 8f;

    /// Candidate belonging to exactly one arena entry.
    @NotNullByDefault
    private static final class Armed {
        /// Contact identity and original source mount.
        final GestureArenaEntry entry;
        /// Initial press supplied to the handler.
        final PointerEvent start;
        /// Motion threshold or hold tolerance.
        final float threshold;
        /// Activation policy frozen at press time.
        final DragActivation activation;
        /// Latest position for a stationary activation.
        PointerEvent last;
        /// Pending hold alarm.
        @Nullable DeadlineHandle timer;
        /// Handler that provided the request, even if the registration later changes.
        @Nullable DragSourceHandler handler;
        /// Payload and preview awaiting the arena decision.
        @Nullable DragStartRequest request;

        /// Captures the source configuration and press sample.
        Armed(GestureArenaEntry entry, PointerEvent down) {
            this.entry = entry;
            start = last = down.snapshot();
            activation = entry.owner().dragActivation();
            float custom = entry.owner().dragThresholdDp();
            if (custom >= 0f) {
                threshold = custom;
            } else {
                var hints = entry.owner().environment().get(Environment.INTERACTION_HINTS);
                threshold = down.kind() == PointerKind.TOUCH
                        ? hints.touchDragDistanceDp() : hints.mouseDragDistanceDp();
            }
        }
    }

    /// Live state for an active drag operation.
    @NotNullByDefault
    private static final class Active {
        /// Winning entry, independent of subsequent reuse of the device id.
        final GestureArenaEntry entry;
        /// Pointer stream driving this drag.
        final int pointerId;
        /// Mounted drag source widget.
        final Widget source;
        /// Source lifecycle callbacks.
        final DragSourceHandler sourceHandler;
        /// Payload, allowed effects, and preview descriptor.
        final DragStartRequest request;
        /// Last device kind.
        PointerKind pointerKind;
        /// Latest logical window X coordinate.
        float x;
        /// Latest logical window Y coordinate.
        float y;
        /// Latest keyboard modifier mask.
        int modifiers;
        /// Currently hovered accepting drop target, if any.
        @Nullable Widget target;
        /// Mount identity of {@link #target}.
        @Nullable MountId targetMount;
        /// Drop handler of {@link #target}.
        @Nullable WidgetDropHandler targetHandler;
        /// Effect returned by the latest enter/over call on {@link #target}.
        DragEffect effect = DragEffect.NONE;
        /// Frozen snapshot preview captured once at drag start.
        DragPreviewOverlay.Snapshot previewSnapshot = DragPreviewOverlay.Snapshot.EMPTY;

        /// Initializes an active drag session.
        Active(GestureArenaEntry entry, DragSourceHandler handler, DragStartRequest request, PointerEvent trigger) {
            this.entry = entry;
            pointerId = entry.pointerId();
            source = entry.owner();
            sourceHandler = handler;
            this.request = request;
            pointerKind = trigger.kind();
            x = trigger.x();
            y = trigger.y();
            modifiers = trigger.modifiersMask();
        }
    }

    /// Owning single-writer UI runtime.
    private final UIRuntime runtime;
    /// Reactive dragging state flag.
    private final BooleanSignal dragging = Signal.ofBoolean(false);
    /// Reactive currently dragged source widget.
    private final Signal<@Nullable Widget> activeSourceSignal = Signal.of(null);
    /// Reactive currently hovered accepting drop target.
    private final Signal<@Nullable Widget> activeTargetSignal = Signal.of(null);
    /// Reactive negotiated transfer effect.
    private final Signal<DragEffect> activeEffectSignal = Signal.of(DragEffect.NONE);
    /// Candidates on simultaneous pointers and translucent branches.
    private final ArrayList<Armed> armed = new ArrayList<>();
    /// Shared participant in this runtime's pointer arenas.
    private final GestureRecognizer recognizer = new DragRecognizer();
    /// Active drag operation, or {@code null} when idle.
    private @Nullable Active active;
    /// Edge hot-zone auto-scroller helper.
    private final DragAutoScroller autoScroller;
    /// Floating preview and badge overlay helper.
    private final DragPreviewOverlay previewOverlay;
    /// Reusable overlay painter avoiding per-frame lambda allocations when dragging.
    private final Consumer<Canvas> overlayPainter = this::paintOverlay;

    /// Creates a drag manager bound to the given UI runtime.
    public DragManager(UIRuntime runtime) {
        this.runtime = Objects.requireNonNull(runtime, "runtime");
        this.autoScroller = new DragAutoScroller(runtime, this);
        this.previewOverlay = new DragPreviewOverlay(runtime);
    }

    /// Package-private active-drag probe for {@link DragAutoScroller}.
    boolean hasActiveDrag() {
        return active != null;
    }

    /// Package-private active session token for {@link DragAutoScroller}.
    Object activeToken() {
        return Objects.requireNonNull(active);
    }

    /// Package-private identity check for {@link DragAutoScroller}.
    boolean isSameSession(Object token) {
        return active == token;
    }

    /// Refreshes hovered drop target and auto-scroll state after an auto-scroll frame commit.
    void refreshAfterAutoScroll(Object token) {
        @Nullable Active current = active;
        @Nullable HitTestSnapshot frame = runtime.lastHitTestSnapshot();
        if (current == token && frame != null) {
            updateHoverTarget(frame, current.x, current.y, current.pointerKind, current.modifiers);
            autoScroller.update(frame, current.x, current.y, current.pointerKind);
        }
    }

    /// Whether an in-app drag operation is currently active.
    public ReadableBooleanSignal isDragging() {
        return dragging;
    }

    /// Reactive reference to the active drag source widget, or {@code null} when idle.
    public ReadableSignal<@Nullable Widget> activeSourceSignal() {
        return activeSourceSignal;
    }

    /// Reactive reference to the currently hovered drop target, or {@code null} when none accepts.
    public ReadableSignal<@Nullable Widget> activeTargetSignal() {
        return activeTargetSignal;
    }

    /// Reactive reference to the current negotiated transfer effect.
    public ReadableSignal<DragEffect> activeEffectSignal() {
        return activeEffectSignal;
    }

    /// Returns the active payload, or {@code null} when no drag is active.
    public @Nullable DragPayload activePayload() {
        runtime.checkThread();
        return active == null ? null : active.request.payload();
    }

    /// Returns the active drag source widget, or {@code null} when no drag is active.
    public @Nullable Widget activeSource() {
        runtime.checkThread();
        return active == null ? null : active.source;
    }

    /// Returns the currently hovered accepting drop target, or {@code null} if none.
    public @Nullable Widget activeTarget() {
        runtime.checkThread();
        return active == null ? null : active.target;
    }

    /// Returns the current negotiated transfer effect, or {@link DragEffect#NONE} when idle.
    public DragEffect activeEffect() {
        runtime.checkThread();
        return active == null ? DragEffect.NONE : active.effect;
    }

    /// Participant enrolled after the nearest source's explicit gestures.
    public GestureRecognizer arenaRecognizer() { return recognizer; }

    /// Whether a live candidate is waiting for this pointer to activate.
    public boolean isArmed(int pointerId) {
        for (int i = 0; i < armed.size(); i++) {
            var entry = armed.get(i).entry;
            if (entry.pointerId() == pointerId && entry.isActive() && entry.state() != GestureArenaState.ACTIVE) {
                return true;
            }
        }
        return false;
    }

    /// Withdraws uncommitted candidates without disturbing competing gestures.
    public void disarmPointer(int pointerId) {
        runtime.checkThread();
        for (int i = armed.size() - 1; i >= 0; i--) {
            if (i >= armed.size()) continue;
            var entry = armed.get(i).entry;
            if (entry.pointerId() == pointerId && entry.state() != GestureArenaState.ACTIVE) {
                entry.resolve(GestureDisposition.REJECTED);
            }
        }
    }

    /// Returns whether the given pointer stream owns the active drag session.
    public boolean isDraggingPointer(int pointerId) {
        return active != null && active.pointerId == pointerId;
    }

    /// Returns the non-hit-testable top overlay painter while a drag is active, or {@code null} when idle.
    public @Nullable Consumer<Canvas> overlayPainter() {
        return active != null && active.request.preview() != null ? overlayPainter : null;
    }

    /// Returns the frozen vector subtree overlay node while dragging a snapshot preview, or `null`.
    public @Nullable SceneNode overlayNode() {
        @Nullable Active session = active;
        return session == null ? null : session.previewSnapshot.node();
    }

    /// Returns the logical translation applied to {@link #overlayNode()}, or `null` when absent.
    public @Nullable Point overlayOffset() {
        @Nullable Active session = active;
        if (session == null || session.previewSnapshot.node() == null || session.previewSnapshot.offset() == null) {
            return null;
        }
        return new Point(session.x - session.previewSnapshot.offset().x(),
                session.y - session.previewSnapshot.offset().y());
    }

    /// Cancels any active drag operation and notifies both target and source handlers cleanly.
    public void cancel() {
        runtime.checkThread();
        for (int i = armed.size() - 1; i >= 0; i--) {
            if (i < armed.size()) armed.get(i).entry.resolve(GestureDisposition.REJECTED);
        }
        if (active != null) runtime.inputDispatcher().gestureArena().cancelPointer(active.pointerId);
    }

    /// Owns activation, sample forwarding and retirement of all drag entries.
    @NotNullByDefault
    private final class DragRecognizer implements GestureRecognizer {
        /// Only primary contacts on available sources can arm a drag.
        @Override public boolean acceptsPointerDown(PointerEvent down, Widget owner, @Nullable PartId partId) {
            @Nullable var frame = runtime.lastHitTestSnapshot();
            return active == null && down.button() <= 1 && owner.dragSource() != null
                    && frame != null && !frame.isBlocked(owner, null, runtime.visualPose());
        }

        /// Waits for motion or a single mount-scoped deadline.
        @Override public void onArenaEnter(GestureArenaEntry entry, PointerEvent down) {
            var candidate = new Armed(entry, down);
            armed.add(candidate);
            if (candidate.activation == DragActivation.LONG_PRESS) {
                Duration hold = entry.owner().environment().get(Environment.INTERACTION_HINTS).dragHoldDuration();
                long due = DeadlineScheduler.deadlineAfter(down.timestampNanos(), hold);
                candidate.timer = runtime.deadlines().scheduleAt(entry.owner().mountScope(), due,
                        () -> promote(candidate));
            }
        }

        /// Looks up the exact registration, including when a sibling shares this pointer.
        private @Nullable Armed candidate(GestureArenaEntry entry) {
            for (int i = 0; i < armed.size(); i++) {
                var candidate = armed.get(i);
                if (candidate.entry == entry) return candidate;
            }
            return null;
        }

        /// A quick swipe withdraws a stationary candidate on the same sample.
        @Override public void onPointerEvent(GestureArenaEntry entry, PointerEvent event) {
            if (active != null && active.entry == entry) {
                handleActivePointer(Objects.requireNonNull(runtime.lastHitTestSnapshot()), event);
                return;
            }
            @Nullable var pending = candidate(entry);
            if (pending == null || event.action() != PointerAction.MOVE) {
                entry.resolve(GestureDisposition.REJECTED);
                return;
            }
            pending.last = event;
            double distance = Math.hypot(event.x() - pending.start.x(), event.y() - pending.start.y());
            if (pending.activation == DragActivation.LONG_PRESS) {
                if (distance > pending.threshold) entry.resolve(GestureDisposition.REJECTED);
            } else if (distance >= pending.threshold) {
                promote(pending);
            }
        }

        /// Requests a payload before claiming ownership so a declined drag can yield.
        private void promote(Armed pending) {
            var entry = pending.entry;
            if (entry.state() != GestureArenaState.PENDING) return;
            var source = entry.owner();
            @Nullable var frame = runtime.lastHitTestSnapshot();
            @Nullable var handler = source.dragSource();
            if (active != null || handler == null || frame == null || !source.isMounted()
                    || !entry.mountId().equals(source.mountId()) || entry.surfaceGeneration() != runtime.surfaceGeneration()
                    || frame.isBlocked(source, null, runtime.visualPose())) {
                entry.resolve(GestureDisposition.REJECTED);
                return;
            }
            @Nullable DragStartRequest request;
            try {
                request = handler.onDragStart(source, pending.start);
            } catch (RuntimeException | Error failure) {
                entry.resolve(GestureDisposition.REJECTED);
                throw failure;
            }
            if (request == null || active != null) {
                entry.resolve(GestureDisposition.REJECTED);
                return;
            }
            pending.handler = handler;
            pending.request = request;
            entry.resolve(GestureDisposition.ACCEPTED);
        }

        /// Detaches an alarm before publishing a session or notifying other handlers.
        private void remove(Armed pending) {
            armed.remove(pending);
            if (pending.timer != null) pending.timer.cancel();
        }

        /// Publishes drag state only after the arena has cancelled competing presses.
        @Override public void onAccepted(GestureArenaEntry entry) {
            var pending = Objects.requireNonNull(candidate(entry));
            remove(pending);
            var session = new Active(entry, Objects.requireNonNull(pending.handler),
                    Objects.requireNonNull(pending.request), pending.last);
            session.previewSnapshot = previewOverlay.captureSnapshot(session.request.preview());
            var frame = Objects.requireNonNull(runtime.lastHitTestSnapshot());
            active = session;
            previewOverlay.clearLabel();
            publishSignals(true, session.source, null, DragEffect.NONE);
            updateHoverTarget(frame, session.x, session.y, session.pointerKind, session.modifiers);
            autoScroller.update(frame, session.x, session.y, session.pointerKind);
            runtime.requestCommit(DirtyDomain.PAINT);
        }

        /// Cancels the losing registration's timer and proposal.
        @Override public void onRejected(GestureArenaEntry entry) {
            @Nullable var pending = candidate(entry);
            if (pending != null) remove(pending);
        }

        /// Normal release already completed the drop. Other terminations abort it.
        @Override public void onEnded(GestureArenaEntry entry) {
            @Nullable var pending = candidate(entry);
            if (pending != null) remove(pending);
            if (active != null && active.entry == entry) finishCancelled(active);
        }
    }

    /// Routes {@link PointerAction#MOVE}, {@link PointerAction#UP}, and {@link PointerAction#CANCEL}
    /// for the active drag pointer stream.
    public boolean handleActivePointer(HitTestSnapshot frame, PointerEvent event) {
        @Nullable Active session = active;
        if (session == null || session.pointerId != event.pointerId()) return false;
        return switch (event.action()) {
            case MOVE -> {
                session.pointerKind = event.kind();
                session.x = event.x();
                session.y = event.y();
                session.modifiers = event.modifiersMask();
                updateHoverTarget(frame, event.x(), event.y(), event.kind(), event.modifiersMask());
                autoScroller.update(frame, event.x(), event.y(), event.kind());
                runtime.requestCommit(DirtyDomain.PAINT);
                yield true;
            }
            case UP -> {
                session.pointerKind = event.kind();
                session.x = event.x();
                session.y = event.y();
                session.modifiers = event.modifiersMask();
                updateHoverTarget(frame, event.x(), event.y(), event.kind(), event.modifiersMask());
                if (active == session) completeDrop(frame, session);
                yield true;
            }
            case CANCEL -> {
                runtime.inputDispatcher().gestureArena().cancelPointer(session.pointerId);
                yield true;
            }
            default -> false;
        };
    }

    /// Handles Escape cancellation during an active drag. Returns {@code true} if an active drag was cancelled.
    public boolean cancelOnEscape() {
        if (active == null) return false;
        runtime.inputDispatcher().gestureArena().cancelPointer(active.pointerId);
        return true;
    }

    /// Cleans up drag state when a participating widget unmounts, preventing dangling references and callbacks.
    public void onUnmount(Widget widget) {
        runtime.checkThread();
        autoScroller.onUnmount(widget);
        @Nullable Active session = active;
        if (session == null) return;
        if (session.target == widget) {
            session.target = null;
            session.targetMount = null;
            session.targetHandler = null;
            session.effect = DragEffect.NONE;
            syncSignal(() -> {
                activeTargetSignal.set(null);
                activeEffectSignal.set(DragEffect.NONE);
            });
            if (interactivePhase()) {
                runtime.requestCommit(DirtyDomain.PAINT);
            }
        }
        if (session.source == widget) {
            runtime.inputDispatcher().gestureArena().cancelPointer(session.pointerId);
        }
    }

    /// Executes the final drop or rejection and notifies the source once state is cleared.
    private void completeDrop(HitTestSnapshot frame, Active session) {
        @Nullable Widget target = session.target;
        @Nullable WidgetDropHandler targetHandler = session.targetHandler;
        @Nullable MountId targetMount = session.targetMount;
        DragEffect negotiated = session.effect;
        DragResult result = DragResult.REJECTED;
        boolean canDrop = target != null && targetHandler != null && targetMount != null
                && negotiated != DragEffect.NONE && target.isMounted()
                && targetMount.equals(target.mountId())
                && !frame.isBlocked(target, null, runtime.visualPose());
        if (canDrop) {
            DragEvent dropEvent = createDragEvent(frame, session, target);
            DragEffect finalEffect = targetHandler.onDrop(dropEvent);
            result = finalEffect != DragEffect.NONE
                    ? new DragResult(true, finalEffect)
                    : DragResult.REJECTED;
        } else if (target != null && targetHandler != null && target.isMounted()
                && targetMount != null && targetMount.equals(target.mountId())) {
            targetHandler.onDragLeave(session.request.payload(), session.source);
        }
        if (active == session) clearSession(session, result);
    }

    /// Cancels an arena-owned drag even if a target's leave callback fails.
    private void finishCancelled(Active session) {
        try {
            if (session.target != null && session.targetHandler != null && session.targetMount != null
                    && session.target.isMounted() && session.targetMount.equals(session.target.mountId())) {
                session.targetHandler.onDragLeave(session.request.payload(), session.source);
            }
        } finally {
            clearSession(session, DragResult.CANCELLED);
        }
    }

    /// Clears all live state, detaches auto-scrolling, updates signals, and notifies the source handler.
    private void clearSession(Active session, DragResult result) {
        active = null;
        previewOverlay.clearLabel();
        autoScroller.stop();
        publishSignals(false, null, null, DragEffect.NONE);
        if (interactivePhase()) {
            runtime.requestCommit(DirtyDomain.PAINT);
        }
        session.sourceHandler.onDragEnd(session.source, result);
    }

    /// Whether direct signal and commit-request mutations are permitted in the current phase.
    private boolean interactivePhase() {
        var phase = runtime.currentPhase();
        return phase == CommitPhase.IDLE || phase == CommitPhase.EVENT_BATCH
                || phase == CommitPhase.POST_COMMIT_EFFECTS;
    }

    /// Updates reactive drag state safely across interactive and commit phases.
    private void publishSignals(boolean isDragging, @Nullable Widget source, @Nullable Widget target,
                                DragEffect effect) {
        syncSignal(() -> {
            dragging.set(isDragging);
            activeSourceSignal.set(source);
            activeTargetSignal.set(target);
            activeEffectSignal.set(effect);
        });
    }

    /// Runs a signal mutation immediately when permitted, or defers it after commit during guarded phases.
    private void syncSignal(Runnable mutation) {
        if (interactivePhase()) {
            Signal.batch(mutation);
        } else {
            runtime.scheduleAfterCommit(mutation);
        }
    }

    /// Re-evaluates the topmost accepting drop target under {@code (x, y)} and fires enter/leave/over events.
    private void updateHoverTarget(HitTestSnapshot frame, float x, float y, PointerKind kind, int modifiers) {
        @Nullable Active session = active;
        if (session == null) return;
        session.x = x;
        session.y = y;
        session.modifiers = modifiers;
        @Nullable Widget next = findDropTarget(frame, x, y, kind, session.request.payload());
        if (active != session) return;
        @Nullable WidgetDropHandler nextHandler = next == null ? null : next.dropTarget();
        @Nullable Widget previous = session.target;
        @Nullable WidgetDropHandler previousHandler = session.targetHandler;
        @Nullable MountId previousMount = session.targetMount;
        if (next != previous) {
            if (previous != null && previousHandler != null && previousMount != null
                    && previous.isMounted() && previousMount.equals(previous.mountId())) {
                session.target = null;
                previousHandler.onDragLeave(session.request.payload(), session.source);
                if (active != session) return;
            }
            session.target = next;
            session.targetMount = next == null ? null : next.mountId();
            session.targetHandler = nextHandler;
            DragEffect effect = DragEffect.NONE;
            if (next != null && nextHandler != null) {
                effect = sanitizeEffect(session.request, nextHandler.onDragEnter(createDragEvent(frame, session, next)));
            }
            if (active != session) return;
            session.effect = effect;
            publishSignals(true, session.source, next, effect);
            return;
        }
        DragEffect nextEffect = DragEffect.NONE;
        if (next != null && nextHandler != null) {
            nextEffect = sanitizeEffect(session.request, nextHandler.onDragOver(createDragEvent(frame, session, next)));
        }
        if (active == session && nextEffect != session.effect) {
            session.effect = nextEffect;
            DragEffect updated = nextEffect;
            syncSignal(() -> activeEffectSignal.set(updated));
        }
    }

    /// Ensures a target cannot report an effect disallowed by the source request.
    private static DragEffect sanitizeEffect(DragStartRequest request, DragEffect effect) {
        return effect == DragEffect.NONE || request.allowedEffects().contains(effect) ? effect : DragEffect.NONE;
    }

    /// Builds a target-local drag event snapshot from committed geometry.
    private DragEvent createDragEvent(HitTestSnapshot frame, Active session, Widget target) {
        var pose = runtime.visualPose();
        var bounds = Objects.requireNonNull(frame.visualBounds(target, null, pose));
        return new DragEvent(session.request.payload(), session.source, session.x, session.y,
                frame.visualLocalX(target, null, session.x, session.y, pose),
                frame.visualLocalY(target, null, session.x, session.y, pose),
                bounds, session.request.allowedEffects(), session.modifiers);
    }

    /// Searches through translucent hit layers to find the nearest accepting drop target.
    private @Nullable Widget findDropTarget(HitTestSnapshot frame, float x, float y,
                                            PointerKind kind, DragPayload payload) {
        int index = frame.entries().size();
        var pose = runtime.visualPose();
        while ((index = frame.hitIndex(x, y, kind, index, pose)) >= 0) {
            var entry = frame.entries().get(index);
            for (@Nullable Widget w = entry.widget(); w != null; w = w.parent()) {
                if (w.isMounted() && !isAncestorDisabled(w) && !frame.isBlocked(w, null, pose)) {
                    @Nullable WidgetDropHandler handler = w.dropTarget();
                    if (handler != null && handler.canAccept(payload)) {
                        return w;
                    }
                }
                if (w.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER) return null;
            }
            if (entry.policy() != HitTestPolicy.TRANSLUCENT) break;
        }
        return null;
    }

    /// Returns whether the widget or any ancestor is currently disabled.
    private static boolean isAncestorDisabled(Widget widget) {
        for (@Nullable Widget w = widget; w != null; w = w.parent()) {
            if (w.isDisabled()) return true;
        }
        return false;
    }

    /// Renders the floating preview and effect badge above every widget, overlay, and modal barrier.
    private void paintOverlay(Canvas canvas) {
        @Nullable Active session = active;
        if (session == null) return;
        previewOverlay.paint(canvas, session.request.preview(), session.previewSnapshot,
                session.x, session.y, session.effect);
    }
}
