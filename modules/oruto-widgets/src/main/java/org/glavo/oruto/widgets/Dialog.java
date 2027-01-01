package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ActionRole;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable declarative specification for {@link DialogWidget}.
///
/// Supports both {@link DialogController}-backed and externally controlled visibility sharing a
/// single authoritative {@link ReadableBooleanSignal}.
@NotNullByDefault
public final class Dialog extends AbstractWidgetSpec<Dialog> {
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
    /// Optional explicit surface corner radius override.
    private final @Nullable Float surfaceCornerRadius;

    /// Full immutable constructor.
    private Dialog(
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
            @Nullable BooleanSupplier onCloseRequest,
            @Nullable Float surfaceCornerRadius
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
        this.surfaceCornerRadius = surfaceCornerRadius;
    }

    /// Creates a dialog spec bound to {@code controller}.
    public static Dialog of(DialogController controller, String title, WidgetSpec body) {
        Objects.requireNonNull(controller, "controller");
        return new Dialog(WidgetModifiers.EMPTY, controller, controller.isOpenSignal(),
                controller::setOpen, title, body, null, null, null, null, null, null, null);
    }

    /// Creates a controlled dialog spec driven by external visibility state.
    public static Dialog controlled(ReadableBooleanSignal visible, Consumer<Boolean> onVisibleChange,
                                        String title, WidgetSpec body) {
        return new Dialog(WidgetModifiers.EMPTY, null, visible, onVisibleChange,
                title, body, null, null, null, null, null, null, null);
    }

    /// Creates an asynchronous typed multi-role dialog spec backed by {@code controller}.
    public static <R extends @Nullable Object> TypedDialog<R> typed(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            List<DialogAction<R>> actions
    ) {
        return TypedDialog.of(controller, title, body, actions);
    }

    /// Creates an asynchronous typed multi-role dialog spec backed by {@code controller}.
    @SafeVarargs
    public static <R extends @Nullable Object> TypedDialog<R> typed(
            TypedDialogController<R> controller,
            String title,
            WidgetSpec body,
            DialogAction<R>... actions
    ) {
        return TypedDialog.of(controller, title, body, List.of(actions));
    }

    @Override
    protected Dialog withModifiers(WidgetModifiers next) {
        return new Dialog(next, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel, onConfirm, onCloseRequest, surfaceCornerRadius);
    }

    /// Returns a copy customizing confirm and optional cancel button labels ({@code null} for single-action dialogs).
    public Dialog actions(String confirmLabel, @Nullable String cancelLabel) {
        return new Dialog(modifiers, controller, visible, onVisibleChange, title, body,
                Objects.requireNonNull(confirmLabel, "confirmLabel"),
                cancelLabel,
                confirmRole, autoFocusCancel, onConfirm, onCloseRequest, surfaceCornerRadius);
    }

    /// Returns a copy setting the confirmation button role.
    public Dialog confirmRole(ActionRole role) {
        return new Dialog(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, Objects.requireNonNull(role, "role"),
                autoFocusCancel, onConfirm, onCloseRequest, surfaceCornerRadius);
    }

    /// Returns a copy overriding initial focus on cancel.
    public Dialog autoFocusCancel(boolean enabled) {
        return new Dialog(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, enabled, onConfirm, onCloseRequest, surfaceCornerRadius);
    }

    /// Returns a copy registering the confirm callback.
    public Dialog onConfirm(Runnable action) {
        return new Dialog(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel,
                Objects.requireNonNull(action, "action"), onCloseRequest, surfaceCornerRadius);
    }

    /// Returns a copy registering the dismissal veto callback.
    public Dialog onCloseRequest(BooleanSupplier allow) {
        return new Dialog(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel,
                onConfirm, Objects.requireNonNull(allow, "allow"), surfaceCornerRadius);
    }

    /// Returns a copy overriding the dialog surface corner radius in logical dp.
    public Dialog surfaceCornerRadius(float radius) {
        return new Dialog(modifiers, controller, visible, onVisibleChange, title, body,
                confirmLabel, cancelLabel, confirmRole, autoFocusCancel,
                onConfirm, onCloseRequest, radius);
    }

    @Override
    protected Widget createWidget() {
        var dialog = DialogWidget.controlled(visible, onVisibleChange, title, body.materialize());
        if (confirmLabel != null) dialog.actions(confirmLabel, cancelLabel);
        if (confirmRole != null) dialog.confirmRole(confirmRole);
        if (autoFocusCancel != null) dialog.autoFocusCancel(autoFocusCancel);
        if (onConfirm != null) dialog.onConfirm(onConfirm);
        if (onCloseRequest != null) dialog.onCloseRequest(onCloseRequest);
        if (surfaceCornerRadius != null) dialog.surfaceCornerRadius(surfaceCornerRadius);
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
