package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.core.toast.ToastController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link ToastHostWidget}.
@NotNullByDefault
public final class ToastHost extends AbstractWidgetSpec<ToastHost> {
    /// Toast queue controller.
    private final ToastController controller;
    /// Wrapped child content description.
    private final WidgetSpec child;
    /// Optional screen corner position.
    private final @Nullable ToastPosition position;
    /// Optional max simultaneously visible toasts.
    private final @Nullable Integer maxVisible;

    /// Full immutable constructor.
    private ToastHost(
            WidgetModifiers modifiers,
            ToastController controller,
            WidgetSpec child,
            @Nullable ToastPosition position,
            @Nullable Integer maxVisible
    ) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.child = Objects.requireNonNull(child, "child");
        this.position = position;
        this.maxVisible = maxVisible;
    }

    /// Creates a toast host wrapping {@code child}.
    public static ToastHost of(ToastController controller, WidgetSpec child) {
        return new ToastHost(WidgetModifiers.EMPTY, controller, child, null, null);
    }

    @Override
    protected ToastHost withModifiers(WidgetModifiers next) {
        return new ToastHost(next, controller, child, position, maxVisible);
    }

    /// Returns a copy setting toast anchor position.
    public ToastHost position(ToastPosition position) {
        return new ToastHost(modifiers, controller, child, Objects.requireNonNull(position, "position"), maxVisible);
    }

    /// Returns a copy limiting simultaneously visible toasts.
    public ToastHost maxVisible(int count) {
        return new ToastHost(modifiers, controller, child, position, count);
    }

    @Override
    protected Widget createWidget() {
        var host = ToastHostWidget.of(controller, child.materialize());
        if (position != null) host.position(position);
        if (maxVisible != null) host.maxVisible(maxVisible);
        return host;
    }
}
