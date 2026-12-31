package org.glavo.oruto.theme.material3.component;

import java.time.Duration;
import java.util.Objects;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.AbstractWidgetSpec;
import org.glavo.oruto.core.spec.WidgetModifiers;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Declarative Material Design 3 snackbar spec backed by {@link M3SnackbarWidget}.
@NotNullByDefault
public final class M3Snackbar extends AbstractWidgetSpec<M3Snackbar> {
    /// Display message.
    private final String message;
    /// Optional action label.
    private final @Nullable String actionLabel;
    /// Optional action callback.
    private final @Nullable Runnable actionHandler;
    /// Optional dismiss icon toggle.
    private final @Nullable Boolean dismissible;
    /// Optional auto-dismiss duration.
    private final @Nullable Duration duration;
    /// Optional dismissal listener.
    private final @Nullable Runnable onDismiss;

    private M3Snackbar(WidgetModifiers modifiers, String message, @Nullable String actionLabel,
                       @Nullable Runnable actionHandler, @Nullable Boolean dismissible,
                       @Nullable Duration duration, @Nullable Runnable onDismiss) {
        super(modifiers);
        this.message = Objects.requireNonNull(message, "message");
        this.actionLabel = actionLabel;
        this.actionHandler = actionHandler;
        this.dismissible = dismissible;
        this.duration = duration;
        this.onDismiss = onDismiss;
    }

    /// Creates a Material 3 snackbar spec presenting {@code message}.
    public static M3Snackbar of(String message) {
        return new M3Snackbar(WidgetModifiers.EMPTY, message, null, null, null, null, null);
    }

    /// Returns a copy adding an inverse-primary action button.
    public M3Snackbar action(String label, Runnable handler) {
        return new M3Snackbar(modifiers, message, Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(handler, "handler"), dismissible, duration, onDismiss);
    }

    /// Returns a copy toggling the trailing close button.
    public M3Snackbar dismissible(boolean enabled) {
        return new M3Snackbar(modifiers, message, actionLabel, actionHandler, enabled, duration, onDismiss);
    }

    /// Returns a copy setting the auto-dismiss timeout.
    public M3Snackbar duration(Duration value) {
        return new M3Snackbar(modifiers, message, actionLabel, actionHandler, dismissible,
                Objects.requireNonNull(value, "value"), onDismiss);
    }

    /// Returns a copy registering a dismissal callback.
    public M3Snackbar onDismiss(@Nullable Runnable handler) {
        return new M3Snackbar(modifiers, message, actionLabel, actionHandler, dismissible, duration, handler);
    }

    @Override
    protected M3Snackbar withModifiers(WidgetModifiers next) {
        return new M3Snackbar(next, message, actionLabel, actionHandler, dismissible, duration, onDismiss);
    }

    @Override
    protected Widget createWidget() {
        var snackbar = M3SnackbarWidget.of(message);
        if (actionLabel != null && actionHandler != null) snackbar.action(actionLabel, actionHandler);
        if (dismissible != null) snackbar.dismissible(dismissible);
        if (duration != null) snackbar.duration(duration);
        if (onDismiss != null) snackbar.onDismiss(onDismiss);
        return snackbar;
    }
}
