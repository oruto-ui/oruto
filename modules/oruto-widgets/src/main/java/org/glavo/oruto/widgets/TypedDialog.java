package org.glavo.oruto.widgets;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable declarative specification for an asynchronous typed multi-role {@link DialogWidget}.
@NotNullByDefault
public final class TypedDialog<R extends @Nullable Object>
        extends AbstractWidgetSpec<TypedDialog<R>> {
    /// Formal async transactional controller.
    private final TypedDialogController<R> controller;
    /// Dialog heading text.
    private final String title;
    /// Dialog body spec.
    private final WidgetSpec body;
    /// Ordered multi-role dialog actions.
    private final @Unmodifiable List<DialogAction<R>> actions;
    /// Optional explicit cancel auto-focus override.
    private final @Nullable Boolean autoFocusCancel;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private TypedDialog(
            WidgetModifiers modifiers,
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            List<DialogAction<R>> actions,
            @Nullable Boolean autoFocusCancel,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        super(modifiers);
        this.controller = Objects.requireNonNull(controller, "controller");
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        this.autoFocusCancel = autoFocusCancel;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a typed dialog spec bound to {@code controller}.
    public static <R extends @Nullable Object> TypedDialog<R> of(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            List<DialogAction<R>> actions
    ) {
        return new TypedDialog<>(WidgetModifiers.EMPTY, controller, title, body, actions, null, null);
    }

    /// Creates a typed dialog spec bound to {@code controller} with varargs actions.
    @SafeVarargs
    public static <R extends @Nullable Object> TypedDialog<R> of(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            DialogAction<R>... actions
    ) {
        return new TypedDialog<>(WidgetModifiers.EMPTY, controller, title, body,
                List.of(actions), null, null);
    }

    @Override
    protected TypedDialog<R> withModifiers(WidgetModifiers next) {
        return new TypedDialog<>(next, controller, title, body, actions, autoFocusCancel, onCloseRequest);
    }

    /// Returns a copy overriding initial focus on the cancel button.
    public TypedDialog<R> autoFocusCancel(boolean enabled) {
        return new TypedDialog<>(modifiers, controller, title, body, actions, enabled, onCloseRequest);
    }

    /// Returns a copy registering the dismissal veto callback.
    public TypedDialog<R> onCloseRequest(BooleanSupplier allow) {
        return new TypedDialog<>(modifiers, controller, title, body, actions,
                autoFocusCancel, Objects.requireNonNull(allow, "allow"));
    }

    @Override
    @SuppressWarnings("unchecked")
    protected Widget createWidget() {
        var dialog = DialogWidget.controlled(title, body.materialize(), controller.isOpenSignal(),
                        controller::setOpenFromDialog)
                .buttonBar(actions);
        dialog.onTypedResult(result -> controller.completeFromAction((R) result));
        if (autoFocusCancel != null) dialog.autoFocusCancel(autoFocusCancel);
        if (onCloseRequest != null) dialog.onCloseRequest(onCloseRequest);
        dialog.attachMountEffect(scope -> {
            var mountId = controller.attach(dialog, dialog::canClose);
            scope.onDispose(() -> controller.detach(dialog, mountId));
        });
        return dialog;
    }
}
