package org.glavo.oruto.core.component;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// A lexical phase-five capability restricted to one viewport's immediate slots.
@SuppressWarnings("exports")
@NotNullByDefault
public final class VirtualizationScope {
    /// Writer that granted this scope.
    private final WidgetHost host;
    /// Only this container may be reconciled.
    private final ContainerWidget viewport;
    /// Cannot be captured by builders or reused after the layout hook.
    private boolean open = true;

    /// Granted by the active viewport hook.
    VirtualizationScope(WidgetHost host, ContainerWidget viewport) {
        this.host = host;
        this.viewport = viewport;
    }

    /// Replaces direct slots without dirtying ancestors or siblings.
    public void slots(Widget... widgets) {
        host.checkThread();
        if (!open) throw new IllegalStateException("Inactive viewport scope");
        open = false;
        host.realize(viewport, List.of(widgets));
    }

    /// Revokes the capability even if layout failed.
    void revoke() {
        open = false;
    }
}
