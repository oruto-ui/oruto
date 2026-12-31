package org.glavo.oruto.core.component;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A live subtree whose mount, environment and state survive reparenting.
@NotNullByDefault
public final class MovableContent extends Widget {
    /// Optional logical owner consulted for environment propagation and error boundary routing across portals.
    private @Nullable Widget logicalOwner;

    /// Wraps an unattached child.
    public MovableContent(Widget child) {
        WidgetHost.validate(this, List.of(child));
        children = List.of(child);
        child.parent = this;
    }

    /// Returns the logical owner widget when projected via a portal, or {@code null} for imperative moves.
    @Nullable Widget logicalOwner() {
        return logicalOwner;
    }

    /// Assigns or clears the logical owner widget for cross-layout projection.
    void setLogicalOwner(@Nullable Widget owner) {
        this.logicalOwner = owner;
    }

    /// Queues an atomic move between containers of the same UI writer.
    public void moveTo(ContainerWidget destination) {
        var owner = host();
        owner.queue(this, () -> owner.move(this, destination));
    }
}
