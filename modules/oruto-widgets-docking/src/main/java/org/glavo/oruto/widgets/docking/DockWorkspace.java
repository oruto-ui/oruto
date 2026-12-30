package org.glavo.oruto.widgets.docking;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link DockWorkspaceWidget}.
@NotNullByDefault
public final class DockWorkspace extends AbstractWidgetSpec<DockWorkspace> {
    /// Workspace state coordinator.
    private final DockController controller;

    /// Full immutable constructor.
    private DockWorkspace(WidgetModifiers modifiers, DockController controller) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /// Creates a docking workspace description bound to {@code controller}.
    public static DockWorkspace of(DockController controller) {
        return new DockWorkspace(WidgetModifiers.EMPTY, controller);
    }

    @Override
    protected DockWorkspace withModifiers(WidgetModifiers next) {
        return new DockWorkspace(next, controller);
    }

    @Override
    protected Widget createWidget() {
        return new DockWorkspaceWidget(controller);
    }
}
