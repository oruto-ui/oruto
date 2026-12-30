package org.glavo.oruto.core;

import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.base.geometry.Affine;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.core.internal.GhostSnapshot;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.GroupNode;
import org.glavo.oruto.scene.tree.SceneNode;
import org.glavo.oruto.scene.tree.TransformNode;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.internal.TransitionCoordinator;
import org.glavo.oruto.core.component.WidgetHost;
import org.glavo.oruto.core.dnd.DragManager;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.input.AccessKeyManager;
import org.glavo.oruto.core.input.AcceleratorConflictPolicy;
import org.glavo.oruto.core.input.AcceleratorScope;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.InputDispatcher;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyTipEntry;
import org.glavo.oruto.core.input.ShortcutOverrideEvent;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.semantics.SemanticsBus;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.EffectiveViewport;
import org.glavo.oruto.core.scene.SceneProjector;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.text.TextLayoutEngine;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.LongUnaryOperator;
import java.util.function.ObjLongConsumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.core.CommitPhase.*;

/// Single-writer logical commit loop. No clock, thread or presentation wait is created here.
@NotNullByDefault
public final class UIRuntime extends WidgetHost implements AutoCloseable {
    /// Bounds callbacks that schedule more work for the current instant.
    private static final int MAX_DEADLINE_DISPATCH = 256;
    /// Independent of frame scaling and animation preferences.
    private LongSupplier monotonicClock = System::nanoTime;
    /// Optional presentation source. Reading it never schedules a UI commit.
    private @Nullable Supplier<EvaluatedPose> visualPoseSupplier;
    /// One-shot writer callbacks drained at the start of the next commit while still {@code IDLE}.
    private final ArrayList<Runnable> beforeCommit = new ArrayList<>();
    /// Writer-owned alarms are independent of pending frame work.
    private final DeadlineQueue deadlineQueue = new DeadlineQueue();
    /// Host alarm updater.
    private @Nullable LongConsumer deadlineWakeupListener;
    /// Last deadline delivered to the current host.
    private long lastNotifiedDeadline = Long.MAX_VALUE;

    /// Selects the time base for future relative deadlines without rebasing existing timestamps.
    public void setMonotonicClock(LongSupplier clock) {
        checkExternalMutation();
        monotonicClock = Objects.requireNonNull(clock);
    }

    /// Current unscaled clock, for temporary drivers that restore the previous time source.
    public LongSupplier monotonicClock() {
        checkThread();
        return monotonicClock;
    }

    /// Installs the host's latest successful composition sample.
    public void setVisualPoseSupplier(@Nullable Supplier<EvaluatedPose> supplier) {
        checkExternalMutation();
        visualPoseSupplier = supplier;
    }

    /// Uses the input batch's captured pose, or the last displayed frame outside dispatch.
    public EvaluatedPose visualPose() {
        checkThread();
        @Nullable var pose = input.activePose();
        if (pose != null) return pose;
        return visualPoseSupplier == null ? EvaluatedPose.EMPTY : visualPoseSupplier.get();
    }

    /// Returns the writer's unscaled one-shot scheduler.
    public DeadlineScheduler deadlines() {
        checkThread();
        return deadlineQueue;
    }

    /// Earliest live timestamp, or [Long#MAX_VALUE] when no alarm is needed.
    public long nextDeadlineNanos() {
        if (closed) return Long.MAX_VALUE;
        checkThread();
        return deadlineQueue.first();
    }

    /// Runs up to 256 due callbacks in one event batch. Returns whether any fired.
    public boolean dispatchDueDeadlines(long nowNanos) {
        if (closed) return false;
        checkThread();
        return deadlineQueue.dispatch(nowNanos);
    }

    /// Reports changes to the earliest deadline, using [Long#MAX_VALUE] to disarm.
    public void setDeadlineWakeupListener(@Nullable LongConsumer listener) {
        checkExternalMutation();
        deadlineWakeupListener = listener;
        lastNotifiedDeadline = Long.MAX_VALUE;
        if (listener != null) deadlineQueue.changed();
    }

    /// Stable priority queue with lazy cancellation and bounded tombstone retention.
    @NotNullByDefault
    private final class DeadlineQueue implements DeadlineScheduler {
        /// Pending callbacks ordered by time and registration.
        private final PriorityQueue<Entry> heap = new PriorityQueue<>();
        /// FIFO tie breaker.
        private long sequence;
        /// Cancelled entries still in the heap.
        private int dead;
        /// Prevents nested drains from bypassing the per-turn budget.
        private boolean dispatching;
        /// Number fired in this batch.
        private int fired;

        /// A cancellable action and its optional scope cleanup.
        @NotNullByDefault
        private final class Entry implements DeadlineHandle, Comparable<Entry> {
            /// Absolute timestamp.
            private final long due;
            /// Registration order.
            private final long order = sequence++;
            /// Error boundary owner.
            private final @Nullable EffectScope scope;
            /// Detachable disposal registration.
            private final @Nullable EffectScope registration;
            /// Cleared as soon as the handle becomes terminal.
            private @Nullable Runnable action;
            /// Distinguishes cancellation from normal delivery.
            private boolean cancelled;

            /// Reserves the largest timestamp for an empty queue.
            Entry(long due, Runnable action, @Nullable EffectScope scope) {
                this.due = Math.min(due, Long.MAX_VALUE - 1);
                this.action = Objects.requireNonNull(action);
                this.scope = scope;
                registration = scope == null || closed || scope.isDisposed() ? null : scope.childScope();
                if (registration != null) registration.onDispose(this::cancel);
            }

            /// Breaks equal-time ties in FIFO order.
            @Override public int compareTo(Entry other) {
                int time = Long.compare(due, other.due);
                return time == 0 ? Long.compare(order, other.order) : time;
            }

            /// Releases the cleanup and callback before any user code runs.
            private void finish(boolean cancel) {
                cancelled = cancel;
                action = null;
                if (registration != null) registration.close();
            }

            /// Removes this action from consideration immediately.
            @Override public void cancel() {
                if (isDone()) return;
                checkThread();
                finish(true);
                dead++;
                changed();
            }

            /// Whether delivery was suppressed.
            @Override public boolean isCancelled() { return cancelled; }

            /// Whether the callback is no longer pending.
            @Override public boolean isDone() { return action == null; }
        }

        /// Reads the host clock directly.
        @Override public long nowNanos() {
            if (!closed) checkThread();
            return monotonicClock.getAsLong();
        }

