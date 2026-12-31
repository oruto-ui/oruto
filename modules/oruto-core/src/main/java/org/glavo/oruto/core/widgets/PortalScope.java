package org.glavo.oruto.core.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.PortalScopeWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative specification introducing an isolated namespace for {@link Portal} and {@link PortalTarget}.
@NotNullByDefault
public final class PortalScope extends AbstractWidgetSpec<PortalScope> {
    /// Child subtree enclosed within this portal namespace.
    private final WidgetSpec child;

    /// Constructs a portal scope spec.
    private PortalScope(WidgetModifiers modifiers, WidgetSpec child) {
        super(modifiers);
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates an isolated portal namespace wrapping {@code child}.
    public static PortalScope of(WidgetSpec child) {
        return new PortalScope(WidgetModifiers.EMPTY, child);
    }

    @Override
    protected PortalScope withModifiers(WidgetModifiers next) {
        return new PortalScope(next, child);
    }

    @Override
    protected Widget createWidget() {
        return new PortalScopeWidget(child.materialize());
    }
}
