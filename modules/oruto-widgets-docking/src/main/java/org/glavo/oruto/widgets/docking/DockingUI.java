package org.glavo.oruto.widgets.docking;

import java.util.Objects;
import org.glavo.oruto.core.component.ComponentSpec;
import org.glavo.oruto.core.component.WidgetSpec;
import org.jetbrains.annotations.NotNullByDefault;

/// Isolated declarative static entry point for {@code oruto-widgets-docking}.
@NotNullByDefault
public final class DockingUI {
    /// Non-instantiable namespace.
    private DockingUI() {}

    /// Creates a reusable {@link WidgetSpec} for a {@link DockWorkspace} driven by {@code controller}.
    public static WidgetSpec dockWorkspace(DockController controller) {
        Objects.requireNonNull(controller, "controller");
        return ComponentSpec.of(() -> new DockWorkspace(controller));
    }
}
