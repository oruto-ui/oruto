package org.glavo.oruto.widgets.spec;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.widgets.Dialog;
import org.glavo.oruto.widgets.DialogAction;
import org.glavo.oruto.widgets.DialogController;
import org.glavo.oruto.widgets.TypedDialogController;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link Dialog}.
///
/// Supports both {@link DialogController}-backed and externally controlled visibility sharing a
/// single authoritative {@link ReadableBooleanSignal}.
@NotNullByDefault
public final class DialogSpec extends AbstractWidgetSpec<DialogSpec> {
    /// Optional formal controller.
    private final @Nullable DialogController controller;
    /// Authoritative visibility source.
    private final ReadableBooleanSignal visible;
    /// Visibility change callback.
    private final Consumer<Boolean> onVisibleChange;
    /// Dialog heading text.
    private final String title;
    /// Dialog body spec.
    private final WidgetSpec body;
    /// Optional confirm label.
    private final @Nullable String confirmLabel;
    /// Optional cancel label.
    private final @Nullable String cancelLabel;
    /// Optional confirm action role.
    private final @Nullable ActionRole confirmRole;
    /// Optional explicit cancel auto-focus override.
    private final @Nullable Boolean autoFocusCancel;
    /// Optional confirm callback.
    private final @Nullable Runnable onConfirm;
    /// Optional close veto callback.
    private final @Nullable BooleanSupplier onCloseRequest;

    /// Full immutable constructor.
    private DialogSpec(
            WidgetModifiers modifiers,
            @Nullable DialogController controller,
            ReadableBooleanSignal visible,
            Consumer<Boolean> onVisibleChange,
            String title,
            WidgetSpec body,
            @Nullable String confirmLabel,
            @Nullable String cancelLabel,
            @Nullable ActionRole confirmRole,
            @Nullable Boolean autoFocusCancel,
            @Nullable Runnable onConfirm,
            @Nullable BooleanSupplier onCloseRequest
    ) {
        super(modifiers);
        this.controller = controller;
        this.visible = Objects.requireNonNull(visible, "visible");
        this.onVisibleChange = Objects.requireNonNull(onVisibleChange, "onVisibleChange");
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.confirmLabel = confirmLabel;
        this.cancelLabel = cancelLabel;
        this.confirmRole = confirmRole;
        this.autoFocusCancel = autoFocusCancel;
        this.onConfirm = onConfirm;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a dialog spec bound to {@code controller}.
    public static DialogSpec of(DialogController controller, String title, WidgetSpec body) {
        Objects.requireNonNull(controller, "controller");
        return new DialogSpec(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, title, body, null, null, null, null, null, null);
    }

    /// Creates a controlled dialog spec driven by external visibility state.
    public static DialogSpec controlled(ReadableBooleanSignal visible, Consumer<Boolean> onVisibleChange,
                                        String title, WidgetSpec body) {
        return new DialogSpec(WidgetModifiers.EMPTY, null, visible, onVisibleChange,
                title, body, null, null, null, null, null, null);
    }

    /// Creates an asynchronous typed multi-role dialog spec backed by {@code controller}.
    public static <R extends @Nullable Object> TypedDialogSpec<R> typed(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            List<DialogAction<R>> actions
    ) {
        return TypedDialogSpec.of(controller, title, body, actions);
    }

    /// Creates an asynchronous typed multi-role dialog spec backed by {@code controller}.
    @SafeVarargs
    public static <R extends @Nullable Object> TypedDialogSpec<R> typed(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            DialogAction<R>... actions
    ) {
        return TypedDialogSpec.of(controller, title, body, List.of(actions));
    }

    @Override
    protected DialogSpec withModifiers(WidgetModifiers next) {
        return new DialogSpec(next, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel, onConfirm, onCloseRequest);
    }

    /// Returns a copy customizing confirm and cancel button labels.
    public DialogSpec actions(String confirmLabel, String cancelLabel) {
        return new DialogSpec(modifiers, controller, visible, onVisibleChange, title, body,
                Objects.requireNonNull(confirmLabel, "confirmLabel"),
                Objects.requireNonNull(cancelLabel, "cancelLabel"),
                confirmRole, autoFocusCancel, onConfirm, onCloseRequest);
    }

    /// Returns a copy setting the confirmation button role.
    public DialogSpec confirmRole(ActionRole role) {
        return new DialogSpec(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, Objects.requireNonNull(role, "role"),
                autoFocusCancel, onConfirm, onCloseRequest);
    }

    /// Returns a copy overriding initial focus on cancel.
    public DialogSpec autoFocusCancel(boolean enabled) {
        return new DialogSpec(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, enabled, onConfirm, onCloseRequest);
    }

    /// Returns a copy registering the confirm callback.
    public DialogSpec onConfirm(Runnable action) {
        return new DialogSpec(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel,
                Objects.requireNonNull(action, "action"), onCloseRequest);
    }

    /// Returns a copy registering the dismissal veto callback.
    public DialogSpec onCloseRequest(BooleanSupplier allow) {
        return new DialogSpec(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel,
                onConfirm, Objects.requireNonNull(allow, "allow"));
    }

    @Override
    protected Widget createWidget() {
        var dialog = Dialog.controlled(title, body.materialize(), visible, onVisibleChange);
        if (confirmLabel != null && cancelLabel != null) dialog.actions(confirmLabel, cancelLabel);
        if (confirmRole != null) dialog.confirmRole(confirmRole);
        if (autoFocusCancel != null) dialog.autoFocusCancel(autoFocusCancel);
        if (onConfirm != null) dialog.onConfirm(onConfirm);
        if (onCloseRequest != null) dialog.onCloseRequest(onCloseRequest);
        if (controller != null) {
            var ctrl = controller;
            dialog.attachMountEffect(scope -> {
                var mountId = ctrl.attach(dialog, dialog::close);
                scope.onDispose(() -> ctrl.detach(dialog, mountId));
            });
        }
        return dialog;
    }
}
