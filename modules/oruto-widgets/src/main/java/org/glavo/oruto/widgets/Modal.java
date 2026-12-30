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

/// Immutable declarative description for {@link ModalWidget}.
@NotNullByDefault
public final class Modal extends AbstractWidgetSpec<Modal> {
    /// Optional formal controller.
    private final @Nullable ModalController controller;
    /// Authoritative visibility signal.
    private final ReadableBooleanSignal visible;
    /// Visibility change callback.
    private final Consumer<Boolean> onVisibleChange;
    /// Modal content builder.
    private final Supplier<? extends WidgetSpec> content;
    /// Optional backdrop-click dismissal override.
    private final @Nullable Boolean dismissOnBackdropClick;
    /// Optional Escape-key dismissal override.
    private final @Nullable Boolean dismissOnEscape;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private Modal(
            WidgetModifiers modifiers,
            @Nullable ModalController controller,
            ReadableBooleanSignal visible,
            Consumer<Boolean> onVisibleChange,
            Supplier<? extends WidgetSpec> content,
            @Nullable Boolean dismissOnBackdropClick,
            @Nullable Boolean dismissOnEscape,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        super(modifiers);
        this.controller = controller;
        this.visible = Objects.requireNonNull(visible, "visible");
        this.onVisibleChange = Objects.requireNonNull(onVisibleChange, "onVisibleChange");
        this.content = Objects.requireNonNull(content, "content");
        this.dismissOnBackdropClick = dismissOnBackdropClick;
        this.dismissOnEscape = dismissOnEscape;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a modal bound to {@code controller}.
    public static Modal of(ModalController controller, Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new Modal(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, content, null, null, null);
    }

    /// Creates a controlled modal driven by external visibility state.
    public static Modal controlled(ReadableBooleanSignal visible, Consumer<Boolean> onVisibleChange,
                                   Supplier<? extends WidgetSpec> content) {
        return new Modal(WidgetModifiers.EMPTY, null, visible, onVisibleChange, content, null, null, null);
    }

    @Override
    protected Modal withModifiers(WidgetModifiers next) {
        return new Modal(next, controller, visible, onVisibleChange, content,
                dismissOnBackdropClick, dismissOnEscape, onCloseRequest);
    }

    /// Returns a copy toggling dismissal on backdrop clicks.
    public Modal dismissOnBackdropClick(boolean enabled) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                enabled, dismissOnEscape, onCloseRequest);
    }

    /// Returns a copy toggling dismissal on Escape.
    public Modal dismissOnEscape(boolean enabled) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                dismissOnBackdropClick, enabled, onCloseRequest);
    }

    /// Returns a copy registering a close veto callback.
    public Modal onCloseRequest(@Nullable BooleanSupplier allowClose) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                dismissOnBackdropClick, dismissOnEscape, allowClose);
    }

    @Override
    protected Widget createWidget() {
        var modal = ModalWidget.controlled(visible, onVisibleChange, () -> content.get().materialize());
        if (dismissOnBackdropClick != null) modal.dismissOnBackdropClick(dismissOnBackdropClick);
        if (dismissOnEscape != null) modal.dismissOnEscape(dismissOnEscape);
        if (onCloseRequest != null) modal.onCloseRequest(onCloseRequest);
        if (controller != null) {
            var ctrl = controller;
            modal.attachMountEffect(scope -> {
                var mountId = ctrl.attach(modal, modal::close);
                scope.onDispose(() -> ctrl.detach(modal, mountId));
            });
        }
        return modal;
    }
}