        /// Registers an unscoped action.
        @Override public DeadlineHandle scheduleAt(long due, Runnable action) {
            return add(null, due, action);
        }

        /// Registers an action owned by a live scope.
        @Override public DeadlineHandle scheduleAt(EffectScope scope, long due, Runnable action) {
            return add(Objects.requireNonNull(scope), due, action);
        }

        /// Rejects expired lifetimes without arming the host.
        private DeadlineHandle add(@Nullable EffectScope scope, long due, Runnable action) {
            if (!closed) checkThread();
            var entry = new Entry(due, action, scope);
            if (closed || scope != null && scope.isDisposed()) {
                entry.finish(true);
            } else {
                heap.add(entry);
                changed();
            }
            return entry;
        }

        /// Discards cancelled heads and periodically compacts buried cancellations.
        private long first() {
            while (!heap.isEmpty()) {
                var entry = heap.element();
                if (!entry.isDone() && (entry.scope == null || !entry.scope.isDisposed())) break;
                heap.remove();
                if (entry.isDone()) dead--;
                else entry.finish(true);
            }
            if (dead > 16 && dead >= heap.size() - dead) {
                heap.removeIf(Entry::isDone);
                dead = 0;
            }
            return heap.isEmpty() ? Long.MAX_VALUE : heap.element().due;
        }

        /// Coalesces changes made by callbacks in the same drain.
        private void changed() {
            if (dispatching) return;
            long due = first();
            if (lastNotifiedDeadline == due) return;
            lastNotifiedDeadline = due;
            if (deadlineWakeupListener != null) deadlineWakeupListener.accept(due);
        }

        /// Avoids starting an event batch for a future deadline.
        private boolean dispatch(long now) {
            if (dispatching || first() > now || heap.isEmpty()) return false;
            dispatching = true;
            fired = 0;
            try {
                if (phase == EVENT_BATCH) drain(now);
                else runEventBatch(() -> drain(now));
                return fired != 0;
            } finally {
                dispatching = false;
                changed();
            }
        }

        /// Runs due entries including callbacks scheduled by earlier entries.
        private void drain(long now) {
            while (fired < MAX_DEADLINE_DISPATCH && first() <= now && !heap.isEmpty()) {
                var entry = heap.remove();
                var action = Objects.requireNonNull(entry.action);
                entry.finish(false);
                fired++;
                if (entry.scope == null) action.run();
                else tick(entry.scope, action);
            }
        }

        /// Cancels all outstanding handles and disarms the host.
        private void clear() {
            while (!heap.isEmpty()) {
                var entry = heap.remove();
                if (!entry.isDone()) entry.finish(true);
            }
            dead = 0;
            changed();
        }
    }

    /// Receives successful publications and their execution time in nanoseconds.
    private @Nullable ObjLongConsumer<CommitSnapshot> commitListener;
    /// Optional coalesced callback fired once per idle-to-pending transition.
    private @Nullable Runnable workPendingListener;
    /// Whether the work-pending listener has already been notified for the current idle interval.
    private boolean workNotified;
    /// Optional timestamp mapping applied once per logical frame.
    private @Nullable LongUnaryOperator frameClock;

    /// Observes each publication after its post-commit effects, including cascaded commits.
    public void setCommitListener(@Nullable ObjLongConsumer<CommitSnapshot> listener) {
        checkExternalMutation();
        commitListener = listener;
    }

    /// Installs a coalesced callback invoked once when work transitions to pending while idle.
    public void setWorkPendingListener(@Nullable Runnable listener) {
        checkExternalMutation();
        workPendingListener = listener;
        workNotified = false;
    }

    /// Notifies the installed listener at most once until the next commit clears the latch.
    @Override
    protected void onWorkPending() {
        if (closed || workNotified || phase != IDLE) return;
        @Nullable Runnable listener = workPendingListener;
        if (listener == null || awaitingReplacement()) return;
        workNotified = true;
        listener.run();
    }

    /// Maps host timestamps to animation time. The mapping must preserve monotonicity.
    public void setFrameClock(@Nullable LongUnaryOperator clock) {
        checkExternalMutation();
        frameClock = clock;
    }

    /// Bounds post-commit feedback without limiting independent events.
    private static final int MAX_CASCADE = 32;
    /// A registration is removed when its scope closes.
    @NotNullByDefault
    private record Registration(EffectScope scope, FrameTicker ticker) {}

    /// Host diagnostics and optional integration points, called inside their phase barriers.
    private final Map<CommitPhase, Runnable> hooks = new EnumMap<>(CommitPhase.class);
    /// Live animation registrations, including paused ones.
    private final List<Registration> tickers = new ArrayList<>();
    /// Reused iteration snapshot so steady-state ticks allocate nothing.
    private @Nullable Registration @Nullable [] tickerBuffer;
    /// Reusable paragraph layout engine shared across widgets on this writer thread.
    private @Nullable TextLayoutEngine textLayoutEngine;
    /// FIFO after successful publication.
    private final ArrayDeque<Runnable> after = new ArrayDeque<>();
    /// Last completed logical publication.
    private @Nullable CommitSnapshot snapshot;
    /// Most recent failed recovery, cleared on a later successful publish.
    private @Nullable Throwable failure;
    /// Surface replacement does not invalidate persistent component identity.
    private long surfaceGeneration = 1;
    /// Null keeps the original host-driven layout and projection hooks.
    private @Nullable Size viewport;
    /// Physical pixels per logical unit.
    private float scale = 1;
    /// Clear color of the configured viewport.
    private Color background = Color.TRANSPARENT;
    /// Stages transfers and exit snapshots alongside the scene.
    private final TransitionCoordinator transitions = new TransitionCoordinator(this);
    static {
        // Ensure HitTestSnapshot registers its internal factory before first commit.
        new HitTestSnapshot(0, 0, new Size(0, 0), 1, null);
    }

    /// Retained fragments and their transactional projection cache.
    private final SceneProjector projector = CoreInternalAccess.bindTransitions(new SceneProjector(), transitions);

    /// Snapshots only live content from the previously accepted scene.
    @Override protected void onBeforeUnmount(Widget node, @Nullable AnimationTransaction transaction) {
        if (!closed && hits != null && scene != null) {
            transitions.capture(node, transaction, hits, scene, projector, compositionTimeNanos, false);
        }
    }

