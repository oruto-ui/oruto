package org.glavo.oruto.core;

import java.util.ArrayDeque;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.LongUnaryOperator;
import java.util.function.ObjLongConsumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.adorner.AdornerRegistry;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.MovableContent;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetHost;
import org.glavo.oruto.core.dnd.DragManager;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.AccessKeyManager;
import org.glavo.oruto.core.input.AcceleratorConflictPolicy;
import org.glavo.oruto.core.input.HitTestSnapshot;
import org.glavo.oruto.core.input.InputDispatcher;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.internal.TransitionCoordinator;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.scene.SceneProjector;
import org.glavo.oruto.core.semantics.SemanticsBus;
import org.glavo.oruto.core.style.TransitionSpec;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.text.TextLayoutEngine;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.core.CommitPhase.*;

/// Single-writer logical commit loop. No clock, thread or presentation wait is created here.
@NotNullByDefault
public final class UIRuntime extends WidgetHost implements AutoCloseable {
    /// Bounds post-commit feedback without limiting independent events.
    private static final int MAX_CASCADE = 32;

    static {
        // Ensure HitTestSnapshot registers its internal factory before first commit.
        new HitTestSnapshot(0, 0, new Size(0, 0), 1, null);
    }

    /// Optional presentation source. Reading it never schedules a UI commit.
    private @Nullable Supplier<EvaluatedPose> visualPoseSupplier;
    /// Writer-owned alarms independent of pending frame work.
    private final DeadlineQueue deadlineQueue = new DeadlineQueue(this);
    /// Live frame-ticker registrations and zero-allocation advancement buffer.
    private final FrameTickerRegistry tickerRegistry = new FrameTickerRegistry();
    /// Sparse effective-viewport observer coordinator.
    private final SubtreeSnapshotter snapshotter = new SubtreeSnapshotter();
    /// Keyboard accelerator registration and conflict-aware dispatcher.
    private final AcceleratorRouter acceleratorRouter = new AcceleratorRouter(this);
    /// Receives successful publications and their execution time in nanoseconds.
    private final List<ObjLongConsumer<CommitSnapshot>> commitListeners = new java.util.ArrayList<>();
    /// Optional coalesced callbacks fired once per idle-to-pending transition.
    private final List<Runnable> workPendingListeners = new java.util.ArrayList<>();
    /// Whether the work-pending listener has already been notified for the current idle interval.
    private boolean workNotified;
    /// Optional timestamp mapping applied once per logical frame.
    private @Nullable LongUnaryOperator frameClock;
    /// Host diagnostics and optional integration points, called inside their phase barriers.
    private final Map<CommitPhase, Runnable> hooks = new EnumMap<>(CommitPhase.class);
    /// Reusable paragraph layout engine shared across widgets on this writer thread.
    private @Nullable TextLayoutEngine textLayoutEngine;
    /// FIFO after successful publication.
    private final ArrayDeque<Runnable> after = new ArrayDeque<>();
    /// Null keeps the original host-driven layout and projection hooks.
    private @Nullable Size viewport;
    /// Physical pixels per logical unit.
    private float scale = 1;
    /// Clear color of the configured viewport.
    private Color background = Color.TRANSPARENT;
    /// Stages transfers and exit snapshots alongside the scene.
    private final TransitionCoordinator transitions = new TransitionCoordinator(this);
    /// Tracks published scenes, hit-test history, metrics, and surface generation.
    private final PublishedFrameState frames = new PublishedFrameState(transitions);
    /// Input path and capture storage, reused across commits.
    private final InputDispatcher input = new InputDispatcher(this);
    /// In-app typed drag and drop coordinator.
    private final DragManager drag = new DragManager(this);
    /// Resolves focus using the currently presented tree.
    private final FocusManager focus = new FocusManager(this, this::restoreAncestorFocus);
    /// Dormant until a consumer subscribes.
    private final SemanticsBus semantics = new SemanticsBus(this);
    /// Manages standalone-Alt KeyTip discovery mode and collision-avoided badge rects.
    private final AccessKeyManager accessKeys = new AccessKeyManager(this);
    /// Manages zero-node paint adorners and interactive adorner host synchronization.
    private final AdornerRegistry adorners = new AdornerRegistry(this);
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

