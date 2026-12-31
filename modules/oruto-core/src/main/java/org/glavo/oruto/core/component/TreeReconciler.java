package org.glavo.oruto.core.component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.ReactiveContext;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.animation.AnimationTransaction;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.internal.CompositionAttachment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Owns mount attachment, generation-safe disposal, effect/edit job draining, and selector reconciliation.
@NotNullByDefault
final class TreeReconciler {
    /// Work captured for a particular mount, never for a later reuse of the same node.
    @NotNullByDefault
    private record Job(Widget widget, MountId id, Runnable action, @Nullable AnimationTransaction transaction) {}

    /// Invalidated leaf jobs and deferred structural edits.
    private final ArrayDeque<Job> effects = new ArrayDeque<>(), edits = new ArrayDeque<>();
    /// Node to subscription ownership for phase-two fault isolation.
    private final Map<EffectScope, Widget> owners = new IdentityHashMap<>();
    /// Only dirty selectors need to be reconciled, even on the first traversal.
    private final Map<Widget, Boolean> selectors = new IdentityHashMap<>();
    /// Reusable parent-first reconciliation scratch list.
    private final ArrayList<Widget> workScratch = new ArrayList<>();
    /// Host cleanup invoked once per retiring binding, including rollback.
    private Consumer<Widget> release = node -> {};

    /// Replaces the host unmount cleanup hook.
    void setReleaseHook(Consumer<Widget> hook) {
        release = Objects.requireNonNull(hook);
    }

    /// Returns the widget owning {@code scope}, or null if untracked.
    @Nullable Widget owner(EffectScope scope) {
        return owners.get(scope);
    }

    /// Marks {@code node} as needing selector reconciliation.
    void markSelectorDirty(Widget node) {
        selectors.put(node, true);
    }

    /// Buffers an explicit structural edit until phase three.
    void enqueueEdit(Widget node, Runnable edit, @Nullable AnimationTransaction tx) {
        edits.add(new Job(node, node.mountId, edit, tx));
    }

    /// Clears the reusable reconciliation scratch list.
    void clearScratch() {
        workScratch.clear();
    }

    /// Clears all pending jobs on shutdown.
    void clearAll() {
        effects.clear();
        edits.clear();
        workScratch.clear();
    }