    /// Records the original viewport position before tree links change.
    @Override protected void onBeforeMove(MovableContent node, @Nullable AnimationTransaction transaction) {
        if (hits != null && scene != null) {
            transitions.capture(node, transaction, hits, scene, projector, compositionTimeNanos, true);
        }
    }

    /// Most recent published scene.
    private @Nullable Scene scene;
    /// Geometry accepted atomically with the latest scene.
    private @Nullable HitTestSnapshot hits;
    /// Small ring of recent publications accommodates delayed asynchronous presentation.
    private final ArrayDeque<HitTestSnapshot> hitHistory = new ArrayDeque<>(4);
    /// Input path and capture storage, reused across commits.
    private final InputDispatcher input = new InputDispatcher(this);
    /// In-app typed drag and drop coordinator.
    private final DragManager drag = new DragManager(this);
    /// Resolves focus using the currently presented tree.
    private final FocusManager focus = new FocusManager(this, this::restoreAncestorFocus);
    /// Dormant until a consumer subscribes.
    private final SemanticsBus semantics = new SemanticsBus(this);
    /// Registered mounted widgets owning keyboard accelerators.
    private final IdentityHashMap<Widget, Boolean> acceleratorOwners = new IdentityHashMap<>();
    /// Conflict resolution strategy when multiple widget accelerators match the same key event.
    private AcceleratorConflictPolicy acceleratorConflictPolicy = AcceleratorConflictPolicy.NEAREST_FOCUS;
    /// Optional diagnostic callback invoked when multiple active accelerators match the same key event.
    private @Nullable BiConsumer<KeyEvent, @Unmodifiable List<Widget>> ambiguousShortcutListener;
    /// Manages standalone-Alt KeyTip discovery mode and collision-avoided badge rects.
    private final AccessKeyManager accessKeys = new AccessKeyManager(this);

    /// Configures how ambiguous matching keyboard accelerators are resolved.
    public void setAcceleratorConflictPolicy(AcceleratorConflictPolicy policy) {
        checkThread();
        acceleratorConflictPolicy = Objects.requireNonNull(policy, "policy");
    }

    /// Returns the active accelerator conflict resolution policy.
    public AcceleratorConflictPolicy acceleratorConflictPolicy() {
        checkThread();
        return acceleratorConflictPolicy;
    }

    /// Registers a diagnostic listener notified whenever multiple active accelerators match the same key event.
    public void setAmbiguousShortcutListener(
            @Nullable BiConsumer<KeyEvent, @Unmodifiable List<Widget>> listener) {
        checkThread();
        ambiguousShortcutListener = listener;
    }

    /// Returns this runtime's access-key and KeyTip manager.
    public AccessKeyManager accessKeyManager() {
        checkThread();
        return accessKeys;
    }

    /// Synchronizes a widget's accelerator registration with this runtime.
    public void syncAcceleratorOwner(Widget widget) {
        checkThread();
        if (widget.isMounted() && widget.hasAccelerators()) {
            acceleratorOwners.put(widget, Boolean.TRUE);
        } else {
            acceleratorOwners.remove(widget);
        }
    }

    /// Attempts to dispatch an unhandled key-down event against registered widget accelerators.
    public boolean tryDispatchAccelerator(KeyEvent event, @Nullable FocusTarget focus, @Nullable HitTestSnapshot frame) {
        if (acceleratorOwners.isEmpty() || frame == null) return false;
        var pose = visualPose();
        boolean editingText = focus != null && focus.widget() instanceof TextInputClient client && client.acceptsEdits();
        var candidates = List.copyOf(acceleratorOwners.keySet());
        var matchingOwners = new ArrayList<Widget>(2);
        var matchingBindings = new ArrayList<Widget.AcceleratorBinding>(2);
        boolean anyWindowScoped = false;

        for (var owner : candidates) {
            if (!owner.isMounted() || owner.isDisabled()) continue;
            @Nullable var hit = frame.entry(owner, null);
            if (hit == null || frame.isBlocked(owner, null, pose)) continue;
            int primaryMask = owner.environment().get(Environment.PRIMARY_MODIFIER_MASK);
            for (var binding : owner.acceleratorBindings()) {
                var acc = binding.accelerator();
                if (!acc.matches(event, primaryMask)) continue;
                if (editingText && acc.isBarePrintable(primaryMask)) continue;
                if (acc.scope() == AcceleratorScope.FOCUS_SUBTREE) {
                    if (focus == null || !isDescendantOrSelf(focus.widget(), owner)) continue;
                }
                if (binding.enabled() != null && !binding.enabled().getAsBoolean()) continue;
                if (acc.scope() == AcceleratorScope.WINDOW) anyWindowScoped = true;
                matchingOwners.add(owner);
                matchingBindings.add(binding);
            }
        }
        if (matchingBindings.isEmpty()) return false;

        // Bubble ShortcutOverrideEvent before window-scoped accelerators trigger.
        if (anyWindowScoped && focus != null) {
            var overrideEvent = new ShortcutOverrideEvent(event, focus.widget());
            for (@Nullable Widget cur = focus.widget(); cur != null; cur = cur.parent()) {
                var handler = cur.shortcutOverrideHandler();
                if (handler != null) {
                    handler.accept(overrideEvent);
                    if (overrideEvent.isOverridden()) return false;
                }
                if (cur instanceof org.glavo.oruto.core.control.Control<?, ?> control
                        && control.claimsInputMapOverride(event)) {
                    return false;
                }
            }
        }

        if (matchingBindings.size() > 1) {
            if (ambiguousShortcutListener != null) {
                ambiguousShortcutListener.accept(event, List.copyOf(matchingOwners));
            }
            if (acceleratorConflictPolicy == AcceleratorConflictPolicy.DISALLOW_AMBIGUOUS) {
                return false;
            }
            if (acceleratorConflictPolicy == AcceleratorConflictPolicy.NEAREST_FOCUS && focus != null) {
                int bestIndex = 0;
                int bestDistance = focusDistance(focus.widget(), matchingOwners.getFirst());
                for (int i = 1; i < matchingOwners.size(); i++) {
                    int dist = focusDistance(focus.widget(), matchingOwners.get(i));
                    if (dist < bestDistance) {
                        bestDistance = dist;
                        bestIndex = i;
                    }
                }
                matchingBindings.get(bestIndex).action().run();
                return true;
            }
        }

        matchingBindings.getFirst().action().run();
        return true;
    }

