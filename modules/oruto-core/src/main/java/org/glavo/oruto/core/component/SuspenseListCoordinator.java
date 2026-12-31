package org.glavo.oruto.core.component;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.widgets.SuspenseRevealOrder;
import org.glavo.oruto.core.widgets.SuspenseTailMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Coordinates reveal order and fallback visibility across sibling {@link SuspenseWidget} boundaries.
@NotNullByDefault
final class SuspenseListCoordinator {
    /// Environment binding scoped to direct descendants of a {@link SuspenseListWidget}.
    static final EnvironmentKey<@Nullable SuspenseListCoordinator> KEY = EnvironmentKey.of(() -> null);

    /// Registration entry owned by one {@link SuspenseWidget} inside the list.
    @NotNullByDefault
    final class Slot {
        /// Registered sibling suspense boundary.
        final SuspenseWidget widget;
        /// Whether this boundary itself is ready to reveal content.
        private boolean localReady;
        /// Whether the coordinator currently permits content reveal.
        private boolean allowsReveal = true;
        /// Whether the coordinator currently permits fallback/placeholder display.
        private boolean allowsFallback = true;

        /// Creates a slot initialized to {@code initialReady}.
        Slot(SuspenseWidget widget, boolean initialReady) {
            this.widget = widget;
            this.localReady = initialReady;
        }

        /// Updates local readiness and triggers sibling gate recomputation on change.
        void setLocalReady(boolean ready) {
            if (localReady == ready) return;
            localReady = ready;
            recomputeGates();
        }

        /// Reports whether this slot is currently permitted to reveal its content.
        boolean allowsReveal() {
            return allowsReveal;
        }

        /// Reports whether this slot is currently permitted to display its fallback or placeholder.
        boolean allowsFallback() {
            return allowsFallback;
        }
    }

    /// Root widget defining the document-order coordinate space.
    private final Widget listRoot;
    /// Reveal coordination strategy.
    private SuspenseRevealOrder revealOrder;
    /// Fallback visibility policy for unrevealed slots.
    private SuspenseTailMode tailMode;
    /// Live registered slots sorted lazily by document order.
    private final ArrayList<Slot> slots = new ArrayList<>();
    /// True whenever membership changed and {@link #slots} needs re-sorting.
    private boolean orderDirty;

    /// Constructs a coordinator bound to {@code listRoot}.
    SuspenseListCoordinator(Widget listRoot, SuspenseRevealOrder revealOrder, SuspenseTailMode tailMode) {
        this.listRoot = Objects.requireNonNull(listRoot, "listRoot");
        this.revealOrder = Objects.requireNonNull(revealOrder, "revealOrder");
        this.tailMode = Objects.requireNonNull(tailMode, "tailMode");
    }

    /// Updates coordination policies and recomputes sibling gates immediately.
    void configure(SuspenseRevealOrder revealOrder, SuspenseTailMode tailMode) {
        Objects.requireNonNull(revealOrder, "revealOrder");
        Objects.requireNonNull(tailMode, "tailMode");
        if (this.revealOrder == revealOrder && this.tailMode == tailMode) return;
        this.revealOrder = revealOrder;
        this.tailMode = tailMode;
        recomputeGates();
    }

    /// Registers a sibling boundary and recomputes all gates.
    Slot register(SuspenseWidget widget, boolean initialReady) {
        var slot = new Slot(Objects.requireNonNull(widget, "widget"), initialReady);
        slots.add(slot);
        orderDirty = true;
        recomputeGates();
        return slot;
    }

    /// Removes a sibling boundary and immediately unblocks any waiting siblings.
    void unregister(Slot slot) {
        if (slots.remove(slot)) {
            orderDirty = true;
            recomputeGates();
        }
    }

    /// Recomputes reveal and fallback gates in document order and schedules changed siblings atomically.
    void recomputeGates() {
        int n = slots.size();
        if (n == 0) return;
        if (orderDirty) {
            slots.sort((a, b) -> compareDocumentOrder(a.widget, b.widget));
            orderDirty = false;
        }
        switch (revealOrder) {
            case TOGETHER -> {
                boolean allReady = true;
                for (int i = 0; i < n; i++) {
                    if (!slots.get(i).localReady) {
                        allReady = false;
                        break;
                    }
                }
                for (int i = 0; i < n; i++) {
                    boolean canFallback = !allReady && switch (tailMode) {
                        case SHOWN -> true;
                        case HIDDEN -> false;
                        case COLLAPSED -> i == 0;
                    };
                    applyGate(slots.get(i), allReady, canFallback);
                }
            }
            case FORWARDS -> {
                boolean prefixReady = true;
                boolean fallbackAssigned = false;
                for (int i = 0; i < n; i++) {
                    var slot = slots.get(i);
                    boolean canReveal = prefixReady && slot.localReady;
                    if (!canReveal) prefixReady = false;
                    boolean canFallback = !canReveal && switch (tailMode) {
                        case SHOWN -> true;
                        case HIDDEN -> false;
                        case COLLAPSED -> {
                            if (fallbackAssigned) yield false;
                            fallbackAssigned = true;
                            yield true;
                        }
                    };
                    applyGate(slot, canReveal, canFallback);
                }
            }
            case BACKWARDS -> {
                boolean suffixReady = true;
                boolean fallbackAssigned = false;
                for (int i = n - 1; i >= 0; i--) {
                    var slot = slots.get(i);
                    boolean canReveal = suffixReady && slot.localReady;
                    if (!canReveal) suffixReady = false;
                    boolean canFallback = !canReveal && switch (tailMode) {
                        case SHOWN -> true;
                        case HIDDEN -> false;
                        case COLLAPSED -> {
                            if (fallbackAssigned) yield false;
                            fallbackAssigned = true;
                            yield true;
                        }
                    };
                    applyGate(slot, canReveal, canFallback);
                }
            }
        }
    }

    /// Updates a slot's gate flags and requests reconciliation when either flag changes.
    private static void applyGate(Slot slot, boolean allowsReveal, boolean allowsFallback) {
        if (slot.allowsReveal == allowsReveal && slot.allowsFallback == allowsFallback) return;
        slot.allowsReveal = allowsReveal;
        slot.allowsFallback = allowsFallback;
        slot.widget.requestReconcile();
    }

    /// Compares two descendants strictly by child-index path relative to {@link #listRoot}.
    private int compareDocumentOrder(Widget a, Widget b) {
        if (a == b) return 0;
        int[] pathA = pathFromRoot(a);
        int[] pathB = pathFromRoot(b);
        int min = Math.min(pathA.length, pathB.length);
        for (int i = 0; i < min; i++) {
            int cmp = Integer.compare(pathA[i], pathB[i]);
            if (cmp != 0) return cmp;
        }
        return Integer.compare(pathA.length, pathB.length);
    }

    /// Returns child indices leading from {@link #listRoot} down to {@code node}.
    private int[] pathFromRoot(Widget node) {
        var reversed = new ArrayList<Integer>(4);
        Widget current = node;
        while (current != listRoot && current.parent != null) {
            Widget p = current.parent;
            reversed.add(p.children.indexOf(current));
            current = p;
        }
        int len = reversed.size();
        int[] path = new int[len];
        for (int i = 0; i < len; i++) {
            path[i] = reversed.get(len - 1 - i);
        }
        return path;
    }
}
