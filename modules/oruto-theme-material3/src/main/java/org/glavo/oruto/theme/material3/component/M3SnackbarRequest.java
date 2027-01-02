package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable request queued into {@link M3SnackbarController} and displayed by {@link M3SnackbarHostWidget}.
@NotNullByDefault
public record M3SnackbarRequest(
        String message,
        @Nullable String actionLabel,
        boolean dismissible,
        M3SnackbarDuration duration,
        boolean replaceCurrent) {
    /// Validates required request fields.
    public M3SnackbarRequest {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(duration, "duration");
    }

    /// Creates a short non-dismissible snackbar request without an action.
    public static M3SnackbarRequest of(String message) {
        return new M3SnackbarRequest(message, null, false, M3SnackbarDuration.SHORT, false);
    }

    /// Creates an indefinite snackbar request with an action label.
    public static M3SnackbarRequest of(String message, String actionLabel) {
        return new M3SnackbarRequest(message, Objects.requireNonNull(actionLabel, "actionLabel"),
                false, M3SnackbarDuration.INDEFINITE, false);
    }

    /// Returns a copy with an updated optional action label.
    public M3SnackbarRequest actionLabel(@Nullable String label) {
        return new M3SnackbarRequest(message, label, dismissible, duration, replaceCurrent);
    }

    /// Returns a copy toggling the trailing close icon button.
    public M3SnackbarRequest dismissible(boolean enabled) {
        return new M3SnackbarRequest(message, actionLabel, enabled, duration, replaceCurrent);
    }

    /// Returns a copy selecting the auto-dismiss duration policy.
    public M3SnackbarRequest duration(M3SnackbarDuration value) {
        return new M3SnackbarRequest(message, actionLabel, dismissible,
                Objects.requireNonNull(value, "value"), replaceCurrent);
    }

    /// Returns a copy controlling whether enqueueing immediately replaces the active snackbar.
    public M3SnackbarRequest replaceCurrent(boolean replace) {
        return new M3SnackbarRequest(message, actionLabel, dismissible, duration, replace);
    }
}