    /// Computes ancestor distance from {@code focused} to {@code candidate}, or {@link Integer#MAX_VALUE} if unrelated.
    private static int focusDistance(Widget focused, Widget candidate) {
        int dist = 0;
        for (@Nullable Widget cur = focused; cur != null; cur = cur.parent(), dist++) {
            if (cur == candidate) return dist;
        }
        return Integer.MAX_VALUE;
    }

    /// Reports whether {@code widget} is {@code ancestor} or lies within its subtree.
    private static boolean isDescendantOrSelf(Widget widget, Widget ancestor) {
        for (@Nullable Widget cur = widget; cur != null; cur = cur.parent()) {
            if (cur == ancestor) return true;
        }
        return false;
    }
    /// Per-widget effective-viewport observer state; empty when no widget subscribes.
    private final IdentityHashMap<Widget, EffectiveViewportState> effectiveViewportObservers = new IdentityHashMap<>();

    /// Tracks the last delivered visibility snapshot for one subscribed widget.
    @NotNullByDefault
    private static final class EffectiveViewportState {
        /// Last snapshot delivered to this widget's observers.
        @Nullable EffectiveViewport last;
    }

    /// Registers or removes a widget from opt-in effective-viewport tracking.
    public void syncEffectiveViewportObserver(Widget widget) {
        checkThread();
        if (widget.isMounted() && widget.hasEffectiveViewportObserver()) {
            effectiveViewportObservers.computeIfAbsent(widget, ignored -> new EffectiveViewportState());
        } else {
            effectiveViewportObservers.remove(widget);
        }
    }

    /// Number of currently mounted widgets subscribed to effective-viewport notifications.
    public int effectiveViewportObserverCount() {
        checkThread();
        return effectiveViewportObservers.size();
    }

    /// Registers pre-mount effective-viewport subscriptions once a mount commits.
    @Override
    protected void onWidgetMounted(Widget node) {
        if (node.hasEffectiveViewportObserver()) {
            syncEffectiveViewportObserver(node);
        }
        if (node.hasAccelerators()) {
            acceleratorOwners.put(node, Boolean.TRUE);
        }
        if (node.accessKey() != null) {
            accessKeys.syncWidget(node);
        }
    }

    /// Computes and delivers visibility updates only for explicitly subscribed mounted widgets.
    private void notifyEffectiveViewports() {
        if (effectiveViewportObservers.isEmpty() || hits == null) return;
        var snapshot = hits;
        var pose = snapshot.hasVisualTransforms() ? visualPose() : null;
        var entries = List.copyOf(effectiveViewportObservers.entrySet());
        for (var mapEntry : entries) {
            Widget widget = mapEntry.getKey();
            EffectiveViewportState state = mapEntry.getValue();
            if (!widget.isMounted() || !widget.hasEffectiveViewportObserver()) {
                effectiveViewportObservers.remove(widget);
                continue;
            }
            @Nullable var hit = snapshot.entry(widget, null);
            EffectiveViewport next;
            if (hit == null) {
                next = EffectiveViewport.EMPTY;
            } else {
                Rect world = pose != null ? snapshot.visualBounds(widget, null, pose) : hit.worldBounds();
                if (world == null) world = hit.worldBounds();
                Rect localBounds = new Rect(0f, 0f, hit.worldBounds().width(), hit.worldBounds().height());
                next = EffectiveViewport.fromBounds(localBounds, world, hit.clipBounds());
            }
            if (state.last != null && state.last.approximatelyEquals(next)) continue;
            state.last = next;
            @Nullable Signal<EffectiveViewport> signal = widget.localEffectiveViewportSignal();
            if (signal != null) signal.set(next);
            @Nullable Consumer<EffectiveViewport> listener = widget.effectiveViewportListener();
            if (listener != null) listener.accept(next);
        }
    }
    /// Borrowed event batch. The writer cannot be reentered.
    private @Nullable Runnable event;
    /// Stable adapter avoids a fresh closure on every pointer sample.
    private final Runnable dispatch = () -> {
        enter(EVENT_BATCH);
        Objects.requireNonNull(event).run();
    };
    /// Shutdown is idempotent.
    private boolean closed;

    /// Binds this runtime to the calling thread.
    public UIRuntime() {}

    /// Adopts the platform's initial surface generation before the first logical commit.
    public void bindSurfaceGeneration(long generation) {
        checkExternalMutation();
        if (generation < 0) throw new IllegalArgumentException("Negative surface generation");
        if (snapshot != null && generation != surfaceGeneration) {
            throw new IllegalStateException("Cannot rebind a published surface");
        }
        surfaceGeneration = generation;
    }

    /// Synchronizes surface generation after a native resize or DPI transition without remounting.
    public void updateSurfaceGeneration(long generation) {
        checkExternalMutation();
        if (generation < 0) throw new IllegalArgumentException("Negative surface generation");
        if (surfaceGeneration != generation) {
            surfaceGeneration = generation;
            markPending(DirtyDomain.PAINT.mask());
            input.gestureArena().cancelAll();
        }
    }

    /// Last accepted geometric input snapshot.
    public @Nullable HitTestSnapshot lastHitTestSnapshot() {
        checkThread();
        return hits;
    }

    /// Advances once per committed scroll change, including absolute virtual list seeks.
    public long scrollEpoch() {
        checkThread();
        return hits == null ? 0 : hits.scrollEpoch();
    }

    /// Returns retained geometry for causal checks, or null for an expired publication.
    public @Nullable HitTestSnapshot hitTestSnapshot(long version) {
        checkThread();
        if (hits != null && hits.commitVersion() == version) return hits;
        for (var historical : hitHistory) {
            if (historical.commitVersion() == version) return historical;
        }
        return null;
    }

    /// Single-writer input router.
    public InputDispatcher inputDispatcher() {
        checkThread();
        return input;
    }

    /// In-app drag and drop coordinator.
    public DragManager dragManager() {
        checkThread();
        return drag;
    }

    /// Current window's logical focus.
    public FocusManager focusManager() {
        checkThread();
        return focus;
    }

    /// Optional semantic tree and action registry.
    public SemanticsBus semanticsBus() {
        checkThread();
        return semantics;
    }

    /// Outstanding domain bits for deterministic wait diagnostics.
    public int pendingDirtyMask() {
        checkThread();
        return pending;
    }

