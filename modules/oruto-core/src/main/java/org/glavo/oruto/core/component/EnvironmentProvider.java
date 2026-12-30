package org.glavo.oruto.core.component;

import java.util.function.UnaryOperator;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReasons;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Applies a retained set of overrides only to descendants.
@NotNullByDefault
public final class EnvironmentProvider extends ContainerWidget {
    /// Explicit bindings layered on the inherited snapshot.
    private Environment overrides;
    /// Optional derived values evaluated against each inherited snapshot.
    private UnaryOperator<Environment> derive = UnaryOperator.identity();

    /// Creates a provider containing the supplied children.
    public EnvironmentProvider(Environment overrides, Widget... children) {
        this.overrides = Objects.requireNonNull(overrides);
        children(children);
    }

    /// Creates a provider that unions {@code reasons} into {@link Environment#REDACTION_REASONS}.
    public static EnvironmentProvider redact(RedactionReasons reasons, Widget... children) {
        Objects.requireNonNull(reasons, "reasons");
        var provider = new EnvironmentProvider(Environment.empty(), children);
        provider.derive = env -> env.with(Environment.REDACTION_REASONS,
                env.get(Environment.REDACTION_REASONS).union(reasons));
        return provider;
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
    protected Environment childEnvironment() {
        return derive.apply(environment.overlay(overrides));
    }

    /// Transforms the inherited snapshot after applying explicit overrides, preserving mounted children.
    public void derive(UnaryOperator<Environment> transform) {
        checkMutation();
        derive = Objects.requireNonNull(transform);
        if (isMounted()) host().refreshEnvironment(this);
    }
}
