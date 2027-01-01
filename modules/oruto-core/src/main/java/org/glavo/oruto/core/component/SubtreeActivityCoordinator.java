package org.glavo.oruto.core.component;

import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.DirtyDomain;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Coordinates active scopes and interaction state across mounted activity boundaries.
@NotNullByDefault
final class SubtreeActivityCoordinator {
    /// Static traversal only.
    private SubtreeActivityCoordinator() {}

    /// Applies a container's policy to its children or a parent's policy to a moved subtree.
    static void sync(WidgetHost host, Widget node, boolean childrenOnly) {
        host.checkThread();
        if (!node.isMounted()) return;
        boolean active = childrenOnly ? node.childSubtreeActive()
                : node.parent == null || node.parent.childSubtreeActive();
        if (!childrenOnly && node.subtreeActive == active) return;

        if (!active) {
            var focus = host.runtime().focusManager();
            @Nullable var current = focus.currentFocus();
            if ((!childrenOnly || current != null && current.widget() != node) && focus.isAncestorOrSelfFocused(node)) {
                focus.retireFocus();
            }
        }

        @Nullable Throwable error = null;
        if (!childrenOnly) {
            error = active ? activateNode(host, node, null) : hibernateNode(host, node, null);
        } else if (active) {
            for (int i = 0, count = node.children.size(); i < count; i++) {
                error = activateNode(host, node.children.get(i), error);
            }
        } else {
            for (int i = node.children.size() - 1; i >= 0; i--) {
                error = hibernateNode(host, node.children.get(i), error);
            }
        }

        host.markHitGeometryDirty();
        int mask = DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask() | DirtyDomain.SEMANTICS.mask();
        host.markDirtyInternal(node, active ? mask | DirtyDomain.STYLE.mask() : mask);
        if (active && host.runtime().activeTickers() > 0) host.runtime().notifyTickerActive();
        TreeReconciler.rethrow(error);
    }

    /// Hibernates {@code node} bottom-up, closing active scopes and pausing mount scopes.
    private static @Nullable Throwable hibernateNode(WidgetHost host, Widget node, @Nullable Throwable error) {
        if (!node.isMounted() || !node.subtreeActive) return error;
        for (int ci = node.children.size() - 1; ci >= 0; ci--) {
            error = hibernateNode(host, node.children.get(ci), error);
        }
        @Nullable EffectScope enclosing = host.callbackOwner();
        host.setCallbackOwner(node.mountScope);
        try {
            error = TreeReconciler.deactivateScope(node, error);
            try {
                host.retireInteraction(node);
            } catch (RuntimeException | Error failure) {
                error = TreeReconciler.combine(error, failure);
            }
            node.clearTransientInteraction();
            node.subtreeActive = false;
            if (node.mountScope != null && !node.mountScope.isDisposed()) {
                node.mountScope.setPaused(true);
            }
        } finally {
            host.setCallbackOwner(enclosing);
        }
        return error;
    }

    /// Reactivates {@code node} top-down while stopping at any nested hidden activity boundary.
    private static @Nullable Throwable activateNode(WidgetHost host, Widget node, @Nullable Throwable error) {
        if (!node.isMounted()) return error;
        if (!node.subtreeActive) {
            node.subtreeActive = true;
            @Nullable EffectScope enclosing = host.callbackOwner();
            host.setCallbackOwner(node.mountScope);
            try {
                if (node.mountScope != null && !node.mountScope.isDisposed()) {
                    node.mountScope.setPaused(false);
                    var active = node.mountScope.childScope();
                    node.activeScope = active;
                    node.invokeActivateHooks(active);
                }
                host.onWidgetMounted(node);
            } catch (RuntimeException | Error failure) {
                error = TreeReconciler.combine(error, failure);
            } finally {
                host.setCallbackOwner(enclosing);
            }
        }
        if (node.childSubtreeActive()) {
            for (int ci = 0, count = node.children.size(); ci < count; ci++) {
                error = activateNode(host, node.children.get(ci), error);
            }
        }
        return error;
    }
}
