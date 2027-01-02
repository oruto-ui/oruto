package org.glavo.oruto.theme.material3.component;

import java.util.List;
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
import org.jetbrains.annotations.Unmodifiable;

/// Declarative Material Design 3 modal or full-screen dialog spec backed by {@link M3DialogWidget}.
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
    /// Whether full-screen dialog presentation is forced.
    private final boolean fullScreen;
    /// Whether full-screen presentation activates automatically below `600dp`.
    private final boolean adaptiveFullScreen;
    /// Primary trailing top-bar action label in full-screen mode.
    private final String saveLabel;
    /// Optional secondary top-bar action specs in full-screen mode.
    private final @Unmodifiable List<WidgetSpec> topBarActions;

    private M3Dialog(WidgetModifiers modifiers, @Nullable DialogController controller, String title, WidgetSpec body,
                     ReadableBooleanSignal open, Runnable onDismiss,
                     @Nullable WidgetSpec icon, String confirmLabel, @Nullable String cancelLabel,
                     ActionRole confirmRole, @Nullable Runnable onConfirm,
                     @Nullable BooleanSupplier onCloseRequest,
                     boolean fullScreen, boolean adaptiveFullScreen,
                     String saveLabel, List<WidgetSpec> topBarActions) {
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
        this.fullScreen = fullScreen;
        this.adaptiveFullScreen = adaptiveFullScreen;
        this.saveLabel = Objects.requireNonNull(saveLabel, "saveLabel");
        this.topBarActions = List.copyOf(Objects.requireNonNull(topBarActions, "topBarActions"));
    }

    /// Creates a Material 3 dialog spec bound to {@code controller}.
    public static M3Dialog of(DialogController controller, String title, WidgetSpec body) {
        Objects.requireNonNull(controller, "controller");
        return new M3Dialog(WidgetModifiers.EMPTY, controller, title, body,
                controller.isOpenSignal(), () -> controller.setOpen(false),
                null, "OK", "Cancel", ActionRole.PRIMARY, null, null,
                false, false, "Save", List.of());
    }

    /// Creates a controlled Material 3 dialog spec (state-first order matching {@code Dialog.controlled}).
    public static M3Dialog controlled(ReadableBooleanSignal open, Runnable onDismiss, String title, WidgetSpec body) {
        return new M3Dialog(WidgetModifiers.EMPTY, null, title, body, open, onDismiss,
                null, "OK", "Cancel", ActionRole.PRIMARY, null, null,
                false, false, "Save", List.of());
    }

    /// Creates a full-screen Material 3 dialog spec bound to {@code controller}.
    public static M3Dialog fullScreen(DialogController controller, String title, WidgetSpec body) {
        Objects.requireNonNull(controller, "controller");
        return new M3Dialog(WidgetModifiers.EMPTY, controller, title, body,
                controller.isOpenSignal(), () -> controller.setOpen(false),
                null, "Save", "Cancel", ActionRole.PRIMARY, null, null,
                true, false, "Save", List.of());
    }

    /// Creates a controlled full-screen Material 3 dialog spec.
    public static M3Dialog controlledFullScreen(ReadableBooleanSignal open, Runnable onDismiss,
                                                String title, WidgetSpec body) {
        return new M3Dialog(WidgetModifiers.EMPTY, null, title, body, open, onDismiss,
                null, "Save", "Cancel", ActionRole.PRIMARY, null, null,
                true, false, "Save", List.of());
    }

    /// Returns a copy with an optional centered top icon.
    public M3Dialog icon(@Nullable WidgetSpec spec) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, spec,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest,
                fullScreen, adaptiveFullScreen, saveLabel, topBarActions);
    }

    /// Returns a copy configuring confirm and optional cancel button labels.
    public M3Dialog actions(String confirm, @Nullable String cancel) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                Objects.requireNonNull(confirm, "confirm"), cancel, confirmRole, onConfirm, onCloseRequest,
                fullScreen, adaptiveFullScreen, saveLabel, topBarActions);
    }

    /// Returns a copy setting the confirmation button semantic role.
    public M3Dialog confirmRole(ActionRole role) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, Objects.requireNonNull(role, "role"), onConfirm, onCloseRequest,
                fullScreen, adaptiveFullScreen, saveLabel, topBarActions);
    }

    /// Returns a copy registering a confirmation handler.
    public M3Dialog onConfirm(@Nullable Runnable handler) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, handler, onCloseRequest,
                fullScreen, adaptiveFullScreen, saveLabel, topBarActions);
    }

    /// Returns a copy registering a close veto callback.
    public M3Dialog onCloseRequest(@Nullable BooleanSupplier allow) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, allow,
                fullScreen, adaptiveFullScreen, saveLabel, topBarActions);
    }

    /// Returns a copy enabling or disabling forced full-screen presentation.
    public M3Dialog fullScreen(boolean enabled) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest,
                enabled, adaptiveFullScreen, saveLabel, topBarActions);
    }

    /// Returns a copy enabling adaptive presentation (full-screen below `600dp`, centered modal at or above `600dp`).
    public M3Dialog adaptiveFullScreen(boolean enabled) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest,
                fullScreen, enabled, saveLabel, topBarActions);
    }

    /// Returns a copy configuring the trailing primary button label in full-screen mode (default {@code "Save"}).
    public M3Dialog saveLabel(String label) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest,
                fullScreen, adaptiveFullScreen, Objects.requireNonNull(label, "label"), topBarActions);
    }

    /// Returns a copy adding optional secondary action specs to the full-screen top app bar.
    public M3Dialog topBarActions(List<WidgetSpec> actions) {
        return new M3Dialog(modifiers, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest,
                fullScreen, adaptiveFullScreen, saveLabel, List.copyOf(Objects.requireNonNull(actions, "actions")));
    }

    @Override
    protected M3Dialog withModifiers(WidgetModifiers next) {
        return new M3Dialog(next, controller, title, body, open, onDismiss, icon,
                confirmLabel, cancelLabel, confirmRole, onConfirm, onCloseRequest,
                fullScreen, adaptiveFullScreen, saveLabel, topBarActions);
    }

    @Override
    protected Widget createWidget() {
        var dialog = M3DialogWidget.controlled(title, body.materialize(), open, onDismiss)
                .actions(confirmLabel, cancelLabel)
                .confirmRole(confirmRole)
                .fullScreen(fullScreen)
                .adaptiveFullScreen(adaptiveFullScreen)
                .saveLabel(saveLabel);
        if (!topBarActions.isEmpty()) {
            dialog.topBarActions(topBarActions.stream().map(WidgetSpec::materialize).toList());
        }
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
