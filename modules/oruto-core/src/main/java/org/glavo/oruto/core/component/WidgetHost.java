package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.CommitPhaseViolationException;
import org.glavo.oruto.core.CommitScheduler;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.LayoutPhaseHook;
import org.glavo.oruto.core.ProjectionPhaseHook;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutEngine;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.internal.PaintOrder;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.core.CommitPhase.*;

/// Tree ownership and reconciliation shared by the commit phases. Only UIRuntime can drive them.
@NotNullByDefault
public abstract sealed class WidgetHost implements CommitScheduler permits UIRuntime {
    /// Coordinates dirty queues, subtree paint flags, overlay stacking ranks, and hit-geometry invalidation.
    private final DirtyTracker dirtyTracker = new DirtyTracker();
    /// Coordinates style dirty queues, incremental inheritance, active transitions, and transactions.
    private final StyleResolutionPass stylePass = new StyleResolutionPass();
    /// Owns mount attachment, generation-safe disposal, effect/edit draining, and selector reconciliation.
    private final TreeReconciler reconciler = new TreeReconciler();

    /// The current reactive origin follows nested batches and scheduler callbacks on this writer.
    private static @Nullable AnimationTransaction activeTransaction() {
        return StyleResolutionPass.activeTransaction();
    }

    /// Finds the closest tagged mutation, applying all policy boundaries above it.
    final @Nullable AnimationTransaction effectiveTransaction(Widget node) {
        return stylePass.effectiveTransaction(node);
    }

