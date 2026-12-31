package org.glavo.oruto.core.widgets;

import java.util.Objects;
import java.util.function.Function;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification for {@link org.glavo.oruto.core.component.ErrorBoundary}.
@NotNullByDefault
public final class ErrorBoundary extends AbstractWidgetSpec<ErrorBoundary> {
    /// Protected subtree.
    private final WidgetSpec child;
    /// Lazy fallback specification builder invoked after a descendant failure.
    private final Function<Throwable, ? extends WidgetSpec> fallback;

    /// Constructs a declarative fault-isolation boundary.
    private ErrorBoundary(
            WidgetModifiers modifiers,
            WidgetSpec child,
            Function<Throwable, ? extends WidgetSpec> fallback
    ) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
        this.fallback = Objects.requireNonNull(fallback, "fallback");
    }

    /// Creates a declarative fault-isolation boundary protecting {@code child}.
    public static ErrorBoundary of(WidgetSpec child, Function<Throwable, ? extends WidgetSpec> fallback) {
        return new ErrorBoundary(WidgetModifiers.EMPTY, child, fallback);
    }

    @Override
    protected ErrorBoundary withModifiers(WidgetModifiers next) {
        return new ErrorBoundary(next, child, fallback);
    }

    @Override
    protected Widget createWidget() {
        WidgetSpec target = child;
        return new org.glavo.oruto.core.component.ErrorBoundary(
                new Component() {
                    @Override
                    public WidgetSource build(BuildContext cx) {
                        return target;
                    }
                },
                fault -> fallback.apply(fault).materialize());
    }
}
