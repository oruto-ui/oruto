package org.glavo.oruto.core.component;

import org.glavo.oruto.core.environment.Environment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Applies a retained set of overrides only to descendants.
@SuppressWarnings("exports")
@NotNullByDefault
public final class EnvironmentProvider extends ContainerWidget {
    /// Explicit bindings layered on the inherited snapshot.
    private Environment overrides;

    /// Creates a provider containing the supplied children.
    public EnvironmentProvider(Environment overrides, Widget... children) {
        this.overrides = Objects.requireNonNull(overrides);
        children(children);
    }

    /// Replaces descendant bindings while preserving live mounts, focus and local state.
    public void setOverrides(Environment overrides) {
        checkMutation();
        if (this.overrides == overrides) return;
        this.overrides = Objects.requireNonNull(overrides);
        if (isMounted()) host().refreshEnvironment(this);
    }

    /// Retains the inherited context for unspecified keys.
    @Override
    Environment childEnvironment() {
        return environment.overlay(overrides);
    }
}