    /// Package-private writer-thread check delegated by collaborators.
    void verifyWriterThread() {
        checkThread();
    }

    /// Package-private helper allowing collaborators to flag reactive work.
    void markReactivePending() {
        pending |= DirtyDomain.REACTIVE.mask();
    }

    /// Package-private helper allowing collaborators to execute a scoped tick with error isolation.
    void runScopedTick(EffectScope scope, Runnable action) {
        tick(scope, action);
    }

    /// Package-private bridge delegating fault handling to {@link WidgetHost#handle}.
    void handleFault(Widget node, RuntimeException failure) {
        handle(node, failure);
    }

    /// Selects the time base for future relative deadlines without rebasing existing timestamps.
    public void setMonotonicClock(LongSupplier clock) {
        checkExternalMutation();
        deadlineQueue.setClock(clock);
    }

    /// Current unscaled clock, for temporary drivers that restore the previous time source.
    public LongSupplier monotonicClock() {
        checkThread();
        return deadlineQueue.clock();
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

    /// Earliest live timestamp, or {@link Long#MAX_VALUE} when no alarm is needed.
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

    /// Subscribes to changes in the earliest deadline, using {@link Long#MAX_VALUE} to disarm.
    public Runnable addDeadlineWakeupListener(LongConsumer listener) {
        checkExternalMutation();
        return deadlineQueue.addWakeupListener(listener);
    }

    /// Subscribes to each publication after its post-commit effects, including cascaded commits.
    public Runnable addCommitListener(ObjLongConsumer<CommitSnapshot> listener) {
        checkExternalMutation();
        Objects.requireNonNull(listener, "listener");
        commitListeners.add(listener);
        return () -> commitListeners.remove(listener);
    }

    /// Subscribes a coalesced callback invoked once when work transitions to pending while idle.
    public Runnable addWorkPendingListener(Runnable listener) {
        checkExternalMutation();
        Objects.requireNonNull(listener, "listener");
        workPendingListeners.add(listener);
        workNotified = false;
        return () -> workPendingListeners.remove(listener);
    }

    /// Notifies installed listeners at most once until the next commit clears the latch.
    @Override
    protected void onWorkPending() {
        if (closed || workNotified || phase != IDLE || workPendingListeners.isEmpty()) return;
        if (awaitingReplacement()) return;
        workNotified = true;
        for (var listener : List.copyOf(workPendingListeners)) {
            listener.run();
        }
    }

    /// Maps host timestamps to animation time. The mapping must preserve monotonicity.
    public void setFrameClock(@Nullable LongUnaryOperator clock) {
        checkExternalMutation();
        frameClock = clock;
    }

    /// Snapshots only live content from the previously accepted scene.
    @Override protected void onBeforeUnmount(Widget node, @Nullable AnimationTransaction transaction) {
        if (!closed && frames.hits != null && frames.scene != null) {
            transitions.capture(node, transaction, frames.hits, frames.scene, frames.projector, compositionTimeNanos, false);
        }
    }

    /// Records the original viewport position before tree links change.
    @Override protected void onBeforeMove(MovableContent node, @Nullable AnimationTransaction transaction) {
        if (frames.hits != null && frames.scene != null) {
            transitions.capture(node, transaction, frames.hits, frames.scene, frames.projector, compositionTimeNanos, true);
        }
    }

    /// Configures how ambiguous matching keyboard accelerators are resolved.
    public void setAcceleratorConflictPolicy(AcceleratorConflictPolicy policy) {
        checkThread();
        acceleratorRouter.setConflictPolicy(policy);
    }

    /// Returns the active accelerator conflict resolution policy.
    public AcceleratorConflictPolicy acceleratorConflictPolicy() {
        checkThread();
        return acceleratorRouter.conflictPolicy();
    }

    /// Subscribes a diagnostic listener notified whenever multiple active accelerators match the same key event.
    public Runnable addAmbiguousShortcutListener(
            BiConsumer<KeyEvent, @Unmodifiable List<Widget>> listener) {
        checkThread();
        return acceleratorRouter.addAmbiguousListener(listener);
    }

    /// Returns this runtime's access-key and KeyTip manager.
    public AccessKeyManager accessKeyManager() {
        checkThread();
        return accessKeys;
    }

    /// Synchronizes a widget's accelerator registration with this runtime.
    public void syncAcceleratorOwner(Widget widget) {
        checkThread();
        acceleratorRouter.sync(widget);
    }

    /// Attempts to dispatch an unhandled key-down event against registered widget accelerators.
    public boolean tryDispatchAccelerator(KeyEvent event, @Nullable FocusTarget focus, @Nullable HitTestSnapshot frame) {
        checkThread();
        return acceleratorRouter.tryDispatch(event, focus, frame, visualPose());
    }

    /// Reports whether an incomplete multi-step key sequence is currently awaiting follow-up keys.
    public boolean hasPendingKeySequence() {
        checkThread();
        return acceleratorRouter.hasPendingSequence();
    }

    /// Attempts to advance or abort an active multi-step key sequence before normal key routing.
    public boolean tryContinuePendingKeySequence(KeyEvent event, @Nullable FocusTarget focus,
                                                 @Nullable HitTestSnapshot frame) {
        checkThread();
        return acceleratorRouter.tryContinuePendingSequence(event, focus, frame, visualPose());
    }

    /// Cancels any active multi-step key sequence and clears its one-shot timeout handle.
    public void cancelPendingKeySequence() {
        checkThread();
        acceleratorRouter.cancelPendingSequence();
    }

    /// Configures the timeout before an incomplete multi-step key sequence resets automatically.
    public void setKeySequenceTimeout(java.time.Duration timeout) {
        checkThread();
        acceleratorRouter.setSequenceTimeout(timeout);
    }

    /// Returns the active multi-step key sequence timeout.
    public java.time.Duration keySequenceTimeout() {
        checkThread();
        return acceleratorRouter.sequenceTimeout();
    }

    /// Returns the reactive signal exposing the active multi-step chord prefix and eligible continuations.
    public org.glavo.oruto.base.reactive.ReadableSignal<org.glavo.oruto.core.input.@Nullable ActiveKeySequence> activeKeySequenceSignal() {
        checkThread();
        return acceleratorRouter.activeKeySequenceSignal();
    }

    /// Registers or removes a widget from opt-in effective-viewport tracking.
    public void syncEffectiveViewportObserver(Widget widget) {
        checkThread();
        snapshotter.syncObserver(widget);
    }

    /// Number of currently mounted widgets subscribed to effective-viewport notifications.
    public int effectiveViewportObserverCount() {
        checkThread();
        return snapshotter.observerCount();
    }

    /// Registers pre-mount effective-viewport, accelerator, and access-key subscriptions once a mount commits.
    @Override
    protected void onWidgetMounted(Widget node) {
        if (node.hasEffectiveViewportObserver()) {
            snapshotter.syncObserver(node);
        }
        if (node.hasAccelerators()) {
            acceleratorRouter.sync(node);
        }
        if (node.accessKey() != null) {
            accessKeys.syncWidget(node);
        }
    }

    /// Adopts the platform's initial surface generation before the first logical commit.
    public void bindSurfaceGeneration(long generation) {
        checkExternalMutation();
        if (generation < 0) throw new IllegalArgumentException("Negative surface generation");
        if (frames.snapshot != null && generation != frames.surfaceGeneration) {
            throw new IllegalStateException("Cannot rebind a published surface");
        }
        frames.surfaceGeneration = generation;
    }

    /// Synchronizes surface generation after a native resize or DPI transition without remounting.
    public void updateSurfaceGeneration(long generation) {
        checkExternalMutation();
        if (generation < 0) throw new IllegalArgumentException("Negative surface generation");
        if (frames.surfaceGeneration != generation) {
            frames.surfaceGeneration = generation;
            markPending(DirtyDomain.PAINT.mask());
            input.gestureArena().cancelAll();
        }
    }

    /// Last accepted geometric input snapshot.
    public @Nullable HitTestSnapshot lastHitTestSnapshot() {
        checkThread();
        return frames.hits;
    }

    /// Advances once per committed scroll change, including absolute virtual list seeks.
    public long scrollEpoch() {
        checkThread();
        return frames.scrollEpoch();
    }

    /// Returns retained geometry for causal checks, or null for an expired publication.
    public @Nullable HitTestSnapshot hitTestSnapshot(long version) {
        checkThread();
        return frames.hitTestSnapshot(version);
    }

    /// Single-writer input router.
    public InputDispatcher inputDispatcher() {
        checkThread();
        return input;
    }

    /// Registers an {@link EffectScope}-bound listener invoked when a pointer press lands outside
    /// {@code widget}'s subtree (including logical portal descendants) while active and unblocked.
    public org.glavo.oruto.base.reactive.Subscription onOutsidePointerPress(
            EffectScope scope, Widget widget, Consumer<org.glavo.oruto.core.input.PointerEvent> listener) {
        checkThread();
        return input.onOutsidePointerPress(scope, widget, listener);
    }

    /// Registers an {@link EffectScope}-bound action invoked when a pointer press lands outside {@code widget}.
    public org.glavo.oruto.base.reactive.Subscription onOutsidePointerPress(
            EffectScope scope, Widget widget, Runnable action) {
        Objects.requireNonNull(action, "action");
        return onOutsidePointerPress(scope, widget, _ -> action.run());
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

    /// Registry coordinating zero-node paint adorners and interactive adorner hosts.
    public AdornerRegistry adorners() {
        checkThread();
        return adorners;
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
        return tickerRegistry.activeCount();
    }

    /// Teardown is independent of the application's unmount hook.
    @Override
    protected void retireInteraction(Widget widget) {
        snapshotter.remove(widget);
        acceleratorRouter.remove(widget);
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
        return frames.scene;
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
        return SubtreeSnapshotter.capture(root(), frames.scene, frames.projector, commitVersion(), scale,
                compositionTimeNanos, target, pose, options);
    }

    /// Supplies retained-node diagnostics for the current surface.
    public SceneProjector sceneProjector() {
        checkThread();
        return frames.projector;
    }

    /// Last published version, or zero before the first commit.
    @Override
    public long commitVersion() {
        checkThread();
        return frames.commitVersion();
    }

    /// Last immutable publication, unchanged by a failed frame.
    public @Nullable CommitSnapshot lastSnapshot() {
        checkThread();
        return frames.snapshot;
    }

    /// Failure of a root fallback, if any.
    public @Nullable Throwable lastFailure() {
        checkThread();
        return frames.failure;
    }

    /// Generation of the current physical surface.
    @Override
    public long surfaceGeneration() {
        checkThread();
        return frames.surfaceGeneration;
    }

    /// Invalidates presentation without remounting components.
    public void replaceSurface() {
        checkExternalMutation();
        updateSurfaceGeneration(frames.surfaceGeneration + 1);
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
        if (tickerRegistry.add(scope, ticker) && phase == IDLE) onWorkPending();
    }

    /// Notifies the runtime when an already-registered ticker resumes activity while idle.
    public void notifyTickerActive() {
        checkThread();
        if (phase == IDLE) onWorkPending();
    }

    /// Registers a one-shot writer callback executed in {@code IDLE} immediately before the next commit.
    public void runBeforeNextCommit(Runnable action) {
        checkThread();
        tickerRegistry.enqueueBeforeCommit(action);
        if (phase == IDLE) onWorkPending();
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
        if (tickerRegistry.hasBeforeCommit() || tickerRegistry.hasDeferred()) return true;
        if (pending != 0 || isStyleActive() || !after.isEmpty()) return true;
        return tickerRegistry.hasActive();
    }

    /// Registers work for phase eight. A hook registered there belongs to the next publication.
    @Override
    public void scheduleAfterCommit(Runnable action) {
        checkThread();
        after.addLast(bindCallback(Objects.requireNonNull(action)));
        if (phase == IDLE) onWorkPending();
    }

    /// Schedules low-priority writer work to yield to urgent work in the current frame and run next frame.
    @Override
    public void scheduleDeferred(Runnable action) {
        checkThread();
        tickerRegistry.addDeferred(bindCallback(Objects.requireNonNull(action, "action")));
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

    /// Returns work counts on the writer thread.
    public CommitMetrics lastCommitMetrics() {
        checkThread();
        return frames.lastMetrics;
    }

    /// Publishes once after every guarded phase succeeds.
    @SuppressWarnings("try")
    private void publish() {
        try (var guard = ReactiveContext.installGuard(this::checkWrite)) {
            enter(REACTIVE_PROPAGATION);
            tickerRegistry.advance(this, frameTime);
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
            if (size != null) {
                rebuiltHits = frames.projectAndStage(this, size, scale, background, compositionTimeNanos,
                        pending, isHitGeometryDirty(), engine, focus, accessKeys, drag, adorners, semantics);
            }
            enter(ATOMIC_PUBLISH);
            publishTree();
            frames.accept(frameTime, pending, lastStyleResolvedNodes(), size, engine, rebuiltHits, semantics);
            clearHitGeometryDirty();
            pending = 0;
            transitions.accept();
            resumeViewports();
        } finally {
            frames.clearStaged();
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
            snapshotter.notifyEffectiveViewports(frames.hits, this::visualPose);
            adorners.notifyHosts(frames.hits, this::visualPose);
            for (int i = 0; i < count; i++) after.removeFirst().run();
        });
    }

    /// Runs bounded follow-up commits for explicitly scheduled effects. Time never advances implicitly.
    @Override
    @SuppressWarnings("try")
    public @Nullable CommitSnapshot commitFrame(long frameTimeNanos) {
        requireIdle();
        workNotified = false;
        if (!hasPendingWork()) return null;
        boolean hasUrgent = tickerRegistry.hasBeforeCommit()
                || pending != 0 || isStyleActive() || !after.isEmpty() || tickerRegistry.hasActive();
        if (!hasUrgent && tickerRegistry.hasDeferred()) {
            tickerRegistry.promoteDeferredToBeforeCommit();
        }
        tickerRegistry.drainBeforeCommit();
        compositionTimeNanos = frameTimeNanos;
        frameTime = frameClock == null ? frameTimeNanos : frameClock.applyAsLong(frameTimeNanos);
        boolean completed = false;
        try {
            for (int cascade = 0; cascade < MAX_CASCADE; cascade++) {
                boolean hasCommitListeners = !commitListeners.isEmpty();
                long started = !hasCommitListeners ? 0 : System.nanoTime();
                int retained = after.size();
                try {
                    publish();
                } catch (RuntimeException | Error ex) {
                    try {
                        frames.projector.rejectProjection();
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
                        frames.failure = rejected.getCause();
                        completed = true;
                        return frames.snapshot;
                    }
                    throw ex;
                }
                postCommit();
                if (!commitListeners.isEmpty()) {
                    long elapsed = hasCommitListeners ? System.nanoTime() - started : 0L;
                    var snapshot = Objects.requireNonNull(frames.snapshot);
                    for (var listener : List.copyOf(commitListeners)) {
                        listener.accept(snapshot, elapsed);
                    }
                }
                if (after.isEmpty()) {
                    tickerRegistry.promoteDeferredToBeforeCommit();
                    completed = true;
                    return frames.snapshot;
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
                frames.clear();
                closeTree();
            }
        } finally {
            semantics.close();
            snapshotter.clear();
            acceleratorRouter.clear();
            accessKeys.deactivate();
            after.clear();
            commitListeners.clear();
            workPendingListeners.clear();
            workNotified = false;
            deadlineQueue.resetOnClose();
            visualPoseSupplier = null;
            frameClock = null;
            hooks.clear();
            tickerRegistry.clear();
            textLayoutEngine = null;
            phase = IDLE;
        }
    }

    /// Current logical frame clock, including any virtual clock adjustment.
    public long frameTimeNanos() { return frameTime; }

    /// Latest configured viewport, or null before configuration. This snapshot is not reactive.
    public @Nullable Size viewportSize() { return viewport; }
}
