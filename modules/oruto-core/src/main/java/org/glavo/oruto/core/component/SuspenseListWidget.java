package org.glavo.oruto.core.component;

import java.util.Objects;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.SuspenseRevealOrder;
import org.glavo.oruto.core.widgets.SuspenseTailMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Coordinates reveal ordering and fallback tail visibility across sibling {@link SuspenseWidget} descendants.
@NotNullByDefault
public final class SuspenseListWidget extends ContainerWidget {
    /// Active sibling reveal strategy.
    private SuspenseRevealOrder revealOrder;
    /// Active unrevealed fallback visibility strategy.
    private SuspenseTailMode tailMode;
    /// Coordinator injected into descendants while mounted.
    private @Nullable SuspenseListCoordinator coordinator;

    /// Constructs a suspense list wrapping {@code child}.
    private SuspenseListWidget(SuspenseRevealOrder revealOrder, SuspenseTailMode tailMode, Widget child) {
        this.revealOrder = Objects.requireNonNull(revealOrder, "revealOrder");
        this.tailMode = Objects.requireNonNull(tailMode, "tailMode");
        children(Objects.requireNonNull(child, "child"));
    }

    /// Creates a suspense list using {@code revealOrder} and {@link SuspenseTailMode#SHOWN}.
    public static SuspenseListWidget of(SuspenseRevealOrder revealOrder, WidgetSource child) {
        return new SuspenseListWidget(revealOrder, SuspenseTailMode.SHOWN,
                Objects.requireNonNull(child, "child").materialize());
    }

    /// Updates the reveal order dynamically, recomputing sibling gates immediately when mounted.
    public SuspenseListWidget revealOrder(SuspenseRevealOrder order) {
        checkMutation();
        this.revealOrder = Objects.requireNonNull(order, "order");
        if (coordinator != null) coordinator.configure(this.revealOrder, this.tailMode);
        return this;
    }

    /// Updates the tail fallback mode dynamically, recomputing sibling gates immediately when mounted.
    public SuspenseListWidget tailMode(SuspenseTailMode mode) {
        checkMutation();
        this.tailMode = Objects.requireNonNull(mode, "mode");
        if (coordinator != null) coordinator.configure(this.revealOrder, this.tailMode);
        return this;
    }

    /// Creates the coordinator before descendants attach so siblings register on Frame 1.
    @Override
    void attach() {
        coordinator = new SuspenseListCoordinator(this, revealOrder, tailMode);
        super.attach();
    }

    /// Injects the list coordinator into immediate descendants.
    @Override
    protected Environment childEnvironment() {
        return coordinator == null ? environment : environment.with(SuspenseListCoordinator.KEY, coordinator);
    }

    /// Drops the coordinator reference on unmount.
    @Override
    void detach() {
        coordinator = null;
        super.detach();
    }
}
