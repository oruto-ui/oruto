package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.CommitPhaseViolationException;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.layout.LayoutEngine;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Coordinates budgeted virtualization realization, slot recycling, and {@link MovableContent} reparenting.
@NotNullByDefault
final class VirtualSlotCoordinator {
    /// Prevents nested virtualization capabilities inside the same commit.
    private boolean realizing;
    /// Active viewport whose newly realized style failures may not escape to outer boundaries.
    private @Nullable Widget realizingRoot;
    /// Continuations from budgeted viewports activated after clearing the current frame.
    private final List<Widget> continuations = new ArrayList<>();

    /// Reports whether slot realization is currently active.
    boolean isRealizing() {
        return realizing;
    }

    /// Returns the viewport currently isolating newly realized style failures, if any.
    @Nullable Widget realizingRoot() {
        return realizingRoot;
    }

    /// Records a budgeted viewport continuation to resume after atomic publish.
    void enqueueContinuation(Widget viewport) {
        continuations.add(viewport);
    }

    /// Schedules every queued continuation viewport without dirtying ancestors.
    void resume(WidgetHost host) {
        for (var node : continuations) {
            if (node.isMounted()) host.markDirtyInternal(node, DirtyDomain.LAYOUT.mask());
        }
        continuations.clear();
    }

    /// Drops queued continuations during rollback.
    void clearContinuations() {
        continuations.clear();
    }

    /// Opens a scoped virtualization capability restricted to {@code viewport}'s direct slots.
    void withVirtualization(WidgetHost host, LayoutEngine engine, @Nullable Widget measuring,
                            ContainerWidget viewport, Consumer<VirtualizationScope> operation) {
        host.checkThread();
        if (host.phase != CommitPhase.LAYOUT_AND_SNAP || measuring != viewport || realizing || engine.probing()) {
            throw new CommitPhaseViolationException(host.phase, "Viewport is outside the active layout slot");
        }
        var scope = new VirtualizationScope(host, viewport);
        realizing = true;
        try {
            operation.accept(scope);
        } finally {
            realizing = false;
            scope.revoke();
        }
    }

    /// Permits an already mounted slot to be rebound only by its own active viewport.
    void recycleSlot(@Nullable Widget measuring, EffectScope owner, Widget row, WidgetHost host) {
        if (!realizing || measuring == null || row.parent != measuring || owner != measuring.mountScope) {
            throw new IllegalStateException("Foreign virtual slot");
        }
        resetSlotMotion(host, row);
    }

    /// Revisits cached descendants and runs recycle hooks even when recycling preserves geometry.
    private static void resetSlotMotion(WidgetHost host, Widget node) {
        host.markSubtreePaintDirty(node);
        node.invokeSlotRecycleHooks();
        for (var child : node.children) resetSlotMotion(host, child);
    }

    /// Styles new slots before their first measurement without revisiting already-measured siblings.
    void realize(WidgetHost host, ContainerWidget viewport, @Unmodifiable List<Widget> slots) {
        var retained = new IdentityHashMap<Widget, Boolean>();
        for (var child : viewport.children) retained.put(child, true);
        host.replace(viewport, slots);
        @Nullable Widget previousRoot = realizingRoot;
        realizingRoot = viewport;
        try {
            host.phase = CommitPhase.STYLE_RESOLUTION;
            for (var child : slots) {
                if (!retained.containsKey(child)) host.visitNode(child);
            }
        } finally {
            realizingRoot = previousRoot;
            host.phase = CommitPhase.LAYOUT_AND_SNAP;
        }
    }

    /// Transfers a live {@link MovableContent} branch without altering its mount scope or environment.
    void move(WidgetHost host, MovableContent node, ContainerWidget destination) {
        if (!(node.parent instanceof ContainerWidget from) || !destination.isMounted() || destination.host() != host) {
            throw new IllegalArgumentException("Move requires two live containers in the same runtime");
        }
        if (from == destination) return;
        if (destination instanceof BoxWidget && !destination.children.isEmpty()) {
            throw new IllegalArgumentException("A box accepts only one child");
        }
        if (destination instanceof ScrollViewWidget && !destination.children.isEmpty()) {
            throw new IllegalArgumentException("Only one scroll child is supported");
        }
        if (destination.isViewportClipBoundary() && !(destination instanceof ScrollViewWidget)) {
            throw new IllegalArgumentException("Cannot move content into a virtualized viewport");
        }
        for (@Nullable Widget p = destination; p != null; p = p.parent) {
            if (p == node) throw new IllegalArgumentException("Tree cycle");
        }
        host.captureMove(node);
        var old = new ArrayList<>(from.children);
        var next = new ArrayList<>(destination.children);
        old.removeIf(w -> w == node);
        next.add(node);
        from.children = List.copyOf(old);
        destination.children = List.copyOf(next);
        node.parent = destination;
        updateDepth(node, destination.depth + 1);
        host.syncNodeActivity(node);
        host.markHitGeometryDirty();
        host.markDirtyInternal(node, DirtyDomain.STYLE.mask() | DirtyDomain.LAYOUT.mask() | DirtyDomain.PAINT.mask());
        host.markDirtyInternal(from, DirtyDomain.LAYOUT.mask());
        host.markDirtyInternal(destination, DirtyDomain.LAYOUT.mask());
    }

    /// Restores parent-first depth ordering after reparenting.
    private static void updateDepth(Widget node, int depth) {
        node.depth = depth;
        for (var child : node.children) updateDepth(child, depth + 1);
    }
}
