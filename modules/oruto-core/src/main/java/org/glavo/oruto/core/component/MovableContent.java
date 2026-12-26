package org.glavo.oruto.core.component;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// A live subtree whose mount, environment and state survive reparenting.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MovableContent extends Widget {
    /// Wraps an unattached child.
    public MovableContent(Widget child) {
        WidgetHost.validate(this, List.of(child));
        children = List.of(child);
        child.parent = this;
    }

    /// Queues an atomic move between containers of the same UI writer.
    public void moveTo(ContainerWidget destination) {
        var owner = host();
        owner.queue(this, () -> owner.move(this, destination));
    }
}