    /// Invalidates only the executing ticker's mounted subtree for paint or layout in this frame.
    public void invalidateTickerOwner(Widget owner, DirtyDomain domain) {
        invalidateFromTicker(owner, domain);
    }

    /// Number of registered tickers currently requesting frames.
    public int activeTickers() {
        checkThread();
        int count = 0;
        for (var registration : tickers) if (registration.ticker.isActive()) count++;
        return count;
    }

    /// Teardown is independent of the application's unmount hook.
    @Override
    protected void retireInteraction(Widget widget) {
        effectiveViewportObservers.remove(widget);
        acceleratorOwners.remove(widget);
        accessKeys.onUnmount(widget);
        try {
            drag.onUnmount(widget);
        } finally {
            try {
                input.onUnmount(widget);
            } finally {
                focus.onUnmount(widget);
            }
        }
    }

    /// Enables the built-in engine in addition to any installed phase hooks.
    public void configureViewport(Size viewportSize, float scaleFactor, Color backgroundColor) {
        checkExternalMutation();
        Objects.requireNonNull(viewportSize);
        Objects.requireNonNull(backgroundColor);
        if (!(scaleFactor > 0) || !Float.isFinite(scaleFactor)) throw new IllegalArgumentException("Invalid scale");
        if (!viewportSize.equals(viewport) || scale != scaleFactor) markPending(DirtyDomain.LAYOUT.mask());
        if (!backgroundColor.equals(background)) markPending(DirtyDomain.PAINT.mask());
        viewport = viewportSize;
        scale = scaleFactor;
        background = backgroundColor;
    }

    /// Last immutable scene, unchanged by a rejected frame.
    public @Nullable Scene lastScene() {
        checkThread();
        return scene;
    }

    /// Captures a standalone, origin-shifted vector snapshot of {@code target} using default options.
    public WidgetSnapshot captureSubtreeScene(Widget target) {
        return captureSubtreeScene(target, null, SubtreeSnapshotOptions.defaults());
    }

    /// Captures a standalone, origin-shifted vector snapshot of {@code target} using {@code options}.
    public WidgetSnapshot captureSubtreeScene(Widget target, SubtreeSnapshotOptions options) {
        return captureSubtreeScene(target, null, options);
    }

    /// Captures a standalone, origin-shifted, pose-frozen vector snapshot of {@code target}.
    public WidgetSnapshot captureSubtreeScene(Widget target, @Nullable EvaluatedPose pose,
                                              SubtreeSnapshotOptions options) {
        checkThread();
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(options, "options");
        if (!target.isMounted()) {
            throw new IllegalArgumentException("Target widget is not mounted");
        }
        @Nullable Widget walk = target;
        while (walk != null && walk.parent() != null) {
            walk = walk.parent();
        }
        if (walk != root()) {
            throw new IllegalArgumentException("Target widget belongs to a different UIRuntime");
        }
        @Nullable Scene currentScene = scene;
        if (currentScene == null) {
            throw new IllegalStateException("Target widget has no committed scene node; commit the runtime first");
        }
        @Nullable SceneNode source = projector.lastNode(target);
        if (source == null) {
            throw new IllegalStateException("Target widget has no committed scene node; commit the runtime first");
        }
        EvaluatedPose effectivePose = pose != null ? pose
                : currentScene.hasCompositionTracks()
                        ? EvaluatedPose.sample(currentScene.compositionTracks(), compositionTimeNanos)
                        : EvaluatedPose.EMPTY;
        SceneNode frozen = GhostSnapshot.freezeSubtree(source, effectivePose);
        Rect sourceBounds = projector.lastBounds(target);
        Rect rawBounds = options.includeVisualOverflow()
                ? sourceBounds.union(frozen.localBounds())
                : sourceBounds;
        Rect captureBounds = rawBounds.isEmpty()
                ? Rect.EMPTY
                : rawBounds.outset(options.padding(), options.padding());
        float effectiveScale = options.scaleFactor() > 0f ? options.scaleFactor() : scale;
        SceneNode shiftedRoot = captureBounds.isEmpty()
                ? new GroupNode(Long.MIN_VALUE, List.of())
                : new TransformNode(Long.MIN_VALUE,
                        Affine.translate(-captureBounds.x(), -captureBounds.y()), frozen);
        Scene snapshotScene = Scene.of(commitVersion(), captureBounds.size(), effectiveScale,
                options.backgroundColor(), shiftedRoot);
        return new WidgetSnapshot(snapshotScene, sourceBounds, captureBounds, effectiveScale);
    }

    /// Supplies retained-node diagnostics for the current surface.
    public SceneProjector sceneProjector() {
        checkThread();
        return projector;
    }

    /// Last published version, or zero before the first commit.
    @Override
    public long commitVersion() {
        checkThread();
        return snapshot == null ? 0 : snapshot.commitVersion();
    }

    /// Last immutable publication, unchanged by a failed frame.
    public @Nullable CommitSnapshot lastSnapshot() {
        checkThread();
        return snapshot;
    }

    /// Failure of a root fallback, if any.
    public @Nullable Throwable lastFailure() {
        checkThread();
        return failure;
    }

    /// Generation of the current physical surface.
    @Override
    public long surfaceGeneration() {
        checkThread();
        return surfaceGeneration;
    }

    /// Invalidates presentation without remounting components.
    public void replaceSurface() {
        checkExternalMutation();
        updateSurfaceGeneration(surfaceGeneration + 1);
    }

    /// Installs a phase entry observer. The same write restrictions apply to callbacks.
    public void setPhaseHook(CommitPhase stage, Runnable hook) {
        checkExternalMutation();
        if (stage == IDLE) throw new IllegalArgumentException("Idle has no callback");
        hooks.put(stage, Objects.requireNonNull(hook));
    }

    /// Registers a writer-thread ticker for the supplied lifetime.
    public void addTicker(EffectScope scope, FrameTicker ticker) {
        checkThread();
        var entry = new Registration(scope, Objects.requireNonNull(ticker));
        scope.onDispose(() -> tickers.remove(entry));
        tickers.add(entry);
        if (entry.ticker.isActive() && phase == IDLE) onWorkPending();
    }

    /// Notifies the runtime when an already-registered ticker resumes activity while idle.
    public void notifyTickerActive() {
        checkThread();
        if (phase == IDLE) onWorkPending();
    }

