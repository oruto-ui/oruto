package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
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
    /// Optional accessible title.
    private final @Nullable String title;
    /// Optional max width constraint.
    private final @Nullable Float maxWidth;
    /// Optional max height constraint.
    private final @Nullable Float maxHeight;
    /// Optional backdrop-click dismissal override.
    private final @Nullable Boolean dismissOnBackdropClick;
    /// Optional Escape-key dismissal override.
    private final @Nullable Boolean dismissOnEscape;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;
    /// Optional framed chrome override.
    private final @Nullable Boolean framed;
    /// Optional scrim tint override.
    private final @Nullable Color scrimColor;

    /// Full immutable constructor.
    private Modal(
            WidgetModifiers modifiers,
            @Nullable ModalController controller,
            ReadableBooleanSignal visible,
            Consumer<Boolean> onVisibleChange,
            Supplier<? extends WidgetSpec> content,
            @Nullable String title,
            @Nullable Float maxWidth,
            @Nullable Float maxHeight,
            @Nullable Boolean dismissOnBackdropClick,
            @Nullable Boolean dismissOnEscape,
            @Nullable BooleanSupplier onCloseRequest,
            @Nullable Boolean framed,
            @Nullable Color scrimColor
    ) {
        super(modifiers);
        this.controller = controller;
        this.visible = Objects.requireNonNull(visible, "visible");
        this.onVisibleChange = Objects.requireNonNull(onVisibleChange, "onVisibleChange");
        this.content = Objects.requireNonNull(content, "content");
        this.title = title;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.dismissOnBackdropClick = dismissOnBackdropClick;
        this.dismissOnEscape = dismissOnEscape;
        this.onCloseRequest = onCloseRequest;
        this.framed = framed;
        this.scrimColor = scrimColor;
    }

    /// Creates a modal bound to {@code controller}.
    public static Modal of(ModalController controller, Supplier<? extends WidgetSpec> content) {
        Objects.requireNonNull(controller, "controller");
        return new Modal(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, content, null, null, null, null, null, null, null, null);
    }

    /// Creates a controlled modal driven by external visibility state.
    public static Modal controlled(ReadableBooleanSignal visible, Consumer<Boolean> onVisibleChange,
                                   Supplier<? extends WidgetSpec> content) {
        return new Modal(WidgetModifiers.EMPTY, null, visible, onVisibleChange, content,
                null, null, null, null, null, null, null, null);
    }

    @Override
    protected Modal withModifiers(WidgetModifiers next) {
        return new Modal(next, controller, visible, onVisibleChange, content,
                title, maxWidth, maxHeight, dismissOnBackdropClick, dismissOnEscape, onCloseRequest,
                framed, scrimColor);
    }

    /// Returns a copy setting the accessible modal title.
    public Modal title(String title) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                Objects.requireNonNull(title, "title"), maxWidth, maxHeight,
                dismissOnBackdropClick, dismissOnEscape, onCloseRequest, framed, scrimColor);
    }

    /// Returns a copy capping the modal content width.
    public Modal maxWidth(float width) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, width, maxHeight, dismissOnBackdropClick, dismissOnEscape, onCloseRequest,
                framed, scrimColor);
    }

    /// Returns a copy capping the modal content height.
    public Modal maxHeight(float height) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, maxWidth, height, dismissOnBackdropClick, dismissOnEscape, onCloseRequest,
                framed, scrimColor);
    }

    /// Returns a copy toggling dismissal on backdrop clicks.
    public Modal dismissOnBackdropClick(boolean enabled) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, maxWidth, maxHeight, enabled, dismissOnEscape, onCloseRequest, framed, scrimColor);
    }

    /// Returns a copy toggling dismissal on Escape.
    public Modal dismissOnEscape(boolean enabled) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, maxWidth, maxHeight, dismissOnBackdropClick, enabled, onCloseRequest,
                framed, scrimColor);
    }

    /// Returns a copy registering a close veto callback.
    public Modal onCloseRequest(@Nullable BooleanSupplier allowClose) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, maxWidth, maxHeight, dismissOnBackdropClick, dismissOnEscape, allowClose,
                framed, scrimColor);
    }

    /// Returns a copy toggling the themed frame and default padding around modal content.
    public Modal framed(boolean enabled) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, maxWidth, maxHeight, dismissOnBackdropClick, dismissOnEscape, onCloseRequest,
                enabled, scrimColor);
    }

    /// Returns a copy overriding the backdrop scrim color.
    public Modal scrimColor(@Nullable Color color) {
        return new Modal(modifiers, controller, visible, onVisibleChange, content,
                title, maxWidth, maxHeight, dismissOnBackdropClick, dismissOnEscape, onCloseRequest,
                framed, color);
    }

    @Override
    protected Widget createWidget() {
        var modal = ModalWidget.controlled(visible, onVisibleChange, () -> content.get().materialize());
        if (title != null) modal.title(title);
        if (maxWidth != null) modal.maxWidth(maxWidth);
        if (maxHeight != null) modal.maxHeight(maxHeight);
        if (dismissOnBackdropClick != null) modal.dismissOnBackdropClick(dismissOnBackdropClick);
        if (dismissOnEscape != null) modal.dismissOnEscape(dismissOnEscape);
        if (onCloseRequest != null) modal.onCloseRequest(onCloseRequest);
        if (framed != null) modal.framed(framed);
        if (scrimColor != null) modal.scrimColor(scrimColor);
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