    /// Binds a node with a tentative lifetime and rolls back descendants before propagating an error.
    void attach(WidgetHost host, EffectScope lifetime, StyleResolutionPass stylePass,
                Widget node, Environment env, Consumer<ErrorBoundaryRuntimeFailure> recover) {
        node.host = host;
        node.depth = node.parent == null ? 0 : node.parent.depth + 1;
        node.subtreePaintDirty = false;
        node.environment = env;
        boolean active = node.parent == null || node.parent.childSubtreeActive();
        node.subtreeActive = active;
        node.activeScope = null;
        MountId id = node.mountId;
        try (var attempt = lifetime.beginTentativeChild(job -> {
            effects.add(new Job(node, id, job, StyleResolutionPass.activeTransaction()));
            host.markDirtyInternal(node, DirtyDomain.REACTIVE.mask());
        })) {
            node.mountScope = attempt.scope();
            owners.put(attempt.scope(), node);
            @Nullable EffectScope enclosing = host.callbackOwner();
            host.setCallbackOwner(attempt.scope());
            try {
                try {
                    @Nullable var motion = node.property(CompositionAttachment.KEY);
                    if (motion != null) motion.mount().run();
                    node.attach();
                    node.bindMountEffects(attempt.scope());
                    if (selectors.remove(node) != null) node.reconcile();
                    for (int ci = 0, count = node.children.size(); ci < count; ci++) {
                        var child = node.children.get(ci);
                        if (child.mountScope == null) attach(host, lifetime, stylePass, child, node.childEnvironment(), recover);
                    }
                } catch (RuntimeException failure) {
                    if (!(node instanceof ErrorBoundary boundary)) throw failure;
                    recover.accept(new ErrorBoundaryRuntimeFailure(boundary, failure));
                }
                attempt.commit();
                if (active) {
                    var activeScope = attempt.scope().childScope();
                    node.activeScope = activeScope;
                    node.invokeActivateHooks(activeScope);
                    host.onWidgetMounted(node);
                } else {
                    // Freeze baseline subscriptions and tickers immediately after initial mount commits.
                    attempt.scope().setPaused(true);
                }
                host.markDirtyInternal(node, DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
            } catch (RuntimeException | Error failure) {
                dispose(host, stylePass, null, node, failure);
                throw failure;
            } finally {
                host.setCallbackOwner(enclosing);
            }
        }
    }

    /// Pair carrying an error boundary and its captured runtime failure.
    @NotNullByDefault
    record ErrorBoundaryRuntimeFailure(ErrorBoundary boundary, RuntimeException failure) {}

    /// Invalidates the generation before any unmount callbacks are allowed to run.
    @Nullable Throwable dispose(WidgetHost host, StyleResolutionPass stylePass, @Nullable DirtyTracker dirtyTracker,
                                Widget node, @Nullable Throwable error) {
        @Nullable EffectScope scope = node.mountScope;
        if (scope == null) return error;
        if (host.phase != CommitPhase.POST_COMMIT_EFFECTS
                && (node.exitTransition() != null || node.sharedElement() != null)) {
            try {
                host.onBeforeUnmount(node, stylePass.transitionCause(node, StyleResolutionPass.activeTransaction()));
            } catch (RuntimeException | Error failure) {
                error = combine(error, failure);
            }
        }
        try {
            host.retireInteraction(node);
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        }
        stylePass.onDispose(node);
        node.resetInteraction();
        node.mountId = new MountId(node.nodeId(), node.mountId.generation() + 1);
        owners.remove(scope);
        selectors.remove(node);
        node.beforeDisposeChildren();
        for (int ci = 0, count = node.children.size(); ci < count; ci++) {
            error = dispose(host, stylePass, dirtyTracker, node.children.get(ci), error);
        }
        error = deactivateScope(node, error);
        node.subtreeActive = true;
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
        if (dirtyTracker != null) dirtyTracker.removeOverlay(node);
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

    /// Captures unmount transition snapshots before a root swap detaches its previous tree.
    void captureRoot(WidgetHost host, StyleResolutionPass stylePass,
                     @Nullable AnimationTransaction rootTx, Widget node) {
        if (node.exitTransition() != null || node.sharedElement() != null) {
            host.onBeforeUnmount(node, stylePass.transitionCause(node, rootTx));
        }
        for (var child : node.children) captureRoot(host, stylePass, rootTx, child);
    }

    /// Settles invalidated component subscriptions.
    void propagate(WidgetHost host) {
        drain(host, effects);
    }

    /// Drains queued structural edits, follow-up effects, and top-down dirty selectors.
    void reconcilePending(WidgetHost host, StyleResolutionPass stylePass, DirtyTracker dirtyTracker) {
        drain(host, edits);
        // Local initialization may update a source after its first subscription.
        drain(host, effects);
        while (!selectors.isEmpty()) {
            workScratch.addAll(selectors.keySet());
            selectors.clear();
            workScratch.sort(Comparator.comparingInt(Widget::depth));
            for (var node : workScratch) {
                if (!host.isActiveMount(node)) continue;
                @Nullable EffectScope enclosing = host.callbackOwner();
                host.setCallbackOwner(node.mountScope);
                try {
                    selectors.remove(node);
                    @Nullable var tx = stylePass.effectiveTransaction(node);
                    if (tx == StyleResolutionPass.activeTransaction()) node.reconcile();
                    else ReactiveContext.withMutationCause(tx, node::reconcile);
                    dirtyTracker.syncOverlayRank(node);
                    drain(host, effects);
                } catch (RuntimeException failure) {
                    host.handle(node, failure);
                } finally {
                    host.setCallbackOwner(enclosing);
                }
            }
            workScratch.clear();
        }
    }

    /// Captured jobs cannot follow a widget into a new binding.
    private void drain(WidgetHost host, ArrayDeque<Job> jobs) {
        while (!jobs.isEmpty()) {
            var job = jobs.removeFirst();
            if (!job.id.equals(job.widget.mountId) || !host.isActiveMount(job.widget)) continue;
            if (job.transaction == StyleResolutionPass.activeTransaction()) host.runMountAction(job.widget, job.action);
            else ReactiveContext.withMutationCause(job.transaction, () -> host.runMountAction(job.widget, job.action));
        }
    }

    /// Closes {@code node}'s active scope and invokes {@link Widget#onDeactivate()} if currently active.
    static @Nullable Throwable deactivateScope(Widget node, @Nullable Throwable error) {
        @Nullable EffectScope active = node.activeScope;
        if (active == null) return error;
        node.activeScope = null;
        try {
            active.close();
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        }
        try {
            node.onDeactivate();
        } catch (RuntimeException | Error failure) {
            error = combine(error, failure);
        }
        return error;
    }

    /// Aggregates teardown errors while ensuring every lifetime is retired.
    static Throwable combine(@Nullable Throwable first, Throwable next) {
        if (first == null) return next;
        if (next != first) first.addSuppressed(next);
        return first;
    }

    /// Restores the original unchecked failure after cleanup.
    static void rethrow(@Nullable Throwable failure) {
        if (failure instanceof RuntimeException ex) throw ex;
        if (failure instanceof Error ex) throw ex;
    }
}
