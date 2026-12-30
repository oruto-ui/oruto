package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.animation.TransactionPolicy;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.CommitPhaseViolationException;
import org.glavo.oruto.core.CommitScheduler;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.LayoutPhaseHook;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.ProjectionPhaseHook;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutEngine;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.AxisScrollPosition;
import org.glavo.oruto.core.scroll.ScrollableViewport;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.internal.CompositionAttachment;
import org.glavo.oruto.core.internal.CoreInternalAccess;
import org.glavo.oruto.core.internal.PaintOrder;
import org.glavo.oruto.core.input.HitTestPolicy;
import java.util.Comparator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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
    /// Work captured for a particular mount, never for a later reuse of the same node.
    @NotNullByDefault
    private record Job(Widget widget, MountId id, Runnable action, @Nullable AnimationTransaction transaction) {}

    /// Origins of tree mutations awaiting publication. Null shadows an unrelated ancestor mutation.
    private final Map<Widget, @Nullable AnimationTransaction> commitTransactions = new IdentityHashMap<>();

    /// The current reactive origin follows nested batches and scheduler callbacks on this writer.
    private static @Nullable AnimationTransaction activeTransaction() {
        return ReactiveContext.mutationCause() instanceof AnimationTransaction tx ? tx : null;
    }

    /// An ancestor may suppress implicit motion even when a descendant owns the changed binding.
    private static TransactionPolicy effectivePolicy(Widget node) {
        var result = TransactionPolicy.INHERIT;
        for (@Nullable Widget current = node; current != null; current = current.parent) {
            var policy = current.transactionPolicy();
            if (policy == TransactionPolicy.DISABLE_ALL) return policy;
            if (policy == TransactionPolicy.IGNORE_IMPLICIT) result = policy;
        }
        return result;
    }

    /// Finds the closest tagged mutation, applying all policy boundaries above it.
    final @Nullable AnimationTransaction effectiveTransaction(Widget node) {
        return transactionFor(node, effectivePolicy(node));
    }

    /// Suppression crosses an implicit-motion boundary while transition specifications do not.
    private @Nullable AnimationTransaction transactionFor(Widget node, TransactionPolicy policy) {
        if (policy == TransactionPolicy.DISABLE_ALL) return AnimationTransaction.DISABLED;
        if (commitTransactions.isEmpty()) return null;
        for (@Nullable Widget current = node; current != null; current = current.parent) {
            if (!commitTransactions.containsKey(current)) continue;
            @Nullable var tx = commitTransactions.get(current);
            return tx == null || tx.disablesAnimation() || policy == TransactionPolicy.INHERIT ? tx : null;
        }
        return null;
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
    /// Invalidated leaf jobs and deferred tree mutations.
    private final ArrayDeque<Job> effects = new ArrayDeque<>(), edits = new ArrayDeque<>();
    /// Node to subscription ownership for phase-two failures.
    private final Map<EffectScope, Widget> owners = new IdentityHashMap<>();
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
    /// A newly staged root is reversible until publication.
    private @Nullable Widget previous;
    /// Distinguishes first mount from an unchanged tree.
    private boolean staged;
    /// Restored if staging a new root fails.
    private boolean previousStyleActive;
    /// A failed live root cannot be published again until explicitly replaced.
    private boolean blocked;
    /// Reference counts of subtrees currently being retired by active replace() calls.
    private final Map<Widget, Integer> retiringCounts = new IdentityHashMap<>();
    /// Stack of rollback callback lists for nested replace() transactions.
    private final ArrayDeque<List<Runnable>> replaceRollbacks = new ArrayDeque<>();
    /// Mount currently registering work for phase eight.
    private @Nullable EffectScope callbackOwner;
    /// The only framework source permitted to update a retained keyed row.
    private @Nullable Object authorized;
    /// A component may only initialize sources born inside its own build.
    private boolean building;
    /// Whether dormant style transitions still require a sample.
    protected boolean styleActive;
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
    /// Prevents nested viewport capabilities.
    private boolean realizing;
    /// Active viewport whose newly realized style failures may not escape to outer boundaries.
    private @Nullable Widget realizingRoot;
    /// Continuations from budgeted viewports are activated only after clearing this frame.
    private final List<Widget> continuations = new ArrayList<>();
    /// Retains measurement caches for the active bindings.
    private final LayoutEngine engine = new LayoutEngine(this::measureNode, continuations::add, this::recoverMeasurement, this::markSubtreePaintDirty);
    /// Installed layout seam.
    private LayoutPhaseHook layout = (node, time) -> {};
    /// Whether a non-default layout hook is installed.
    protected boolean hasLayoutHook;
    /// Installed projection seam.
    private ProjectionPhaseHook projection = (node, time) -> {};
    /// Whether a non-default projection hook is installed.
    private boolean hasProjectionHook;
    /// Host cleanup, for example releasing focus and pointer capture.
    private Consumer<Widget> release = node -> {};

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

    /// Replaces host bindings without changing mount identities or local provider overrides.
    public final void updateEnvironment(Environment environment) {
        checkExternalMutation();
        requestedEnvironment = Objects.requireNonNull(environment);
        if (root != null) {
            refreshEnvironment(root, environment);
            environmentRevision.inc();
        }
    }

    /// Publishes provider or container environment changes without reconciling the subtree.
    final void refreshEnvironment(Widget provider) {
        refreshEnvironment(provider, provider.environment);
        environmentRevision.inc();
    }

    /// Recomputes inherited snapshots in document order.
    private void refreshEnvironment(Widget node, Environment environment) {
        node.environment = environment;
        dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
        if (!node.children.isEmpty()) {
            var inherited = node.childEnvironment();
            for (int ci = 0, count = node.children.size(); ci < count; ci++) refreshEnvironment(node.children.get(ci), inherited);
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
        release = Objects.requireNonNull(hook);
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
        if (callbackOwner != widget.mountScope || !(phase == STRUCTURAL_RECONCILIATION || realizing)) {
            throw new CommitPhaseViolationException(phase, "Registering a binding outside mount");
        }
    }

    /// Internal binding invalidation, including retained row updates before measurement.
    final void bindingChanged(Widget widget) {
        selectors.put(widget, true);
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
        } else if (realizing && building && local) {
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
        // Scheduling alone is tentative. The eventual effect can still coalesce further writes.
        if (!ticking && phase != STYLE_RESOLUTION && phase != LAYOUT_AND_SNAP && mask != DirtyDomain.REACTIVE.mask()) {
            @Nullable var tx = activeTransaction();
            int mutations = DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask();
            if (tx != null || phase != STRUCTURAL_RECONCILIATION && (mask & mutations) != 0) {
                commitTransactions.put(node, tx);
            }
        }
        if (node.isViewportClipBoundary()
                || node instanceof org.glavo.oruto.core.control.Control<?, ?> control && control.hasDynamicHitGeometry()) {
            hitGeometryDirty = true;
        }
        if (!node.queuedDirty) {
            node.queuedDirty = true;
            dirtyNodes.add(node);
        }
        if ((mask & DirtyDomain.STYLE.mask()) != 0 && !node.queuedStyle) {
            node.queuedStyle = true;
            dirtyStyleNodes.add(node);
        }
        if ((mask & (DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask())) != 0) engine.markNeedsLayout(node);
        if ((mask & (DirtyDomain.PAINT.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.STRUCTURE.mask())) != 0) {
            markSubtreePaintDirty(node);
        }
        syncOverlayRank(node);
        node.dirtyMask |= mask;
        markPending(mask);
    }

    /// Mounts with pending domain bits.
    private final ArrayList<Widget> dirtyNodes = new ArrayList<>();
    /// Paths requiring projection.
    private final ArrayList<Widget> paintDirtyNodes = new ArrayList<>();
    /// Mounts awaiting style resolution.
    private final ArrayList<Widget> dirtyStyleNodes = new ArrayList<>();
    /// Active style transitions.
    private final Map<Widget, Boolean> animatingStyleNodes = new IdentityHashMap<>();
    /// Elevated branches, excluding ordinary content.
    private final Map<Widget, Integer> rankedOverlayNodes = new IdentityHashMap<>();
    /// Parent-first work shared between phases.
    private final ArrayList<Widget> workScratch = new ArrayList<>();
    /// Distinguishes overlapping style invalidations.
    private long stylePass;
    /// Nodes considered in this style phase.
    protected int lastStyleResolvedNodes;

    /// Invalidates the next input projection.
    final void markHitGeometryDirty() {
        hitGeometryDirty = true;
    }

    /// Marks each affected ancestor once.
    protected final void markSubtreePaintDirty(Widget node) {
        for (@Nullable Widget w = node; w != null && !w.subtreePaintDirty; w = w.parent) {
            w.subtreePaintDirty = true;
            paintDirtyNodes.add(w);
        }
    }

    /// Computes the direct overlay stacking rank for a widget (`0` normal, `1` overlay, `2` high overlay, `3` modal).
    private static int ownOverlayRank(Widget node) {
        if (node.hitTestPolicy() == HitTestPolicy.MODAL_BARRIER) return 3;
        if (!node.isOverlay()) return 0;
        return node.overlayPriority() > 0 ? 2 : 1;
    }

    /// Keeps visual and input elevation in sync.
    private void syncOverlayRank(Widget node) {
        if (!node.isMounted()) {
            if (rankedOverlayNodes.remove(node) != null) hitGeometryDirty = true;
            return;
        }
        boolean overlay = node.isOverlay();
        int rank = ownOverlayRank(node);
        if (rank == rankedOverlayNodes.getOrDefault(node, 0) && node.overlay == overlay) return;
        node.overlay = overlay;
        if (rank == 0) rankedOverlayNodes.remove(node);
        else rankedOverlayNodes.put(node, rank);
        hitGeometryDirty = true;
        markSubtreePaintDirty(node);
    }

    static {
        CoreInternalAccess.registerWidgetHost(WidgetHost::buildPaintOrderInternal);
        CoreInternalAccess.registerReactivePropApplier(WidgetHost::applyReactivePropInternal);
    }

    /// Captures elevation once per projection attempt after refreshing dirty ancestor chains.
    private PaintOrder buildPaintOrderInternal() {
        for (int i = 0; i < paintDirtyNodes.size(); i++) {
            syncOverlayRank(paintDirtyNodes.get(i));
        }
        return root == null ? PaintOrder.EMPTY : PaintOrder.fromRanked(root, rankedOverlayNodes);
    }

    /// Only dirty selectors need to be reconciled, even on the first traversal.
    private final Map<Widget, Boolean> selectors = new IdentityHashMap<>();

    /// A tracked selector requests a top-down reconciliation.
    final void structure(Widget node) {
        selectors.put(node, true);
        dirty(node, DirtyDomain.STRUCTURE.mask());
    }

    /// Buffers explicit structural edits until phase three.
    final void queue(Widget node, Runnable edit) {
        checkExternalMutation();
        edits.add(new Job(node, node.mountId, edit, activeTransaction()));
        dirty(node, DirtyDomain.STRUCTURE.mask());
    }

    /// Checks all children before changing any retained links.
    static void validate(Widget parent, List<Widget> next) {
        var seen = new IdentityHashMap<Widget, Boolean>();
        for (var child : next) {
            if (child.parent != null && child.parent != parent || child.mountScope != null && child.parent == null
                    || seen.put(child, true) != null) throw new IllegalArgumentException("Child already attached");
            for (@Nullable Widget p = parent; p != null; p = p.parent) {
                if (p == child) throw new IllegalArgumentException("Tree cycle");
            }
        }
    }

    /// Reports whether {@code widget} or any ancestor is currently retiring inside an active {@link #replace}.
    final boolean isRetiring(Widget widget) {
        if (retiringCounts.isEmpty()) return false;
        for (@Nullable Widget current = widget; current != null; current = current.parent) {
            if (retiringCounts.containsKey(current)) return true;
        }
        return false;
    }

    /// Registers a rollback hook executed in reverse order if the enclosing {@link #replace} fails during attach.
    final void onReplaceRollback(Runnable action) {
        Objects.requireNonNull(action, "action");
        @Nullable List<Runnable> top = replaceRollbacks.peek();
        if (top != null) top.add(action);
    }

    /// Stages new children first. A failed builder leaves existing rows untouched.
    final void replace(Widget parent, @Unmodifiable List<Widget> next) {
        validate(parent, next);
        var keep = new IdentityHashMap<Widget, Boolean>();
        for (var child : next) keep.put(child, true);
        var retiring = new ArrayList<Widget>();
        for (var old : parent.children) {
            if (!keep.containsKey(old)) {
                retiring.add(old);
                retiringCounts.merge(old, 1, Integer::sum);
            }
        }
        var rollbacks = new ArrayList<Runnable>();
        replaceRollbacks.push(rollbacks);
        var additions = new ArrayList<Widget>();
        try {
            for (var child : next) {
                if (child.mountScope == null) {
                    child.parent = parent;
                    additions.add(child);
                    attach(child, parent.childEnvironment());
                }
            }
        } catch (RuntimeException | Error failure) {
            // Restore controller handoffs before disposing newly staged children.
            for (int i = rollbacks.size() - 1; i >= 0; i--) {
                try {
                    rollbacks.get(i).run();
                } catch (RuntimeException | Error rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
            }
            for (var child : additions) {
                dispose(child, failure);
                child.parent = null;
            }
            throw failure;
        } finally {
            replaceRollbacks.pop();
            for (var old : retiring) {
                @Nullable Integer count = retiringCounts.get(old);
                if (count != null) {
                    if (count <= 1) retiringCounts.remove(old);
                    else retiringCounts.put(old, count - 1);
                }
            }
        }
        @Nullable Throwable error = null;
        for (var old : parent.children) {
            if (!keep.containsKey(old)) {
                error = dispose(old, error);
                old.parent = null;
            }
        }
        parent.children = next;
        dirty(parent, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        rethrow(error);
    }

    /// Transfers a live branch without changing its mount scope or retained environment.
    final void move(MovableContent node, ContainerWidget destination) {
        if (!(node.parent instanceof ContainerWidget from) || !destination.isMounted() || destination.host() != this) {
            throw new IllegalArgumentException("Move requires two live containers in the same runtime");
        }
        if (from == destination) return;
        if (destination instanceof org.glavo.oruto.core.widgets.BoxWidget && !destination.children.isEmpty()) {
            throw new IllegalArgumentException("A box accepts only one child");
        }
        if (destination instanceof org.glavo.oruto.core.widgets.ScrollViewWidget && !destination.children.isEmpty()) {
            throw new IllegalArgumentException("Only one scroll child is supported");
        }
        if (destination.isViewportClipBoundary() && !(destination instanceof org.glavo.oruto.core.widgets.ScrollViewWidget)) {
            throw new IllegalArgumentException("Cannot move content into a virtualized viewport");
        }
        for (@Nullable Widget p = destination; p != null; p = p.parent) {
            if (p == node) throw new IllegalArgumentException("Tree cycle");
        }
        onBeforeMove(node, transitionCause(node, activeTransaction()));
        var old = new ArrayList<>(from.children);
        var next = new ArrayList<>(destination.children);
        old.removeIf(w -> w == node);
        next.add(node);
        from.children = List.copyOf(old);
        destination.children = List.copyOf(next);
        node.parent = destination;
        updateDepth(node, destination.depth + 1);
        hitGeometryDirty = true;
        dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
        dirty(from, DirtyDomain.LAYOUT.mask());
        dirty(destination, DirtyDomain.LAYOUT.mask());
    }

    /// Restores parent-first ordering after reparenting.
    private static void updateDepth(Widget node, int depth) {
        node.depth = depth;
        for (var child : node.children) updateDepth(child, depth + 1);
    }

    /// Hook for runtime-level bookkeeping immediately after a widget mount commits.
    protected void onWidgetMounted(Widget node) {}

    /// Binds a node with a tentative lifetime and rolls back descendants before propagating an error.
    private void attach(Widget node, Environment env) {
        node.host = this;
        node.depth = node.parent == null ? 0 : node.parent.depth + 1;
        node.subtreePaintDirty = false;
        node.environment = env;
        MountId id = node.mountId;
        try (var attempt = lifetime.beginTentativeChild(job -> {
            effects.add(new Job(node, id, job, activeTransaction()));
            dirty(node, DirtyDomain.REACTIVE.mask());
        })) {
            node.mountScope = attempt.scope();
            owners.put(attempt.scope(), node);
            @Nullable EffectScope enclosing = callbackOwner;
            callbackOwner = attempt.scope();
            try {
                try {
                    @Nullable var motion = node.property(CompositionAttachment.KEY);
                    if (motion != null) motion.mount().run();
                    node.attach();
                    node.bindMountEffects(attempt.scope());
                    if (selectors.remove(node) != null) node.reconcile();
                    for (int ci = 0, count = node.children.size(); ci < count; ci++) {
                        var child = node.children.get(ci);
                        if (child.mountScope == null) attach(child, node.childEnvironment());
                    }
                } catch (RuntimeException failure) {
                    if (!(node instanceof ErrorBoundary boundary)) throw failure;
                    recover(boundary, failure);
                }
                attempt.commit();
                onWidgetMounted(node);
                dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
            } catch (RuntimeException | Error failure) {
                dispose(node, failure);
                throw failure;
            } finally {
                callbackOwner = enclosing;
            }
        }
    }

    /// Aggregates teardown errors while ensuring every lifetime is retired.
    private static Throwable combine(@Nullable Throwable first, Throwable next) {
        if (first == null) return next;
        if (next != first) first.addSuppressed(next);
        return first;
    }

    /// Restores the original unchecked failure after cleanup.
    private static void rethrow(@Nullable Throwable failure) {
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }

    /// Applies the departure's original policy before detaching its ancestors.
    private @Nullable AnimationTransaction transitionCause(Widget node, @Nullable AnimationTransaction cause) {
        var policy = effectivePolicy(node);
        if (cause == null || policy == TransactionPolicy.DISABLE_ALL) return transactionFor(node, policy);
        return cause.disablesAnimation() || policy == TransactionPolicy.INHERIT ? cause : null;
    }

    /// Captures projected content before disposal removes its retained fragment.
    protected abstract void onBeforeUnmount(Widget node, @Nullable AnimationTransaction transaction);

    /// Captures the source coordinates of a state-preserving transfer.
    protected abstract void onBeforeMove(MovableContent node, @Nullable AnimationTransaction transaction);

    /// A root swap retires its previous tree after publication, too late to capture its scene then.
    private void captureRoot(Widget node) {
        if (node.exitTransition() != null || node.sharedElement() != null) {
            onBeforeUnmount(node, transitionCause(node, rootTransaction));
        }
        for (var child : node.children) captureRoot(child);
    }

    /// Invalidates the generation before any unmount callbacks are allowed to run.
    private @Nullable Throwable dispose(Widget node, @Nullable Throwable error) {
        @Nullable EffectScope scope = node.mountScope;
        if (scope == null) return error;
        if (phase != POST_COMMIT_EFFECTS && (node.exitTransition() != null || node.sharedElement() != null)) {
            try {
                onBeforeUnmount(node, transitionCause(node, activeTransaction()));
            } catch (RuntimeException | Error failure) {
                error = combine(error, failure);
            }
        }
        try {
            retireInteraction(node);
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        }
        commitTransactions.remove(node);
        node.resetInteraction();
        node.mountId = new MountId(node.nodeId(), node.mountId.generation() + 1);
        owners.remove(scope);
        selectors.remove(node);
        for (int ci = 0, count = node.children.size(); ci < count; ci++) error = dispose(node.children.get(ci), error);
        try {
            scope.close();
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        }
        try {
            release.accept(node);
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        }
        node.store(Widget.RESOLVER, null);
        node.mountScope = null;
        animatingStyleNodes.remove(node);
        if (rankedOverlayNodes.remove(node) != null) hitGeometryDirty = true;
        node.queuedDirty = node.queuedStyle = false;
        node.subtreePaintDirty = true;
        node.overlay = false;
        node.depth = 0;
        node.styleResolvedPass = 0;
        node.dirtyMask = 0;
        try {
            node.detach();
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        } finally {
            node.host = null;
        }
        return error;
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
        var interrupted = phase;
        @Nullable EffectScope enclosing = callbackOwner;
        callbackOwner = boundary.mountScope;
        try {
            phase = STRUCTURAL_RECONCILIATION;
            boundary.recover(failure);
            var replacement = boundary.children.getFirst();
            if (interrupted.ordinal() >= STYLE_RESOLUTION.ordinal()) {
                phase = STYLE_RESOLUTION;
                visit(replacement);
            }
            if (interrupted.ordinal() >= LAYOUT_AND_SNAP.ordinal()) {
                phase = LAYOUT_AND_SNAP;
                visit(replacement);
            }
            if (interrupted == SCENE_PROJECTION) {
                @Nullable LayoutGeometry slot = boundary.layoutGeometry();
                if (slot != null) engine.layoutReplacement(replacement, slot);
                phase = SCENE_PROJECTION;
                visit(replacement);
            }
        } catch (RuntimeException fallback) {
            if (boundary.isMounted() && !boundary.children.isEmpty()) {
                phase = STRUCTURAL_RECONCILIATION;
                try {
                    replace(boundary, List.of());
                } catch (RuntimeException cleanup) {
                    combine(fallback, cleanup);
                }
            }
            if (fallback instanceof RecoveryFailure rejected) throw rejected;
            if (fallback != failure) fallback.addSuppressed(failure);
            throw new RecoveryFailure(fallback);
        } finally {
            callbackOwner = enclosing;
            phase = interrupted;
        }
    }

    /// Resolves the nearest eligible ancestor without retrying an already failed fallback.
    protected final void handle(Widget node, RuntimeException failure) {
        boolean attempted = false;
        @Nullable Widget stop = realizingRoot;
        for (@Nullable Widget p = node.parent; p != null && p != stop; p = p.parent) {
            if (p instanceof ErrorBoundary boundary) {
                attempted = true;
                if (boundary.recovering) {
                    // A mounted fallback that fails in a later phase also loses its subscriptions.
                    var interrupted = phase;
                    try {
                        phase = STRUCTURAL_RECONCILIATION;
                        replace(boundary, List.of());
                    } catch (RuntimeException cleanup) {
                        combine(failure, cleanup);
                    } finally {
                        phase = interrupted;
                    }
                    continue;
                }
                try {
                    recover(boundary, failure);
                    return;
                } catch (RecoveryFailure rejected) {
                    failure = rejected;
                }
            }
        }
        if (attempted) {
            if (!staged) blocked = true;
            if (!(failure instanceof RecoveryFailure)) throw new RecoveryFailure(failure);
        }
        throw failure;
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
        @Nullable Widget owner = owners.get(scope);
        if (owner == null) {
            action.run();
            return;
        }
        run(owner, action, true);
    }

    /// Runs a mounted action with ancestor fault isolation.
    private void run(Widget node, Runnable action) {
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

    /// Captured jobs cannot follow a widget into a new binding.
    private void drain(ArrayDeque<Job> jobs) {
        while (!jobs.isEmpty()) {
            var job = jobs.removeFirst();
            if (!job.id.equals(job.widget.mountId) || !activeMount(job.widget)) continue;
            if (job.transaction == activeTransaction()) run(job.widget, job.action);
            else ReactiveContext.withMutationCause(job.transaction, () -> run(job.widget, job.action));
        }
    }

    /// A staged replacement leaves the previous root mounted until publication.
    private boolean activeMount(Widget node) {
        if (!node.isMounted()) return false;
        if (staged && previous != null) {
            while (node.parent != null) node = node.parent;
            return node == root;
        }
        return true;
    }

    /// Settles invalidated component subscriptions.
    protected final void propagate() {
        drain(effects);
    }

    /// Reconciles invalidated selectors after pending edits.
    protected final void reconcileTree() {
        if (changing) {
            changing = false;
            if (requested != null && (requested.parent != null || requested.mountScope != null)) {
                requested = null;
                throw new IllegalStateException("Pending root has already been attached");
            }
            previousStyleActive = styleActive;
            if (root != null) captureRoot(root);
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
        drain(edits);
        // Local initialization may update a source after its first subscription.
        drain(effects);
        while (!selectors.isEmpty()) {
            workScratch.addAll(selectors.keySet());
            selectors.clear();
            workScratch.sort(Comparator.comparingInt(Widget::depth));
            for (var node : workScratch) {
                if (!activeMount(node)) continue;
                @Nullable EffectScope enclosing = callbackOwner;
                callbackOwner = node.mountScope;
                try {
                    selectors.remove(node);
                    @Nullable var tx = effectiveTransaction(node);
                    if (tx == activeTransaction()) node.reconcile();
                    else ReactiveContext.withMutationCause(tx, node::reconcile);
                    syncOverlayRank(node);
                    drain(effects);
                } catch (RuntimeException failure) {
                    handle(node, failure);
                } finally {
                    callbackOwner = enclosing;
                }
            }
            workScratch.clear();
        }
    }

    /// Resolves pending declarations and samples only active transitions.
    protected final void resolveDirtyStyles() {
        lastStyleResolvedNodes = 0;
        stylePass++;
        for (var node : dirtyStyleNodes) {
            node.queuedStyle = false;
            if (node.isMounted()) workScratch.add(node);
        }
        dirtyStyleNodes.clear();
        if (!animatingStyleNodes.isEmpty()) workScratch.addAll(animatingStyleNodes.keySet());
        workScratch.sort(Comparator.comparingInt(Widget::depth));
        for (var node : workScratch) resolveIncremental(node, false);
        workScratch.clear();
        styleActive = !animatingStyleNodes.isEmpty();
    }

    /// Stops inheritance at unchanged local winners.
    private void resolveIncremental(Widget node, boolean inherited) {
        if (!node.isMounted() || node.styleResolvedPass == stylePass) return;
        node.styleResolvedPass = stylePass;
        boolean existing = node.property(Widget.RESOLVER) != null;
        @Nullable EffectScope enclosing = callbackOwner;
        callbackOwner = node.mountScope;
        try {
            resolve(node);
        } catch (RuntimeException failure) {
            handle(node, failure);
            return;
        } finally {
            callbackOwner = enclosing;
        }
        @Nullable var resolver = node.property(Widget.RESOLVER);
        if (resolver == null ? inherited : !existing || resolver.inheritedChanged()) {
            for (var child : node.children) resolveIncremental(child, true);
        }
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
                case STYLE_RESOLUTION -> {
                    node.styleResolvedPass = stylePass;
                    resolve(node);
                }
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
        for (int ci = 0, count = node.children.size(); ci < count; ci++) visit(node.children.get(ci));
    }

    /// Binds styles lazily and propagates presented-value changes to the affected domains.
    private void resolve(Widget node) {
        lastStyleResolvedNodes++;
        @Nullable StyleResolver parent = node.parent == null ? null : node.parent.property(Widget.RESOLVER);
        @Nullable StyleResolver resolver = node.property(Widget.RESOLVER);
        if (resolver == null) {
            @Nullable StyleSheet sheet = node.property(Widget.SHEET);
            var defaults = node.defaultStyle();
            if (defaults == StyleSheet.EMPTY && sheet == null && parent == null && !node.environment.containsLocal(StyleSheet.THEME)
                    && !node.environment.containsLocal(StyleSheet.FORCED_COLORS)) {
                syncOverlayRank(node);
                return;
            }
            resolver = new StyleResolver(sheet == null ? StyleSheet.EMPTY : sheet, node.mountScope(),
                    () -> dirty(node, DirtyDomain.STYLE.mask()), defaults);
            node.store(Widget.RESOLVER, resolver);
        }
        // Rich text stores resolved span and decoration colors in its measured paragraph.
        @Nullable var ink = node instanceof RichTextWidget ? resolver.presented(StyleKey.FOREGROUND) : null;
        var policy = effectivePolicy(node);
        @Nullable var transaction = transactionFor(node, policy);
        // A lazily created resolver may belong to an already presented, previously unstyled widget.
        if (transaction != null && runtime().sceneProjector().lastNode(node) == null) transaction = null;
        int changes = resolver.resolve(node.environment, node.pseudoStateMask(), frameTime, compositionTimeNanos, parent,
                resolver.needsPartStates(node.environment) ? node::effectivePartPseudoStateMask : null,
                transaction, policy);
        if (ink != null && !ink.equals(resolver.presented(StyleKey.FOREGROUND))) {
            changes |= DirtyDomain.LAYOUT.mask();
        }
        if (node instanceof org.glavo.oruto.core.widgets.BoxWidget && !node.children.isEmpty()) {
            var nextEnv = node.childEnvironment();
            var nextRadii = nextEnv.get(org.glavo.oruto.core.environment.Environment.CONTAINER_CORNER_RADII);
            var firstChild = node.children.getFirst();
            if (!Objects.equals(firstChild.environment.get(
                    org.glavo.oruto.core.environment.Environment.CONTAINER_CORNER_RADII), nextRadii)) {
                propagateContainerRadii(firstChild, nextEnv);
            }
        }
        dirty(node, changes);
        syncOverlayRank(node);
        if (resolver.isAnimating()) animatingStyleNodes.put(node, true);
        else animatingStyleNodes.remove(node);
        styleActive = !animatingStyleNodes.isEmpty();
    }

    /// Propagates updated container corner radii down descendants without dirtying hit tests for unrelated style updates.
    private void propagateContainerRadii(Widget node, Environment env) {
        node.environment = env;
        dirty(node, DirtyDomain.STYLE.mask() | DirtyDomain.PAINT.mask());
        if (!node.children.isEmpty()) {
            var inherited = node.childEnvironment();
            for (int i = 0, n = node.children.size(); i < n; i++) {
                propagateContainerRadii(node.children.get(i), inherited);
            }
        }
    }

    /// Allows a layout hook to realize only its own unmeasured direct slots.
    public final void withVirtualization(ContainerWidget viewport, Consumer<VirtualizationScope> operation) {
        checkThread();
        if (phase != LAYOUT_AND_SNAP || measuring != viewport || realizing || engine.probing()) {
            throw new CommitPhaseViolationException(phase, "Viewport is outside the active layout slot");
        }
        var scope = new VirtualizationScope(this, viewport);
        realizing = true;
        try {
            operation.accept(scope);
        } finally {
            realizing = false;
            scope.revoke();
        }
    }

    /// Permits an already mounted slot to be rebound only by its own active viewport.
    final void recycleSlot(EffectScope owner, Widget row) {
        if (!realizing || measuring == null || row.parent != measuring || owner != measuring.mountScope) {
            throw new IllegalStateException("Foreign virtual slot");
        }
        resetSlotMotion(row);
    }

    /// Revisits cached descendants even when recycling preserves their geometry.
    private void resetSlotMotion(Widget node) {
        markSubtreePaintDirty(node);
        for (var child : node.children) resetSlotMotion(child);
    }

    /// Styles new slots before their first measurement, without revisiting measured siblings.
    final void realize(ContainerWidget viewport, @Unmodifiable List<Widget> slots) {
        var retained = new IdentityHashMap<Widget, Boolean>();
        for (var child : viewport.children) retained.put(child, true);
        replace(viewport, slots);
        @Nullable Widget previousRoot = realizingRoot;
        realizingRoot = viewport;
        try {
            phase = STYLE_RESOLUTION;
            for (var child : slots) if (!retained.containsKey(child)) visit(child);
        } finally {
            realizingRoot = previousRoot;
            phase = LAYOUT_AND_SNAP;
        }
    }

    /// Drops queues belonging to a discarded tree or attempt.
    private void resetTracking() {
        dirtyNodes.clear();
        dirtyStyleNodes.clear();
        paintDirtyNodes.clear();
        workScratch.clear();
        animatingStyleNodes.clear();
        rankedOverlayNodes.clear();
        hitGeometryDirty = true;
    }

    /// Reconstructs only on the exceptional rollback path.
    private void restoreTracking(Widget node) {
        if (node instanceof ScrollableViewport viewport) {
            if (viewport.horizontalScrollPosition() instanceof AxisScrollPosition axis) axis.resetPendingPublication();
            if (viewport.verticalScrollPosition() instanceof AxisScrollPosition axis) axis.resetPendingPublication();
        }
        node.queuedDirty = node.queuedStyle = true;
        dirtyNodes.add(node);
        dirtyStyleNodes.add(node);
        node.subtreePaintDirty = true;
        paintDirtyNodes.add(node);
        syncOverlayRank(node);
        @Nullable var resolver = node.property(Widget.RESOLVER);
        if (resolver != null && resolver.isAnimating()) animatingStyleNodes.put(node, true);
        for (var child : node.children) restoreTracking(child);
    }

    /// Recovers pending work on the original tree without propagating flags from rejected nodes.
    private static int outstanding(Widget node) {
        int mask = node.dirtyMask;
        for (int ci = 0, count = node.children.size(); ci < count; ci++) mask |= outstanding(node.children.get(ci));
        return mask;
    }

    /// Finalizes the new root without invoking any user callbacks during publication.
    protected final void publishTree() {
        commitTransactions.clear();
        if (staged) blocked = false;
        staged = false;
        for (var node : dirtyNodes) {
            node.dirtyMask = 0;
            node.queuedDirty = node.queuedStyle = false;
        }
        dirtyNodes.clear();
        dirtyStyleNodes.clear();
        for (var node : paintDirtyNodes) if (node.isMounted()) node.subtreePaintDirty = false;
        paintDirtyNodes.clear();
        styleActive = !animatingStyleNodes.isEmpty();
    }

    /// Schedules only the requesting viewport, without dirtying its ancestors.
    protected final void resumeViewports() {
        for (var node : continuations) if (node.isMounted()) dirty(node, DirtyDomain.LAYOUT.mask());
        continuations.clear();
    }

    /// Restores the original tree before disposing an unpublished candidate.
    protected final void rollbackTree(boolean exhausted) {
        commitTransactions.clear();
        if (!staged && exhausted) blocked = true;
        continuations.clear();
        resetTracking();
        engine.invalidateAll();
        if (!staged) {
            if (root != null) restoreTracking(root);
            return;
        }
        @Nullable Widget rejected = root;
        root = previous;
        previous = rejected;
        staged = false;
        styleActive = previousStyleActive;
        if (root != null) restoreTracking(root);
        pending = root == null ? 0 : outstanding(root);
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
        commitTransactions.clear();
        effects.clear();
        edits.clear();
        resetTracking();
        engine.invalidateAll();
        requested = null;
        lifetime.close();
        rethrow(error);
    }

    /// Paint invalidations that also affect input geometry.
    protected boolean hitGeometryDirty = true;
}
