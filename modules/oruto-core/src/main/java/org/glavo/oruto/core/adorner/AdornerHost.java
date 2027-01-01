package org.glavo.oruto.core.adorner;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link AdornerHostWidget}.
@NotNullByDefault
public final class AdornerHost extends AbstractWidgetSpec<AdornerHost> {
    /// Wrapped content specification.
    private final @Nullable WidgetSpec child;

    /// Creates a spec snapshot.
    private AdornerHost(WidgetModifiers modifiers, @Nullable WidgetSpec child) {
        super(modifiers);
        this.child = child;
    }

    /// Creates an adorner host wrapping {@code child}.
    public static AdornerHost of(WidgetSpec child) {
        return new AdornerHost(WidgetModifiers.EMPTY, Objects.requireNonNull(child, "child"));
    }

    @Override
    protected AdornerHost withModifiers(WidgetModifiers next) {
        return new AdornerHost(next, child);
    }

    @Override
    protected Widget createWidget() {
        var host = new AdornerHostWidget();
        if (child != null) host.child(child);
        return host;
    }
}
