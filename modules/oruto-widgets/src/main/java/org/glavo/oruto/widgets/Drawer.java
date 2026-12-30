package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative description for {@link DrawerWidget}.
@NotNullByDefault
public final class Drawer extends AbstractWidgetSpec<Drawer> {
    /// Optional formal controller.
    private final @Nullable DrawerController controller;
    /// Authoritative open state signal.
    private final ReadableBooleanSignal open;
    /// Visibility change callback.
    private final Consumer<Boolean> onOpenChange;
    /// Drawer header title.
    private final String title;
    /// Drawer body builder.
    private final Supplier<? extends WidgetSpec> content;
    /// Optional backdrop-click dismissal override.
    private final @Nullable Boolean dismissOnBackdropClick;
    /// Optional Escape-key dismissal override.
    private final @Nullable Boolean dismissOnEscape;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private Drawer(
            WidgetModifiers modifiers,
            @Nullable DrawerController controller,
            ReadableBooleanSignal open,
            Consumer<Boolean> onOpenChange,
            String title,
            Supplier<? extends WidgetSpec> content,
            @Nullable Boolean dismissOnBackdropClick,
            @Nullable Boolean dismissOnEscape,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        super(modifiers);
        this.controller = controller;
        this.open = Objects.requireNonNull(open, "open");
        this.onOpenChange = Objects.requireNonNull(onOpenChange, "onOpenChange");
        this.title = Objects.requireNonNull(title, "title");
        this.content = Objects.requireNonNull(content, "content");
        this.dismissOnBackdropClick = dismissOnBackdropClick;
        this.dismissOnEscape = dismissOnEscape;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a drawer bound to {@code controller}.
    public static Drawer of(DrawerController controller, String title, Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new Drawer(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, title, content, null, null, null);
    }

    /// Creates a controlled drawer driven by external open state.
    public static Drawer controlled(String title, ReadableBooleanSignal open, Consumer<Boolean> onOpenChange,
                                    Supplier<? extends WidgetSpec> content) {
        return new Drawer(WidgetModifiers.EMPTY, null, open, onOpenChange, title, content, null, null, null);
    }

    @Override
    protected Drawer withModifiers(WidgetModifiers next) {
        return new Drawer(next, controller, open, onOpenChange, title, content,
                dismissOnBackdropClick, dismissOnEscape, onCloseRequest);
    }

    /// Returns a copy toggling dismissal on backdrop clicks.
    public Drawer dismissOnBackdropClick(boolean enabled) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                enabled, dismissOnEscape, onCloseRequest);
    }

    /// Returns a copy toggling dismissal on Escape.
    public Drawer dismissOnEscape(boolean enabled) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                dismissOnBackdropClick, enabled, onCloseRequest);
    }

    /// Returns a copy registering a close veto callback.
    public Drawer onCloseRequest(@Nullable BooleanSupplier allowClose) {
        return new Drawer(modifiers, controller, open, onOpenChange, title, content,
                dismissOnBackdropClick, dismissOnEscape, allowClose);
    }

    @Override
    protected Widget createWidget() {
        var drawer = DrawerWidget.controlled(title, open, onOpenChange, () -> content.get().materialize());
        if (dismissOnBackdropClick != null) drawer.dismissOnBackdropClick(dismissOnBackdropClick);
        if (dismissOnEscape != null) drawer.dismissOnEscape(dismissOnEscape);
        if (onCloseRequest != null) drawer.onCloseRequest(onCloseRequest);
        if (controller != null) {
            var ctrl = controller;
            drawer.attachMountEffect(scope -> {
                var mountId = ctrl.attach(drawer, drawer::close);
                scope.onDispose(() -> ctrl.detach(drawer, mountId));
            });
        }
        return drawer;
    }
}