    /// Registers a one-shot writer callback executed in {@code IDLE} immediately before the next commit.
    /// Useful for frame-paced coalesced progress writes that must mutate signals safely.
    public void runBeforeNextCommit(Runnable action) {
        checkThread();
        Objects.requireNonNull(action, "action");
        beforeCommit.add(action);
        if (phase == IDLE) onWorkPending();
    }

    /// Drains all queued pre-commit callbacks while {@code phase == IDLE}.
    private void drainBeforeCommit() {
        if (beforeCommit.isEmpty()) return;
        var batch = List.copyOf(beforeCommit);
        beforeCommit.clear();
        for (var action : batch) {
            action.run();
        }
    }

    /// Returns a reusable writer-thread layout engine initialized with default dictionaries.
    public TextLayoutEngine textLayoutEngine() {
        checkThread();
        TextLayoutEngine engine = textLayoutEngine;
        if (engine == null) {
            engine = TextLayoutEngine.withDefaultDictionaries();
            textLayoutEngine = engine;
        }
        return engine;
    }

    /// Reports actual demand, excluding dormant controllers.
    @Override
    public boolean hasPendingWork() {
        checkThread();
        if (awaitingReplacement()) return false;
        if (!beforeCommit.isEmpty()) return true;
        if (pending != 0 || styleActive || !after.isEmpty()) return true;
        for (var registration : tickers) if (registration.ticker.isActive()) return true;
        return false;
    }

    /// Registers work for phase eight. A hook registered there belongs to the next publication.
    @Override
    public void scheduleAfterCommit(Runnable action) {
        checkThread();
        after.addLast(bindCallback(Objects.requireNonNull(action)));
        if (phase == IDLE) onWorkPending();
    }

    /// Rejects synchronous re-entry into the writer.
    private void requireIdle() {
        checkThread();
        if (phase != IDLE) throw new CommitPhaseViolationException(phase, "Reentrant commit or input");
    }

    /// Enters a phase before notifying host observers.
    private void enter(CommitPhase stage) {
        phase = stage;
        @Nullable Runnable hook = hooks.get(stage);
        if (hook != null) hook.run();
    }

    /// Batches mutations under a policy retained by the effects they invalidate.
    public void withAnimation(AnimationTransaction transaction, Runnable body) {
        checkThread();
        Objects.requireNonNull(transaction);
        Objects.requireNonNull(body);
        try {
            ReactiveContext.withMutationCause(transaction, () -> Signal.batch(body));
        } finally {
            if (phase == IDLE && hasPendingWork()) onWorkPending();
        }
    }

    /// Applies a transition to eligible changes in this batch.
    public void withAnimation(TransitionSpec spec, Runnable body) {
        withAnimation(AnimationTransaction.of(spec), body);
    }

    /// Applies spring motion to eligible changes in this batch.
    public void withAnimation(SpringSpec spring, Runnable body) {
        withAnimation(AnimationTransaction.spring(spring), body);
    }

    /// Snaps both implicit and locally configured transitions for these mutations.
    public void withoutAnimation(Runnable body) {
        withAnimation(AnimationTransaction.DISABLED, body);
    }

    /// Coalesces event writes. Mounted subscriptions are pulled in the following propagation phase.
    @Override
    public void runEventBatch(Runnable batch) {
        requireIdle();
        event = Objects.requireNonNull(batch);
        phase = EVENT_BATCH;
        try {
            Signal.batch(dispatch);
        } finally {
            event = null;
            phase = IDLE;
        }
        if (hasPendingWork()) onWorkPending();
    }

    /// Tickers may unregister through disposal during error recovery.
    private void advance() {
        int count = tickers.size();
        if (count == 0) return;
        if (count == 1) {
            var registration = tickers.getFirst();
            if (!registration.scope.isDisposed() && registration.ticker.isActive()) {
                pending |= DirtyDomain.REACTIVE.mask();
                tick(registration.scope, () -> registration.ticker.tick(frameTime));
            }
            return;
        }
        @Nullable Registration[] buffer = tickerBuffer;
        if (buffer == null || buffer.length < count) {
            buffer = new @Nullable Registration[count];
            tickerBuffer = buffer;
        }
        for (int i = 0; i < count; i++) buffer[i] = tickers.get(i);
        try {
            for (int i = 0; i < count; i++) {
                var registration = Objects.requireNonNull(buffer[i]);
                if (!registration.scope.isDisposed() && registration.ticker.isActive()) {
                    pending |= DirtyDomain.REACTIVE.mask();
                    tick(registration.scope, () -> registration.ticker.tick(frameTime));
                }
            }
        } finally {
            Arrays.fill(buffer, 0, count, null);
        }
    }

    /// Counters for the last successful publication.
    private CommitMetrics lastMetrics = CommitMetrics.EMPTY;

    /// Returns work counts on the writer thread.
    public CommitMetrics lastCommitMetrics() {
        checkThread();
        return lastMetrics;
    }

    /// Builds a non-hit-testable top-level dual-ring focus overlay painter covering primary focus
    /// and every active, unblocked navigation group cursor.
    private @Nullable Consumer<Canvas> focusOverlayPainter(Size viewport) {
        @Nullable FocusTarget primaryTarget = focus.isFocusVisible() ? focus.currentFocus() : null;
        var groupRings = focus.activeGroupOverlays();
        boolean hasPrimary = primaryTarget != null
                && primaryTarget.widget().isMounted()
                && primaryTarget.widget().usesOverlayFocusRing();
        if (!hasPrimary && groupRings.isEmpty()) return null;
        @Nullable FocusVisualStyle primaryStyle = hasPrimary
                ? primaryTarget.widget().environment().get(Environment.FOCUS_VISUAL_STYLE)
                : null;
        boolean drawPrimary = hasPrimary && primaryStyle != null
                && (primaryStyle.primaryWidth() > 0f || primaryStyle.secondaryWidth() > 0f);
        if (!drawPrimary && groupRings.isEmpty()) return null;
        return canvas -> {
            if (drawPrimary) {
                paintDualRing(canvas, primaryTarget, primaryStyle, viewport);
            }
            for (int i = 0; i < groupRings.size(); i++) {
                var ring = groupRings.get(i);
                var target = ring.target();
                Widget widget = target.widget();
                if (!widget.isMounted()) continue;
                @Nullable FocusVisualStyle style = ring.style() != null
                        ? ring.style()
                        : widget.environment().get(Environment.FOCUS_VISUAL_STYLE);
                if (style == null || (style.primaryWidth() <= 0f && style.secondaryWidth() <= 0f)) continue;
                // Avoid drawing an identical duplicate ring directly over the primary focus ring.
                if (drawPrimary && target.equals(primaryTarget) && style.equals(primaryStyle)) continue;
                if (ring.style() == null && !widget.usesOverlayFocusRing()) continue;
                paintDualRing(canvas, target, style, viewport);
            }
        };
    }

