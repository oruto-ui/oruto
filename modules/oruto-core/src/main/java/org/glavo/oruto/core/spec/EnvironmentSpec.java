package org.glavo.oruto.core.spec;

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
public final class EnvironmentSpec extends AbstractWidgetSpec<EnvironmentSpec> {
    /// Environment transformation applied to descendants.
    private final UnaryOperator<Environment> transform;
    /// Child spec rendered inside the overridden environment.
    private final WidgetSpec child;

    /// Constructs an environment spec.
    private EnvironmentSpec(WidgetModifiers modifiers, UnaryOperator<Environment> transform, WidgetSpec child) {
        super(modifiers);
        this.transform = Objects.requireNonNull(transform, "transform");
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Overrides a single {@link EnvironmentKey} for {@code child}.
    public static <T> EnvironmentSpec with(EnvironmentKey<T> key, T value, WidgetSpec child) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        return new EnvironmentSpec(WidgetModifiers.EMPTY, env -> env.with(key, value), child);
    }

    /// Unions {@code reasons} into {@link Environment#REDACTION_REASONS} for {@code child}.
    public static EnvironmentSpec redact(RedactionReasons reasons, WidgetSpec child) {
        Objects.requireNonNull(reasons, "reasons");
        return new EnvironmentSpec(WidgetModifiers.EMPTY,
                env -> env.with(Environment.REDACTION_REASONS, env.get(Environment.REDACTION_REASONS).union(reasons)),
                child);
    }

    /// Overrides {@link Environment#TEXT_SCALE} for {@code child}.
    public static EnvironmentSpec textScale(float scale, WidgetSpec child) {
        return with(Environment.TEXT_SCALE, scale, child);
    }

    @Override
    protected EnvironmentSpec withModifiers(WidgetModifiers next) {
        return new EnvironmentSpec(next, transform, child);
    }

    @Override
    protected Widget createWidget() {
        var provider = new EnvironmentProvider(Environment.empty(), child.materialize());
        provider.derive(transform);
        return provider;
    }
}