    /// A new suppression boundary must also retire previously cached descendant transitions.
    final void animationPolicyChanged(Widget node) {
        dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.PAINT.mask());
        for (var child : node.children) animationPolicyChanged(child);
    }

    /// Owner thread for the lifetime of this runtime.
    private final Thread writer = Thread.currentThread();
    /// The shared parent allows mounted scopes to move independently of tree links.
    private final EffectScope lifetime = new EffectScope();
    /// Current logical root.
    private @Nullable Widget root;
    /// Pending root request, including explicit unmount.
    private @Nullable Widget requested;
    /// Origin of the pending root change, including an explicit initial entrance.
    private @Nullable AnimationTransaction rootTransaction;
    /// Whether a request is waiting for phase three.
    private boolean changing;
    /// Invalidates bindings that read their mounted environment.
    final IntSignal environmentRevision = Signal.ofInt(0);
    /// Environment for the next root.
    private Environment requestedEnvironment = Environment.empty();
    /// Lazily created root portal registry shared by shells without an enclosing {@code PortalScope}.
    private @Nullable PortalRegistry rootPortalRegistry;
    /// A newly staged root is reversible until publication.
    private @Nullable Widget previous;
    /// Distinguishes first mount from an unchanged tree.
    private boolean staged;
    /// A failed live root cannot be published again until explicitly replaced.
    private boolean blocked;
    /// Coordinates transactional replace() staging, rollback hooks, and ErrorBoundary recovery.
    private final MountTransactionCoordinator mountTx = new MountTransactionCoordinator();
    /// Coordinates budgeted virtualization realization, slot recycling, and MovableContent reparenting.
    private final VirtualSlotCoordinator virtualSlots = new VirtualSlotCoordinator();
    /// Mount currently registering work for phase eight.
    private @Nullable EffectScope callbackOwner;
    /// The only framework source permitted to update a retained keyed row.
    private @Nullable Object authorized;
    /// A component may only initialize sources born inside its own build.
    private boolean building;
    /// Current guarded phase.
    protected CommitPhase phase = IDLE;
    /// Union of pending domains, consumed only on successful publication.
    protected int pending;
    /// Timestamp visible to the active hooks.
    protected long frameTime;
    /// Unscaled origin shared with independent render-side tracks.
    protected long compositionTimeNanos;
    /// Active node in phase five.
    private @Nullable Widget measuring;
    /// Retains measurement caches for the active bindings.
    private final LayoutEngine engine = new LayoutEngine(this::measureNode, virtualSlots::enqueueContinuation, this::recoverMeasurement, this::markSubtreePaintDirty);
    /// Installed layout seam.
    private LayoutPhaseHook layout = (node, time) -> {};
    /// Whether a non-default layout hook is installed.
    protected boolean hasLayoutHook;
    /// Installed projection seam.
    private ProjectionPhaseHook projection = (node, time) -> {};
    /// Whether a non-default projection hook is installed.
    private boolean hasProjectionHook;

    /// Creates an empty tree on the current thread.
    protected WidgetHost() {}

    /// The sealed host is always driven by a UIRuntime.
    final UIRuntime runtime() {
        return (UIRuntime) this;
    }

    /// Rejects access from other threads and after shutdown.
    public final void checkThread() {
        if (Thread.currentThread() != writer || lifetime.isDisposed()) {
            throw new IllegalStateException("Inactive or foreign UI writer");
        }
    }

    /// Stops automatic retries of an exhausted root boundary.
    protected final boolean awaitingReplacement() {
        return blocked && !changing;
    }

    /// Tentative or retired mounts must never dispatch post-commit callbacks.
    protected final Runnable bindCallback(Runnable callback) {
        @Nullable EffectScope scope = callbackOwner;
        if (scope == null) return callback;
        return () -> {
            if (!scope.isDisposed()) callback.run();
        };
    }

    /// Current writer phase.
    @Override
    public final CommitPhase currentPhase() {
        checkThread();
        return phase;
    }

    /// Root currently visible to hooks.
    public final @Nullable Widget root() {
        checkThread();
        return root;
    }

    /// Mounts at the next structural reconciliation.
    public final void mount(WidgetSource source) {
        mount(source, Environment.empty());
    }

    /// Stages an unattached root without discarding a healthy tree during build.
    public final void mount(WidgetSource source, Environment environment) {
        checkExternalMutation();
        Widget widget = Objects.requireNonNull(source, "source").materialize();
        if (widget.parent != null || widget.mountScope != null) throw new IllegalStateException("Root already attached");
        requestedEnvironment = Objects.requireNonNull(environment);
        requested = widget;
        rootTransaction = activeTransaction();
        changing = true;
        markPending(DirtyDomain.STRUCTURE.mask());
    }

    /// Safely increments {@link #environmentRevision}, authorizing the write during structural reconciliation.
    private void bumpEnvironmentRevision() {
        if (phase == STRUCTURAL_RECONCILIATION) {
            @Nullable Object previous = authorized;
            authorized = environmentRevision;
            try {
                environmentRevision.inc();
            } finally {
                authorized = previous;
            }
        } else {
            environmentRevision.inc();
        }
    }

    /// Replaces host bindings without changing mount identities or local provider overrides.
    public final void updateEnvironment(Environment environment) {
        checkExternalMutation();
        requestedEnvironment = Objects.requireNonNull(environment);
        if (root != null) {
            refreshEnvironment(root, environment);
            bumpEnvironmentRevision();
        }
    }

    /// Publishes provider or container environment changes without reconciling the subtree.
    final void refreshEnvironment(Widget provider) {
        refreshEnvironment(provider, provider.environment);
        bumpEnvironmentRevision();
    }

    /// Returns the lazily initialized root portal registry for this host.
    final PortalRegistry rootPortalRegistry() {
        if (rootPortalRegistry == null) {
            rootPortalRegistry = new PortalRegistry(this);
        }
        return rootPortalRegistry;
    }

    /// Recomputes inherited snapshots in document order, respecting logical portal ownership.
    private void refreshEnvironment(Widget node, Environment environment) {
        node.environment = environment;
        dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
        if (!node.children.isEmpty()) {
            var inherited = node.childEnvironment();
            for (int ci = 0, count = node.children.size(); ci < count; ci++) {
                var child = node.children.get(ci);
                // Do not let a PortalTarget's local environment overwrite a projected subtree's logical context.
                if (child instanceof MovableContent mc && mc.logicalOwner() != null && mc.logicalOwner() != node) {
                    continue;
                }
                refreshEnvironment(child, inherited);
            }
        }
        if (node instanceof PortalWidget portal) {
            @Nullable MovableContent projected = portal.remoteProjectedCarrier();
            if (projected != null) {
                refreshEnvironment(projected, portal.childEnvironment());
            }
        }
    }

    /// Queues whole-tree disposal.
    public final void unmount() {
        checkExternalMutation();
        requested = null;
        rootTransaction = activeTransaction();
        changing = true;
        markPending(DirtyDomain.STRUCTURE.mask());
    }

    /// Called once per retiring binding, including rollback.
    public final void setUnmountHook(Consumer<Widget> hook) {
        checkExternalMutation();
        reconciler.setReleaseHook(hook);
    }

    /// Installs the phase-five callback.
    @Override
    public final void setLayoutHook(LayoutPhaseHook hook) {
        checkExternalMutation();
        layout = Objects.requireNonNull(hook);
        hasLayoutHook = true;
        if (root != null) markPending(DirtyDomain.LAYOUT.mask());
    }

    /// Installs the phase-six callback.
    @Override
    public final void setProjectionHook(ProjectionPhaseHook hook) {
        checkExternalMutation();
        projection = Objects.requireNonNull(hook);
        hasProjectionHook = true;
        if (root != null) markPending(DirtyDomain.PAINT.mask());
    }

    /// Layout diagnostics and bounded intrinsic query policy.
    public final LayoutEngine layoutEngine() {
        checkThread();
        return engine;
    }

    /// Restores the enclosing viewport capability after each nested measurement.
    private LayoutMetrics measureNode(Widget node, LayoutContext cx, BoxConstraints constraints) {
        checkThread();
        if (phase != LAYOUT_AND_SNAP) throw new CommitPhaseViolationException(phase, "Outside layout");
        @Nullable Widget parent = measuring;
        @Nullable EffectScope enclosing = callbackOwner;
        measuring = node;
        callbackOwner = node.mountScope;
        try {
            return node.measure(cx, constraints);
        } catch (RuntimeException failure) {
            if (!(node instanceof ErrorBoundary boundary)) throw failure;
            recoverMeasurement(boundary, failure);
            try {
                var child = boundary.children.getFirst();
                var metrics = cx.layout(child, constraints, cx.parentUsesBaseline());
                cx.place(child, 0, 0);
                return metrics;
            } catch (RuntimeException rejected) {
                recoverMeasurement(boundary, rejected);
                throw rejected;
            }
        } finally {
            measuring = parent;
            callbackOwner = enclosing;
        }
    }

    /// Restores the boundary once without repeating any healthy final measurements.
    private void recoverMeasurement(ErrorBoundary boundary, RuntimeException failure) {
        if (boundary.recovering) {
            replace(boundary, List.of());
            throw new RecoveryFailure(failure);
        }
        recover(boundary, failure);
    }

    /// Bindings may be registered only for the mount under construction.
    final void checkBinding(Widget widget) {
        checkThread();
        if (callbackOwner != widget.mountScope || !(phase == STRUCTURAL_RECONCILIATION || virtualSlots.isRealizing())) {
            throw new CommitPhaseViolationException(phase, "Registering a binding outside mount");
        }
    }

    /// Internal binding invalidation, including retained row updates before measurement.
    final void bindingChanged(Widget widget) {
        reconciler.markSelectorDirty(widget);
        dirty(widget, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
    }

    /// Internal paint-and-semantics invalidation without forcing layout re-measurement.
    final void paintChanged(Widget widget) {
        dirty(widget, DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// A bound model can change its painted value without changing its pseudo-state.
    final void modelChanged(Widget widget, boolean stateChanged) {
        dirty(widget, DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask()
                | (stateChanged ? DirtyDomain.STYLE.mask() : 0));
    }

    /// Whether a framework-owned reactive property slot is currently applying its update.
    private boolean applyingReactiveProp;
    /// Only input and post-commit callbacks may mutate mounted descriptions.
    protected final void checkExternalMutation() {
        checkThread();
        if (applyingReactiveProp && phase == REACTIVE_PROPAGATION) return;
        if (phase != IDLE && phase != EVENT_BATCH && phase != POST_COMMIT_EFFECTS) {
            throw new CommitPhaseViolationException(phase, "Mounted tree mutation");
        }
    }

    /// Executes a framework-owned reactive property setter during propagation.
    private static void applyReactivePropInternal(Widget node, Runnable action) {
        var host = node.host();
        host.checkThread();
        boolean prev = host.applyingReactiveProp;
        host.applyingReactiveProp = true;
        try {
            action.run();
        } finally {
            host.applyingReactiveProp = prev;
        }
    }

    /// Requests one logical update without manufacturing a widget mutation.
    public final void requestCommit(DirtyDomain domain) {
        checkExternalMutation();
        markPending(domain.mask());
    }

    /// Sets dirty bits and notifies the runtime once per idle-to-pending transition.
    protected final void markPending(int mask) {
        if (mask == 0) return;
        pending |= mask;
        if (phase == IDLE) onWorkPending();
    }

    /// Hook notified when pending work arrives while the writer is idle.
    protected void onWorkPending() {}

    /// Unbinds input before invalidating the generation or severing the route.
    protected abstract void retireInteraction(Widget node);

    /// Restores focus to a surviving ancestor under a guarded teardown.
    protected final void restoreAncestorFocus(Widget node, boolean visible) {
        node.restoreFocus(visible);
        dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Guard installed for phases two through seven.
    protected final void checkWrite(Object signal, boolean local) {
        if (phase == STRUCTURAL_RECONCILIATION) {
            if (signal == authorized) {
                authorized = null;
                return;
            }
            if (building && local) return;
        } else if (virtualSlots.isRealizing() && building && local) {
            return;
        }
        throw new CommitPhaseViolationException(phase, "Reactive mutation");
    }

    /// Enforces a fresh cutoff on every component build or lazy branch builder, including neighbors in one frame.
    @SuppressWarnings("try")
    final Widget initialize(Supplier<? extends Widget> build) {
        boolean previous = building;
        try (var guard = ReactiveContext.installGuard((signal, local) -> {
            if (!local) throw new CommitPhaseViolationException(phase, "Existing signal during build");
        })) {
            building = true;
            return Objects.requireNonNull(build.get());
        } finally {
            building = previous;
        }
    }

    /// Grants single-use permissions solely to the two private framework sources.
    final <T> void update(Signal<T> item, T value, IntSignal index, int position) {
        try {
            authorized = item;
            item.set(value);
            authorized = index;
            index.set(position);
        } finally {
            authorized = null;
        }
    }

    /// Public invalidations must not escape the current phase's permissions.
    final void invalidate(Widget node, DirtyDomain domain) {
        checkExternalMutation();
        dirty(node, domain.mask());
    }

    /// Framework scheduling preserves unrelated domains through recovery.
    private void dirty(Widget node, int mask) {
        if (mask == 0) return;
        stylePass.recordMutation(node, mask, ticking, phase);
        dirtyTracker.mark(node, mask, stylePass, engine);
        markPending(mask);
    }

    /// Invalidates the next input projection.
    final void markHitGeometryDirty() {
        dirtyTracker.hitGeometryDirty = true;
    }

    /// Whether input geometry must be rebuilt on the next projection.
    protected final boolean isHitGeometryDirty() {
        return dirtyTracker.hitGeometryDirty;
    }

    /// Marks input geometry clean after publishing a projection.
    protected final void clearHitGeometryDirty() {
        dirtyTracker.hitGeometryDirty = false;
    }

    /// Whether dormant style transitions still require a sample.
    protected final boolean isStyleActive() {
        return stylePass.styleActive;
    }

    /// Nodes considered in the most recent style resolution pass.
    protected final int lastStyleResolvedNodes() {
        return stylePass.lastStyleResolvedNodes;
    }

    /// Marks each affected ancestor once.
    protected final void markSubtreePaintDirty(Widget node) {
        dirtyTracker.markSubtreePaintDirty(node);
    }

    /// Keeps visual and input elevation in sync.
    private void syncOverlayRank(Widget node) {
        dirtyTracker.syncOverlayRank(node);
    }

    static {
        CoreInternalAccess.registerWidgetHost(WidgetHost::buildPaintOrderInternal);
        CoreInternalAccess.registerReactivePropApplier(WidgetHost::applyReactivePropInternal);
    }

    /// Captures elevation once per projection attempt after refreshing dirty ancestor chains.
    private PaintOrder buildPaintOrderInternal() {
        return dirtyTracker.buildPaintOrder(root);
    }

    /// A tracked selector requests a top-down reconciliation.
    final void structure(Widget node) {
        reconciler.markSelectorDirty(node);
        dirty(node, DirtyDomain.STRUCTURE.mask());
    }

    /// Buffers explicit structural edits until phase three.
    final void queue(Widget node, Runnable edit) {
        checkExternalMutation();
        reconciler.enqueueEdit(node, edit, activeTransaction());
        dirty(node, DirtyDomain.STRUCTURE.mask());
    }

    /// Checks all children before changing any retained links.
    static void validate(Widget parent, List<Widget> next) {
        MountTransactionCoordinator.validate(parent, next);
    }

    /// Reports whether {@code widget} or any ancestor is currently retiring inside an active {@link #replace}.
    final boolean isRetiring(Widget widget) {
        return mountTx.isRetiring(widget);
    }

    /// Registers a rollback hook executed in reverse order if the enclosing {@link #replace} fails during attach.
    final void onReplaceRollback(Runnable action) {
        mountTx.onReplaceRollback(action);
    }

    /// Stages new children first. A failed builder leaves existing rows untouched.
    final void replace(Widget parent, @Unmodifiable List<Widget> next) {
        mountTx.replace(this, parent, next);
    }

    /// Transfers a live branch without changing its mount scope or retained environment.
    final void move(MovableContent node, ContainerWidget destination) {
        virtualSlots.move(this, node, destination);
    }

    /// Removes and disposes a remotely projected portal carrier when its logical owner unmounts.
    final void disposePortalCarrier(ContainerWidget hostContainer, MovableContent carrier) {
        var next = new ArrayList<Widget>(hostContainer.children.size());
        for (int i = 0, count = hostContainer.children.size(); i < count; i++) {
            var child = hostContainer.children.get(i);
            if (child != carrier) next.add(child);
        }
        hostContainer.children = next.isEmpty() ? List.of() : List.copyOf(next);
        carrier.parent = null;
        markHitGeometryDirty();
        dirty(hostContainer, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        if (hostContainer instanceof PortalTargetWidget target) {
            target.onProjectedChanged();
        }
        @Nullable Throwable error = dispose(carrier, null);
        rethrow(error);
    }

    /// Parks a live projected carrier back into its logical portal owner without disposing it.
    final void parkPortalCarrier(ContainerWidget fromTarget, PortalWidget logicalOwner, MovableContent carrier) {
        var remaining = new ArrayList<Widget>(fromTarget.children.size());
        for (int i = 0, count = fromTarget.children.size(); i < count; i++) {
            var child = fromTarget.children.get(i);
            if (child != carrier) remaining.add(child);
        }
        fromTarget.children = remaining.isEmpty() ? List.of() : List.copyOf(remaining);

        var ownerChildren = new ArrayList<Widget>(logicalOwner.children.size() + 1);
        ownerChildren.addAll(logicalOwner.children);
        if (!ownerChildren.contains(carrier)) {
            ownerChildren.add(carrier);
        }
        logicalOwner.children = List.copyOf(ownerChildren);
        carrier.parent = logicalOwner;
        updateSubtreeDepth(carrier, logicalOwner.depth + 1);
        markHitGeometryDirty();
        dirty(fromTarget, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        dirty(logicalOwner, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Replaces a container's child ordering after validating that the exact same node identities are retained.
    final void reorderContainerChildren(ContainerWidget container, @Unmodifiable List<Widget> reordered) {
        if (reordered.size() != container.children.size()) {
            throw new IllegalArgumentException("Reorder must preserve exact child count");
        }
        var existing = new IdentityHashMap<Widget, Boolean>(Math.max(4, container.children.size() * 2));
        for (int i = 0, count = container.children.size(); i < count; i++) {
            existing.put(container.children.get(i), Boolean.TRUE);
        }
        for (int i = 0, count = reordered.size(); i < count; i++) {
            if (existing.remove(reordered.get(i)) == null) {
                throw new IllegalArgumentException("Reorder must retain exact child identities");
            }
        }
        if (!existing.isEmpty()) {
            throw new IllegalArgumentException("Reorder must retain exact child identities");
        }
        container.children = reordered;
        markHitGeometryDirty();
        dirty(container, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
    }

    /// Restores parent-first depth values across a parked subtree.
    private static void updateSubtreeDepth(Widget node, int depth) {
        node.depth = depth;
        for (int i = 0, count = node.children.size(); i < count; i++) {
            updateSubtreeDepth(node.children.get(i), depth + 1);
        }
    }

    /// Package-private bridge forwarding internal dirty marking to collaborators.
    void markDirtyInternal(Widget node, int mask) {
        dirty(node, mask);
    }

    /// Package-private bridge forwarding attach to {@link MountTransactionCoordinator}.
    void attachNode(Widget node, Environment env) {
        attach(node, env);
    }

    /// Package-private bridge forwarding dispose to {@link MountTransactionCoordinator}.
    @Nullable Throwable disposeNode(Widget node, @Nullable Throwable error) {
        return dispose(node, error);
    }

    /// Package-private bridge forwarding {@link #visit} to collaborators.
    void visitNode(Widget node) {
        visit(node);
    }

    /// Package-private bridge capturing move transitions for {@link VirtualSlotCoordinator}.
    void captureMove(MovableContent node) {
        onBeforeMove(node, stylePass.transitionCause(node, activeTransaction()));
    }

    /// Package-private accessor for the current callback scope owner.
    @Nullable EffectScope callbackOwner() {
        return callbackOwner;
    }

    /// Package-private mutator for the current callback scope owner.
    void setCallbackOwner(@Nullable EffectScope scope) {
        callbackOwner = scope;
    }

    /// Package-private helper flagging an exhausted root boundary.
    void markRootBlocked() {
        blocked = true;
    }

    /// Package-private bridge exposing error aggregation to collaborators.
    static Throwable combineErrors(@Nullable Throwable first, Throwable next) {
        return combine(first, next);
    }

    /// Package-private bridge exposing unchecked rethrow to collaborators.
    static void rethrowUnchecked(@Nullable Throwable failure) {
        rethrow(failure);
    }

    /// Hook for runtime-level bookkeeping immediately after a widget mount commits.
    protected void onWidgetMounted(Widget node) {}

    /// Binds a node with a tentative lifetime and rolls back descendants before propagating an error.
    private void attach(Widget node, Environment env) {
        reconciler.attach(this, lifetime, stylePass, node, env, f -> recover(f.boundary(), f.failure()));
    }

    /// Aggregates teardown errors while ensuring every lifetime is retired.
    private static Throwable combine(@Nullable Throwable first, Throwable next) {
        return TreeReconciler.combine(first, next);
    }

    /// Restores the original unchecked failure after cleanup.
    private static void rethrow(@Nullable Throwable failure) {
        TreeReconciler.rethrow(failure);
    }

    /// Captures projected content before disposal removes its retained fragment.
    protected abstract void onBeforeUnmount(Widget node, @Nullable AnimationTransaction transaction);

    /// Captures the source coordinates of a state-preserving transfer.
    protected abstract void onBeforeMove(MovableContent node, @Nullable AnimationTransaction transaction);

    /// Synchronizes active/hibernated lifecycle state for descendants of {@code container}.
    final void syncSubtreeActivity(Widget container) {
        checkThread();
        if (!container.isMounted()) return;
        if (!container.childSubtreeActive()) {
            var fm = runtime().focusManager();
            var cur = fm.currentFocus();
            if (cur != null && cur.widget() != container && fm.isAncestorOrSelfFocused(container)) {
                fm.retireFocus();
            }
            @Nullable Throwable error = null;
            for (int ci = container.children.size() - 1; ci >= 0; ci--) {
                error = hibernateNode(container.children.get(ci), error);
            }
            markHitGeometryDirty();
            markDirtyInternal(container, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
            rethrow(error);
        } else {
            @Nullable Throwable error = null;
            for (int ci = 0, count = container.children.size(); ci < count; ci++) {
                error = activateNode(container.children.get(ci), error);
            }
            markHitGeometryDirty();
            markDirtyInternal(container,
                    DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
            if (runtime().activeTickers() > 0) {
                runtime().notifyTickerActive();
            }
            rethrow(error);
        }
    }

    /// Synchronizes a moved node and its descendants with the enclosing parent's activity state.
    final void syncNodeActivity(Widget node) {
        checkThread();
        if (!node.isMounted()) return;
        boolean shouldBeActive = node.parent == null || node.parent.childSubtreeActive();
        if (shouldBeActive && !node.subtreeActive) {
            @Nullable Throwable error = activateNode(node, null);
            markHitGeometryDirty();
            markDirtyInternal(node,
                    DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
            if (runtime().activeTickers() > 0) {
                runtime().notifyTickerActive();
            }
            rethrow(error);
        } else if (!shouldBeActive && node.subtreeActive) {
            var fm = runtime().focusManager();
            if (fm.isAncestorOrSelfFocused(node)) {
                fm.retireFocus();
            }
            @Nullable Throwable error = hibernateNode(node, null);
            markHitGeometryDirty();
            markDirtyInternal(node, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
            rethrow(error);
        }
    }

    /// Hibernates {@code node} bottom-up, closing active scopes and pausing mount scopes.
    private @Nullable Throwable hibernateNode(Widget node, @Nullable Throwable error) {
        if (!node.isMounted() || !node.subtreeActive) return error;
        for (int ci = node.children.size() - 1; ci >= 0; ci--) {
            error = hibernateNode(node.children.get(ci), error);
        }
        @Nullable EffectScope enclosing = callbackOwner;
        callbackOwner = node.mountScope;
        try {
            error = TreeReconciler.deactivateScope(node, error);
            try {
                retireInteraction(node);
            } catch (RuntimeException | Error failure) {
                error = combine(error, failure);
            }
            node.clearTransientInteraction();
            node.subtreeActive = false;
            if (node.mountScope != null && !node.mountScope.isDisposed()) {
                node.mountScope.setPaused(true);
            }
        } finally {
            callbackOwner = enclosing;
        }
        return error;
    }

    /// Reactivates {@code node} top-down while stopping at any nested hidden activity boundary.
    private @Nullable Throwable activateNode(Widget node, @Nullable Throwable error) {
        if (!node.isMounted()) return error;
        if (!node.subtreeActive) {
            node.subtreeActive = true;
            @Nullable EffectScope enclosing = callbackOwner;
            callbackOwner = node.mountScope;
            try {
                if (node.mountScope != null && !node.mountScope.isDisposed()) {
                    node.mountScope.setPaused(false);
                    var active = node.mountScope.childScope();
                    node.activeScope = active;
                    node.invokeActivateHooks(active);
                }
                onWidgetMounted(node);
            } catch (RuntimeException | Error failure) {
                error = combine(error, failure);
            } finally {
                callbackOwner = enclosing;
            }
        }
        if (node.childSubtreeActive()) {
            for (int ci = 0, count = node.children.size(); ci < count; ci++) {
                error = activateNode(node.children.get(ci), error);
            }
        }
        return error;
    }

    /// Invalidates the generation before any unmount callbacks are allowed to run.
    private @Nullable Throwable dispose(Widget node, @Nullable Throwable error) {
        return reconciler.dispose(this, stylePass, dirtyTracker, node, error);
    }

    /// A failed final fallback aborts publication without overwriting the last good snapshot.
    @NotNullByDefault
    protected static final class RecoveryFailure extends RuntimeException {
        /// Keeps the fallback failure available to the runtime.
        RecoveryFailure(Throwable failure) {
            super(failure);
        }
    }

    /// Only the failed branch is replaced. Catch up the new subtree through the interrupted phase.
    private void recover(ErrorBoundary boundary, RuntimeException failure) {
        mountTx.recover(this, engine, boundary, failure);
    }

    /// Resolves the nearest eligible ancestor without retrying an already failed fallback.
    protected final void handle(Widget node, RuntimeException failure) {
        mountTx.handle(this, engine, virtualSlots.realizingRoot(), staged, node, failure);
    }

    /// True only inside an active ticker callback.
    private boolean ticking;

    /// A ticker may invalidate only nodes within its mounted subtree.
    private boolean ownedByActiveTicker(Widget node) {
        for (@Nullable Widget current = node; current != null; current = current.parent()) {
            if (current.mountScope == callbackOwner) return true;
        }
        return false;
    }

    /// Allows a ticker to update its subtree's geometry in the current frame.
    protected final void invalidateFromTicker(Widget node, DirtyDomain domain) {
        checkThread();
        if (phase != REACTIVE_PROPAGATION || !ticking || !node.isMounted() || !ownedByActiveTicker(node)
                || domain != DirtyDomain.PAINT && domain != DirtyDomain.LAYOUT) {
            throw new CommitPhaseViolationException(phase, "Invalid ticker owner or domain");
        }
        dirty(node, domain.mask());
    }

    /// Associates runtime activity with an owning subtree where possible.
    protected final void tick(EffectScope scope, Runnable action) {
        @Nullable Widget owner = reconciler.owner(scope);
        if (owner == null) {
            action.run();
            return;
        }
        run(owner, action, true);
    }

    /// Runs a mounted action with ancestor fault isolation.
    void runMountAction(Widget node, Runnable action) {
        run(node, action, false);
    }

    /// Confines ticker permissions to the callback, excluding any error recovery.
    private void run(Widget node, Runnable action, boolean ticker) {
        @Nullable EffectScope enclosing = callbackOwner;
        boolean previous = ticking;
        callbackOwner = node.mountScope;
        try {
            ticking = ticker;
            try {
                action.run();
            } finally {
                ticking = previous;
            }
        } catch (RuntimeException failure) {
            handle(node, failure);
        } finally {
            callbackOwner = enclosing;
        }
    }

    /// A staged replacement leaves the previous root mounted until publication.
    boolean isActiveMount(Widget node) {
        if (!node.isMounted()) return false;
        if (staged && previous != null) {
            while (node.parent != null) node = node.parent;
            return node == root;
        }
        return true;
    }

    /// Settles invalidated component subscriptions.
    protected final void propagate() {
        reconciler.propagate(this);
    }

    /// Reconciles invalidated selectors after pending edits.
    protected final void reconcileTree() {
        if (changing) {
            changing = false;
            if (requested != null && (requested.parent != null || requested.mountScope != null)) {
                requested = null;
                throw new IllegalStateException("Pending root has already been attached");
            }
            stylePass.previousStyleActive = stylePass.styleActive;
            if (root != null) reconciler.captureRoot(this, stylePass, rootTransaction, root);
            previous = root;
            resetTracking();
            engine.invalidateAll();
            root = requested;
            requested = null;
            staged = true;
            @Nullable var tx = rootTransaction;
            rootTransaction = null;
            if (root != null) {
                var nextRoot = root;
                if (tx == null) attach(nextRoot, requestedEnvironment);
                else ReactiveContext.withMutationCause(tx, () -> attach(nextRoot, requestedEnvironment));
            }
        }
        reconciler.reconcilePending(this, stylePass, dirtyTracker);
    }

    /// Resolves pending declarations and samples only active transitions.
    protected final void resolveDirtyStyles() {
        stylePass.resolveDirty(this, dirtyTracker);
    }

    /// Runs optional host hooks in document order.
    protected final void walk() {
        if (root == null) return;
        if (phase == LAYOUT_AND_SNAP && !hasLayoutHook) return;
        if (phase == SCENE_PROJECTION && !hasProjectionHook) return;
        visit(root);
    }

    /// Visits a single node and skips descendants of a retired binding.
    private void visit(Widget node) {
        if (!node.isMounted()) return;
        @Nullable EffectScope enclosing = callbackOwner;
        callbackOwner = node.mountScope;
        try {
            switch (phase) {
                case STYLE_RESOLUTION -> stylePass.resolve(this, dirtyTracker, node);
                case LAYOUT_AND_SNAP -> {
                    measuring = node;
                    try {
                        layout.layout(node, frameTime);
                    } finally {
                        measuring = null;
                    }
                }
                case SCENE_PROJECTION -> projection.project(node, frameTime);
                default -> throw new IllegalStateException("Unexpected tree phase");
            }
        } catch (RuntimeException failure) {
            handle(node, failure);
            return;
        } finally {
            callbackOwner = enclosing;
        }
        for (int ci = 0; ci < node.children.size(); ci++) visit(node.children.get(ci));
    }

    /// Allows a layout hook to realize only its own unmeasured direct slots.
    public final void withVirtualization(ContainerWidget viewport, Consumer<VirtualizationScope> operation) {
        virtualSlots.withVirtualization(this, engine, measuring, viewport, operation);
    }

    /// Permits an already mounted slot to be rebound only by its own active viewport.
    final void recycleSlot(EffectScope owner, Widget row) {
        virtualSlots.recycleSlot(measuring, owner, row, this);
    }

    /// Styles new slots before their first measurement, without revisiting measured siblings.
    final void realize(ContainerWidget viewport, @Unmodifiable List<Widget> slots) {
        virtualSlots.realize(this, viewport, slots);
    }

    /// Drops queues belonging to a discarded tree or attempt.
    private void resetTracking() {
        dirtyTracker.reset();
        stylePass.reset();
        reconciler.clearScratch();
    }

    /// Finalizes the new root without invoking any user callbacks during publication.
    protected final void publishTree() {
        if (staged) blocked = false;
        staged = false;
        dirtyTracker.publish();
        stylePass.publish();
    }

    /// Schedules only the requesting viewport, without dirtying its ancestors.
    protected final void resumeViewports() {
        virtualSlots.resume(this);
    }

    /// Restores the original tree before disposing an unpublished candidate.
    protected final void rollbackTree(boolean exhausted) {
        stylePass.clearTransactions();
        if (!staged && exhausted) blocked = true;
        virtualSlots.clearContinuations();
        resetTracking();
        engine.invalidateAll();
        if (!staged) {
            if (root != null) dirtyTracker.restore(root, stylePass);
            return;
        }
        @Nullable Widget rejected = root;
        root = previous;
        previous = rejected;
        staged = false;
        stylePass.styleActive = stylePass.previousStyleActive;
        if (root != null) dirtyTracker.restore(root, stylePass);
        pending = root == null ? 0 : DirtyTracker.outstanding(root);
        retirePrevious();
    }

    /// Releases the superseded binding exactly once, even if a cleanup throws.
    protected final void retirePrevious() {
        @Nullable Widget retired = previous;
        previous = null;
        if (retired == null) return;
        @Nullable Throwable error = dispose(retired, null);
        retired.host = null;
        rethrow(error);
    }

    /// Retires the tree and all pending jobs on shutdown.
    protected final void closeTree() {
        @Nullable Throwable error = null;
        if (root != null) {
            error = dispose(root, null);
            root.host = null;
            root = null;
        }
        stylePass.clearTransactions();
        reconciler.clearAll();
        resetTracking();
        engine.invalidateAll();
        requested = null;
        lifetime.close();
        rethrow(error);
    }
}