    /// Strokes a single dual-ring focus indicator in viewport-clamped world coordinates.
    private void paintDualRing(Canvas canvas, FocusTarget target, FocusVisualStyle style, Size viewport) {
        Widget widget = target.widget();
        if (!widget.isMounted() || widget.layoutGeometry() == null) return;
        Rect widgetBounds = PaintOrder.bounds(widget);
        Rect local = new Rect(0f, 0f, widgetBounds.width(), widgetBounds.height());
        if (target.partId() != null && hits != null) {
            @Nullable var part = hits.part(widget, target.partId());
            if (part != null) local = part.localBounds();
        }
        @Nullable RoundedRect custom = widget.focusVisualBounds(local);
        RoundedRect localShape = custom != null ? custom : RoundedRect.of(local, style.defaultRadii());
        float wx = 0f, wy = 0f;
        for (@Nullable Widget cur = widget; cur != null; cur = cur.parent()) {
            if (cur.layoutGeometry() != null) {
                Rect b = PaintOrder.bounds(cur);
                wx += b.x();
                wy += b.y();
            }
            @Nullable Widget p = cur.parent();
            if (p instanceof ScrollableViewport vp) {
                wx -= (float) vp.scrollTranslationX();
                wy -= (float) vp.scrollTranslationY();
            }
        }
        Rect worldBounds = new Rect(
                localShape.bounds().x() + wx,
                localShape.bounds().y() + wy,
                localShape.bounds().width(),
                localShape.bounds().height());
        CornerRadii baseRadii = localShape.radii();
        if (style.secondaryWidth() > 0f) {
            float off = style.outset() + style.secondaryWidth() * 0.5f;
            Rect r = clampRingRect(worldBounds.outset(off, off), style.secondaryWidth(), viewport);
            canvas.strokeRoundedRect(RoundedRect.of(r, expandRadii(baseRadii, off)),
                    style.secondaryWidth(), Brush.solid(style.secondaryColor()));
        }
        if (style.primaryWidth() > 0f) {
            float off = style.outset() + style.secondaryWidth() + style.primaryWidth() * 0.5f;
            Rect r = clampRingRect(worldBounds.outset(off, off), style.primaryWidth(), viewport);
            canvas.strokeRoundedRect(RoundedRect.of(r, expandRadii(baseRadii, off)),
                    style.primaryWidth(), Brush.solid(style.primaryColor()));
        }
    }

    /// Clamps a focus ring centerline rectangle so the entire stroke stays inside the viewport.
    private static Rect clampRingRect(Rect rect, float strokeWidth, Size viewport) {
        float half = strokeWidth * 0.5f;
        float x0 = Math.max(half, rect.x());
        float y0 = Math.max(half, rect.y());
        float x1 = Math.min(Math.max(x0, viewport.width() - half), rect.maxX());
        float y1 = Math.min(Math.max(y0, viewport.height() - half), rect.maxY());
        return new Rect(x0, y0, Math.max(0f, x1 - x0), Math.max(0f, y1 - y0));
    }

    /// Expands corner radii outward while clamping negative results to zero.
    private static CornerRadii expandRadii(CornerRadii radii, float delta) {
        return new CornerRadii(
                Math.max(0f, radii.topLeft() + delta),
                Math.max(0f, radii.topRight() + delta),
                Math.max(0f, radii.bottomRight() + delta),
                Math.max(0f, radii.bottomLeft() + delta));
    }

    /// Renders collision-avoided KeyTip badges in the non-hit-testable top overlay when active.
    private @Nullable Consumer<Canvas> keyTipOverlayPainter() {
        if (!accessKeys.isActive()) return null;
        accessKeys.refreshTips();
        var tips = accessKeys.activeTips();
        if (tips.isEmpty()) return null;
        return canvas -> {
            var bg = Brush.solid(Color.srgb(0.10f, 0.12f, 0.16f, 0.96f));
            var border = Brush.solid(Color.WHITE);
            for (KeyTipEntry entry : tips) {
                if (entry.badgeBounds().isEmpty()) continue;
                var pill = RoundedRect.of(entry.badgeBounds(), CornerRadii.all(4f));
                canvas.fillRoundedRect(pill, bg);
                canvas.strokeRoundedRect(pill, 1f, border);
            }
        };
    }

    /// Combines optional focus, KeyTip, and drag overlay painters without allocating when empty.
    private static @Nullable Consumer<Canvas> combineOverlays(@Nullable Consumer<Canvas> first,
                                                              @Nullable Consumer<Canvas> second) {
        if (first == null) return second;
        if (second == null) return first;
        return canvas -> {
            first.accept(canvas);
            second.accept(canvas);
        };
    }

