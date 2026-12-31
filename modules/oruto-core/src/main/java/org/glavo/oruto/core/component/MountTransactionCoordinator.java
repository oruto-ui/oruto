package org.glavo.oruto.core.component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.layout.LayoutEngine;
import org.glavo.oruto.core.layout.LayoutGeometry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Coordinates transactional {@code replace()} staging, rollback hooks, retiring-subtree tracking,
/// and {@link ErrorBoundary} fault isolation and recovery.
@NotNullByDefault
final class MountTransactionCoordinator {
    /// Reference counts of subtrees currently retiring inside active {@code replace()} calls.
    private final Map<Widget, Integer> retiringCounts = new IdentityHashMap<>();
    /// Stack of rollback callback lists for nested {@code replace()} transactions.
    private final ArrayDeque<List<Runnable>> replaceRollbacks = new ArrayDeque<>();

    /// Checks all candidate children for duplicates, foreign parents, or tree cycles before mutating links.
    static void validate(Widget parent, List<Widget> next) {
        var seen = new IdentityHashMap<Widget, Boolean>();
        for (var child : next) {
            if (child.parent != null && child.parent != parent || child.mountScope != null && child.parent == null
                    || seen.put(child, true) != null) {
                throw new IllegalArgumentException("Child already attached");
            }
            for (@Nullable Widget p = parent; p != null; p = p.parent) {
                if (p == child) throw new IllegalArgumentException("Tree cycle");
            }
        }
    }

    /// Reports whether {@code widget} or any ancestor is currently retiring inside an active replace transaction.
    boolean isRetiring(Widget widget) {
        if (retiringCounts.isEmpty()) return false;
        for (@Nullable Widget current = widget; current != null; current = current.parent) {
            if (retiringCounts.containsKey(current)) return true;
        }
        return false;
    }

    /// Registers a rollback hook executed in reverse order if the enclosing replace fails during attach.
    void onReplaceRollback(Runnable action) {
        Objects.requireNonNull(action, "action");
        @Nullable List<Runnable> top = replaceRollbacks.peek();
        if (top != null) top.add(action);
    }

    /// Stages new children transactionally, executing rollback hooks and disposing additions on failure.
    void replace(WidgetHost host, Widget parent, @Unmodifiable List<Widget> next) {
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
                    host.attachNode(child, parent.childEnvironment());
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
                host.disposeNode(child, failure);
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
                error = host.disposeNode(old, error);
                old.parent = null;
            }
        }
        parent.children = next;
        host.markDirtyInternal(parent, DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask());
        WidgetHost.rethrowUnchecked(error);
    }

    /// Replaces only the failed branch and catches the replacement subtree up through the interrupted phase.
    void recover(WidgetHost host, LayoutEngine engine, ErrorBoundary boundary, RuntimeException failure) {
        var interrupted = host.phase;
        @Nullable EffectScope enclosing = host.callbackOwner();
        host.setCallbackOwner(boundary.mountScope);
        try {
            host.phase = CommitPhase.STRUCTURAL_RECONCILIATION;
            boundary.recover(failure);
            var replacement = boundary.children.getFirst();
            if (interrupted.ordinal() >= CommitPhase.STYLE_RESOLUTION.ordinal()) {
                host.phase = CommitPhase.STYLE_RESOLUTION;
                host.visitNode(replacement);
            }
            if (interrupted.ordinal() >= CommitPhase.LAYOUT_AND_SNAP.ordinal()) {
                host.phase = CommitPhase.LAYOUT_AND_SNAP;
                host.visitNode(replacement);
            }
            if (interrupted == CommitPhase.SCENE_PROJECTION) {
                @Nullable LayoutGeometry slot = boundary.layoutGeometry();
                if (slot != null) engine.layoutReplacement(replacement, slot);
                host.phase = CommitPhase.SCENE_PROJECTION;
                host.visitNode(replacement);
            }
        } catch (RuntimeException fallback) {
            if (boundary.isMounted() && !boundary.children.isEmpty()) {
                host.phase = CommitPhase.STRUCTURAL_RECONCILIATION;
                try {
                    host.replace(boundary, List.of());
                } catch (RuntimeException cleanup) {
                    WidgetHost.combineErrors(fallback, cleanup);
                }
            }
            if (fallback instanceof WidgetHost.RecoveryFailure rejected) throw rejected;
            if (fallback != failure) fallback.addSuppressed(failure);
            throw new WidgetHost.RecoveryFailure(fallback);
        } finally {
            host.setCallbackOwner(enclosing);
            host.phase = interrupted;
        }
    }

    /// Resolves the logical parent of {@code widget}, crossing portal boundaries back to the owning portal.
    static @Nullable Widget logicalParent(Widget widget) {
        if (widget instanceof MovableContent mc && mc.logicalOwner() != null) {
            return mc.logicalOwner();
        }
        return widget.parent;
    }

    /// Resolves the nearest eligible ancestor {@link ErrorBoundary} without retrying exhausted fallbacks.
    void handle(WidgetHost host, LayoutEngine engine, @Nullable Widget stopRoot, boolean staged,
                Widget node, RuntimeException failure) {
        boolean attempted = false;
        for (@Nullable Widget p = logicalParent(node); p != null && p != stopRoot; p = logicalParent(p)) {
            if (p instanceof ErrorBoundary boundary) {
                attempted = true;
                if (boundary.recovering) {
                    var interrupted = host.phase;
                    try {
                        host.phase = CommitPhase.STRUCTURAL_RECONCILIATION;
                        host.replace(boundary, List.of());
                    } catch (RuntimeException cleanup) {
                        WidgetHost.combineErrors(failure, cleanup);
                    } finally {
                        host.phase = interrupted;
                    }
                    continue;
                }
                try {
                    recover(host, engine, boundary, failure);
                    return;
                } catch (WidgetHost.RecoveryFailure rejected) {
                    failure = rejected;
                }
            }
        }
        if (attempted) {
            if (!staged) host.markRootBlocked();
            if (!(failure instanceof WidgetHost.RecoveryFailure)) throw new WidgetHost.RecoveryFailure(failure);
        }
        throw failure;
    }
}
