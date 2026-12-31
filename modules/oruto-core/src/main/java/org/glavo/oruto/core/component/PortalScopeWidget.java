package org.glavo.oruto.core.component;

import org.glavo.oruto.core.environment.Environment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Isolates {@link PortalWidget} and {@link PortalTargetWidget} slot resolution within a subtree.
@NotNullByDefault
public final class PortalScopeWidget extends ContainerWidget {
    /// Isolated registry created for each mount of this scope.
    private @Nullable PortalRegistry registry;

    /// Creates a scope around {@code child}.
    public PortalScopeWidget(Widget child) {
        children(child);
    }

    /// Initializes the isolated registry on mount.
    @Override
    void attach() {
        registry = new PortalRegistry(host());
        super.attach();
    }

    /// Releases the registry reference on unmount.
    @Override
    void detach() {
        super.detach();
        registry = null;
    }

    /// Injects this scope's isolated registry into descendant environments.
    @Override
    protected Environment childEnvironment() {
        return registry == null ? environment : environment.with(PortalRegistry.KEY, registry);
    }
}