    /// Publishes once after every guarded phase succeeds.
    @SuppressWarnings("try")
    private void publish() {
        try (var guard = ReactiveContext.installGuard(this::checkWrite)) {
            enter(REACTIVE_PROPAGATION);
            advance();
            propagate();
            enter(STRUCTURAL_RECONCILIATION);
            reconcileTree();
            enter(STYLE_RESOLUTION);
            resolveDirtyStyles();
            enter(LAYOUT_AND_SNAP);
            walk();
            @Nullable Size size = viewport;
            @Nullable Widget root = root();
            var engine = layoutEngine();
            if (size != null && root != null && (hasLayoutHook || engine.hasPendingLayout(root, BoxConstraints.tight(size), scale))) {
                engine.layout(root, BoxConstraints.tight(size), scale);
            } else {
                engine.resetPassMetrics();
            }
            boolean rebuiltHits = false;
            enter(SCENE_PROJECTION);
            walk();
            @Nullable Scene candidate = null;
            @Nullable HitTestSnapshot geometry = null;
            if (size != null) {
                while (true) {
                    @Nullable Widget activeRoot = root();
                    try {
                        var order = CoreInternalAccess.buildPaintOrder(this);
                        var topOverlay = combineOverlays(
                                combineOverlays(focusOverlayPainter(size), keyTipOverlayPainter()),
                                drag.overlayPainter());
                        candidate = CoreInternalAccess.stageScene(projector, activeRoot, commitVersion() + 1, size,
                                scale, background, topOverlay,
                                drag.overlayNode(), drag.overlayOffset(), compositionTimeNanos, order);
                        boolean reuseHits = hits != null && !hitGeometryDirty && !projector.transformsChanged()
                                && hits.surfaceGeneration() == surfaceGeneration
                                && (pending & DirtyDomain.STRUCTURE.mask()) == 0
                                && ((pending & DirtyDomain.LAYOUT.mask()) == 0 || engine.unchangedTextGeometry()
                                && hits.viewportSize().equals(size) && hits.scaleFactor() == scale);
                        rebuiltHits = !reuseHits;
                        geometry = reuseHits
                                ? hits.withVersion(commitVersion() + 1)
                                : CoreInternalAccess.createHitTestSnapshot(commitVersion() + 1, surfaceGeneration,
                                        size, scale, activeRoot, hits, order,
                                        CoreInternalAccess.projectedTransforms(projector), compositionTimeNanos);
                        break;
                    } catch (HitTestSnapshot.PartFailure failure) {
                        projector.rejectProjection();
                        handle(failure.owner(), failure.failure());
                    } catch (RuntimeException failure) {
                        @Nullable Widget owner = projector.failedWidget();
                        projector.rejectProjection();
                        if (owner == null) throw failure;
                        handle(owner, failure);
                    }
                }
                if (semantics.isSubscribed()) semantics.stage(geometry);
            }
            enter(ATOMIC_PUBLISH);
            publishTree();
            lastMetrics = new CommitMetrics(lastStyleResolvedNodes, engine.lastVisitedNodes(), engine.lastMeasuredNodes(),
                    engine.lastPlacedNodes(), size == null ? 0 : projector.lastProjectedNodes(),
                    size == null ? 0 : projector.lastRecordedDisplayLists(), rebuiltHits);
            projector.acceptProjection();
            scene = candidate;
            if (hits != null) {
                hitHistory.addFirst(hits);
                while (hitHistory.size() > 4) hitHistory.removeLast();
            }
            hits = geometry;
            hitGeometryDirty = false;
            semantics.acceptProjection();
            snapshot = new CommitSnapshot(commitVersion() + 1, surfaceGeneration, frameTime, pending);
            pending = 0;
            transitions.accept();
            resumeViewports();
            failure = null;
        }
    }

    /// Captures a fixed prefix so callbacks cannot grow their own dispatch turn.
    private void postCommit() {
        int count = after.size();
        phase = POST_COMMIT_EFFECTS;
        Signal.batch(() -> {
            retirePrevious();
            focus.validateFocus();
            input.gestureArena().validateEntries();
            enter(POST_COMMIT_EFFECTS);
            semantics.notifySubscribers();
            notifyEffectiveViewports();
            for (int i = 0; i < count; i++) after.removeFirst().run();
        });
    }

    /// Runs bounded follow-up commits for explicitly scheduled effects. Time never advances implicitly.
    /// If a live root exhausts all fallbacks, the last publication remains visible until mount or unmount.
    @Override
    @SuppressWarnings("try")
    public @Nullable CommitSnapshot commitFrame(long frameTimeNanos) {
        requireIdle();
        workNotified = false;
        if (!hasPendingWork()) return null;
        drainBeforeCommit();
        compositionTimeNanos = frameTimeNanos;
        frameTime = frameClock == null ? frameTimeNanos : frameClock.applyAsLong(frameTimeNanos);
        boolean completed = false;
        try {
            for (int cascade = 0; cascade < MAX_CASCADE; cascade++) {
                @Nullable var listener = commitListener;
                long started = listener == null ? 0 : System.nanoTime();
                int retained = after.size();
                try {
                    publish();
                } catch (RuntimeException | Error ex) {
                    try {
                        projector.rejectProjection();
                        semantics.rejectProjection();
                        phase = STRUCTURAL_RECONCILIATION;
                        try (var guard = ReactiveContext.installGuard(this::checkWrite)) {
                            rollbackTree(ex instanceof RecoveryFailure);
                        }
                    } catch (RuntimeException | Error cleanup) {
                        if (cleanup != ex) ex.addSuppressed(cleanup);
                    } finally {
                        transitions.reject();
                        while (after.size() > retained) after.removeLast();
                    }
                    if (ex instanceof RecoveryFailure rejected) {
                        failure = rejected.getCause();
                        completed = true;
                        return snapshot;
                    }
                    throw ex;
                }
                postCommit();
                if (listener != null && listener == commitListener) {
                    listener.accept(Objects.requireNonNull(snapshot), System.nanoTime() - started);
                }
                if (after.isEmpty()) {
                    completed = true;
                    return snapshot;
                }
            }
            after.clear();
            throw new IllegalStateException("Post-commit cascade exceeded " + MAX_CASCADE + " publications");
        } finally {
            phase = IDLE;
            if (completed && hasPendingWork()) onWorkPending();
        }
    }

    /// Whether shutdown has begun. Safe for writer-thread cleanup after mount disposal.
    public boolean isClosed() {
        return closed;
    }

    /// Retires every mount, dropping outstanding host callbacks.
    @Override
    public void close() {
        if (closed) return;
        requireIdle();
        input.setPointerFilter(null);
        input.setKeyFilter(null);
        closed = true;
        phase = STRUCTURAL_RECONCILIATION;
        try {
            try {
                transitions.close();
                deadlineQueue.clear();
            } finally {
                lastMetrics = CommitMetrics.EMPTY;
                closeTree();
            }
        } finally {
            semantics.close();
            effectiveViewportObservers.clear();
            acceleratorOwners.clear();
            accessKeys.deactivate();
            hitHistory.clear();
            hits = null;
            scene = null;
            after.clear();
            commitListener = null;
            workPendingListener = null;
            workNotified = false;
            deadlineWakeupListener = null;
            lastNotifiedDeadline = Long.MAX_VALUE;
            visualPoseSupplier = null;
            monotonicClock = System::nanoTime;
            frameClock = null;
            hooks.clear();
            tickers.clear();
            tickerBuffer = null;
            textLayoutEngine = null;
            phase = IDLE;
        }
    }

    /// Current logical frame clock, including any virtual clock adjustment.
    public long frameTimeNanos() { return frameTime; }

    /// Latest configured viewport, or null before configuration. This snapshot is not reactive.
    public @Nullable Size viewportSize() { return viewport; }
}
