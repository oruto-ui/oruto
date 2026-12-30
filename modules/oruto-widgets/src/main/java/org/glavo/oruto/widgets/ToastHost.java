package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.toast.ToastController;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable declarative description for {@link ToastHostWidget}.
@NotNullByDefault
public final class ToastHost extends AbstractWidgetSpec<ToastHost> {
    /// Toast queue controller.
    private final ToastController controller;
    /// Wrapped child content description.
    private final WidgetSpec child;

    /// Full immutable constructor.
    private ToastHost(WidgetModifiers modifiers, ToastController controller, WidgetSpec child) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.child = Objects.requireNonNull(child, "child");
    }

    /// Creates a toast host wrapping {@code child}.
    public static ToastHost of(ToastController controller, WidgetSpec child) {
        return new ToastHost(WidgetModifiers.EMPTY, controller, child);
    }

    @Override
    protected ToastHost withModifiers(WidgetModifiers next) {
        return new ToastHost(next, controller, child);
    }

    @Override
    protected Widget createWidget() {
        return ToastHostWidget.of(controller, child.materialize());
    }
}
