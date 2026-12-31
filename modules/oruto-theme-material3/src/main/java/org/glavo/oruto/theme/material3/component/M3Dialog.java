package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.widgets.DialogController;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 modal dialog spec backed by {@link M3DialogWidget} and {@code DialogWidget}.
@NotNullByDefault
public final class M3Dialog extends AbstractWidgetSpec<M3Dialog> {
    /// Optional formal dialog controller.
    private final @Nullable DialogController controller;
    /// Dialog headline title.
    private final String title;
    /// Dialog body spec.
    private final WidgetSpec body;
    /// Controlled open signal.
    private final ReadableBooleanSignal open;
    /// Dismissal callback.
    private final Runnable onDismiss;
    /// Optional centered top icon spec.
    private final @Nullable WidgetSpec icon;
    /// Confirm button label.
    private final String confirmLabel;
    /// Optional cancel button label.
    private final @Nullable String cancelLabel;
    /// Confirmation semantic role.
    private final ActionRole confirmRole;
    /// Optional confirmation callback.
    private final @Nullable Runnable onConfirm;
    /// Optional close veto predicate.
    private final @Nullable BooleanSupplier onCloseRequest;

    private M3Dialog(WidgetModifiers modifiers, @Nullable DialogController controller, String title, WidgetSpec body,
                     ReadableBooleanSignal open, Runnable onDismiss,
                     @Nullable WidgetSpec icon, String confirmLabel, @Nullable String cancelLabel,
                     ActionRole confirmRole, @Nullable Runnable onConfirm,
                     @Nullable BooleanSupplier onCloseRequest) {
        super(modifiers);
        this.controller = controller;
        this.title = Objects.requireNonNull(title, "title");
        this.body = Objects.requireNonNull(body, "body");
        this.open = Objects.requireNonNull(open, "open");
        this.onDismiss = Objects.requireNonNull(onDismiss, "onDismiss");
        this.icon = icon;
        this.confirmLabel = Objects.requireNonNull(confirmLabel, "confirmLabel");
        this.cancelLabel = cancelLabel;
        this.confirmRole = Objects.requireNonNull(confirmRole, "confirmRole");
        this.onConfirm = onConfirm;
        this.onCloseRequest = onCloseRequest;
    }

    /// Creates a Material 3 dialog spec bound to {@code controller}.
    public static M3Dialog of(DialogController controller, String title, WidgetSpec body) {
        Objects.requireNonNull(controller, "controller");
        return new M3Dialog(WidgetModifiers.EMPTY, controller, title, body,
                controller.isOpenSignal(), () -> controller.setOpen(false),
                null, "OK", "Cancel", ActionRole.PRIMARY, null, null);
    }

    /// Creates a controlled Material 3 dialog spec (state-first order matching {@code Dialog.controlled}).
    public static M3Dialog controlled(ReadableBooleanSignal open, Runnable onDismiss, String title, WidgetSpec body) {
        return new M3Dialog(WidgetModifiers.EMPTY, null, title, body, open, onDismiss,
                null, "OK", "Cancel", ActionRole.PRIMARY, null, null);
    }

    /// Returns a copy with an optional centered top icon.
    public M3Dialog icon(@Nullable WidgetSpec spec) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, spec,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest);
    }

    /// Returns a copy configuring confirm and optional cancel button labels.
    public M3Dialog actions(String confirm, @Nullable String cancel) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                Objects.requireNonNull(confirm, "confirm"), cancel, confirmRole, onConfirm, onCloseRequest);
    }

    /// Returns a copy setting the confirmation button semantic role.
    public M3Dialog confirmRole(ActionRole role) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, Objects.requireNonNull(role, "role"), onConfirm, onCloseRequest);
    }

    /// Returns a copy registering a confirmation handler.
    public M3Dialog onConfirm(@Nullable Runnable handler) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, handler, onCloseRequest);
    }

    /// Returns a copy registering a close veto callback.
    public M3Dialog onCloseRequest(@Nullable BooleanSupplier allow) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, allow);
    }

    @Override
    protected M3Dialog withModifiers(WidgetModifiers next) {
        return new M3Dialog(next, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest);
    }

    @Override
    protected Widget createWidget() {
        var dialog = M3DialogWidget.controlled(title, body.materialize(), open, onDismiss)
                .actions(confirmLabel, cancelLabel)
                .confirmRole(confirmRole);
        if (icon != null) dialog.icon(icon.materialize());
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
