package cloud.oruto.core.component;

import cloud.oruto.core.environment.Environment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Applies a retained set of overrides only to descendants.
@SuppressWarnings("exports")
@NotNullByDefault
public final class EnvironmentProvider extends ContainerWidget {
    /// Explicit bindings layered on the inherited snapshot.
    private final Environment overrides;

    /// Creates a provider containing the supplied children.
    public EnvironmentProvider(Environment overrides, Widget... children) {
        this.overrides = Objects.requireNonNull(overrides);
        children(children);
    }

    /// Retains the inherited context for unspecified keys.
    @Override
    Environment childEnvironment() {
        return environment.overlay(overrides);
    }
}
