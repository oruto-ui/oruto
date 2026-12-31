package org.glavo.oruto.core.widgets;

import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;

import java.util.Objects;
import java.util.function.UnaryOperator;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link EnvironmentProvider}.
@NotNullByDefault
public final class EnvironmentScope extends AbstractWidgetSpec<EnvironmentScope> {
    /// Environment transformation applied to descendants.
    private final UnaryOperator<Environment> transform;
    /// Child spec rendered inside the overridden environment.
    private final WidgetSpec child;

    /// Constructs an environment spec.
    private EnvironmentScope(WidgetModifiers modifiers, UnaryOperator<Environment> transform, WidgetSpec child) {
        super(modifiers);
        this.transform = Objects.requireNonNull(transform, "transform");
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Overrides a single {@link EnvironmentKey} for {@code child}.
    public static <T> EnvironmentScope with(EnvironmentKey<T> key, T value, WidgetSpec child) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        return new EnvironmentScope(WidgetModifiers.EMPTY, env -> env.with(key, value), child);
    }

    /// Unions {@code reasons} into {@link Environment#REDACTION_REASONS} for {@code child}.
    public static EnvironmentScope redact(RedactionReasons reasons, WidgetSpec child) {
        Objects.requireNonNull(reasons, "reasons");
        return new EnvironmentScope(WidgetModifiers.EMPTY,
                env -> env.with(Environment.REDACTION_REASONS, env.get(Environment.REDACTION_REASONS).union(reasons)),
                child);
    }

    /// Overrides {@link Environment#TEXT_SCALE} for {@code child}.
    public static EnvironmentScope textScale(float scale, WidgetSpec child) {
        return with(Environment.TEXT_SCALE, scale, child);
    }

    /// Derives a child environment by applying an arbitrary {@link Environment} transformation.
    public static EnvironmentScope derive(UnaryOperator<Environment> transform, WidgetSpec child) {
        return new EnvironmentScope(WidgetModifiers.EMPTY, transform, child);
    }

    /// Starts a multi-key {@link EnvironmentScope} builder.
    public static Builder builder() {
        return new Builder();
    }

    /// Immutable-result builder composing multiple environment overrides into a single provider node.
    @NotNullByDefault
    public static final class Builder {
        /// Accumulated environment transformation chain.
        private UnaryOperator<Environment> transform = UnaryOperator.identity();

        /// Creates an empty builder.
        private Builder() {}

        /// Appends a single {@link EnvironmentKey} override.
        public <T> Builder with(EnvironmentKey<T> key, T value) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            return derive(env -> env.with(key, value));
        }

        /// Appends {@code reasons} to {@link Environment#REDACTION_REASONS}.
        public Builder redact(RedactionReasons reasons) {
            Objects.requireNonNull(reasons, "reasons");
            return derive(env -> env.with(Environment.REDACTION_REASONS,
                    env.get(Environment.REDACTION_REASONS).union(reasons)));
        }

        /// Overrides {@link Environment#TEXT_SCALE}.
        public Builder textScale(float scale) {
            return with(Environment.TEXT_SCALE, scale);
        }

        /// Appends an arbitrary {@link Environment} transformation.
        public Builder derive(UnaryOperator<Environment> next) {
            Objects.requireNonNull(next, "next");
            UnaryOperator<Environment> previous = transform;
            transform = previous == UnaryOperator.<Environment>identity()
                    ? next
                    : env -> next.apply(previous.apply(env));
            return this;
        }

        /// Builds an {@link EnvironmentScope} applying all accumulated overrides to {@code child}.
        public EnvironmentScope build(WidgetSpec child) {
            return new EnvironmentScope(WidgetModifiers.EMPTY, transform, child);
        }
    }

    @Override
    protected EnvironmentScope withModifiers(WidgetModifiers next) {
        return new EnvironmentScope(next, transform, child);
    }

    @Override
    protected Widget createWidget() {
        var provider = new EnvironmentProvider(Environment.empty(), child.materialize());
        provider.derive(transform);
        return provider;
    }
}
