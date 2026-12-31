package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.BooleanProp;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Subtree scope controlling {@link Environment#ANIMATIONS_ENABLED} without remounting descendants.
///
/// Always remains subordinate to OS {@link Environment#REDUCED_MOTION} and {@code DisplayMedium.E_PAPER}.
@NotNullByDefault
public final class MotionScope extends AbstractWidgetSpec<MotionScope> {
    /// Static or reactive animation-enablement flag.
    private final BooleanProp enabled;
    /// Wrapped child subtree receiving the motion override.
    private final WidgetSpec child;

    /// Creates a motion scope specification.
    private MotionScope(WidgetModifiers modifiers, BooleanProp enabled, WidgetSpec child) {
        super(modifiers);
        this.enabled = Objects.requireNonNull(enabled, "enabled");
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Disables animations for {@code child} and inheriting descendants.
    public static MotionScope disabled(WidgetSpec child) {
        return enabled(false, child);
    }

    /// Statically enables or disables animations for {@code child} and inheriting descendants.
    public static MotionScope enabled(boolean enabled, WidgetSpec child) {
        return new MotionScope(WidgetModifiers.EMPTY, BooleanProp.of(enabled), child);
    }

    /// Reactively enables or disables animations for {@code child} while preserving live mounts and focus.
    public static MotionScope enabled(ReadableBooleanSignal enabled, WidgetSpec child) {
        return new MotionScope(WidgetModifiers.EMPTY, BooleanProp.bind(enabled), child);
    }

    @Override
    protected MotionScope withModifiers(WidgetModifiers next) {
        return new MotionScope(next, enabled, child);
    }

    @Override
    protected Widget createWidget() {
        var provider = new EnvironmentProvider(Environment.empty(), child.materialize());
        // Set both the Environment key (for native popups/themes) and the local widget override
        // so MotionScope.enabled(true, ...) overrides an enclosing widget.animationsEnabled(false).
        enabled.apply(provider, next -> {
            provider.animationsEnabled(next);
            if (!provider.isMounted()) {
                provider.derive(env -> env.with(Environment.ANIMATIONS_ENABLED, next));
            } else {
                // Defer EnvironmentProvider.derive out of REACTIVE_PROPAGATION because
                // WidgetHost.refreshEnvironment increments environmentRevision.
                provider.runtime().scheduleAfterCommit(() -> {
                    if (provider.isMounted()) {
                        boolean latest = enabled.peek();
                        provider.derive(env -> env.with(Environment.ANIMATIONS_ENABLED, latest));
                    }
                });
            }
        });
        return provider;
    }
}
