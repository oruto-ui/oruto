package org.glavo.oruto.theme.material3.component;

import org.jetbrains.annotations.NotNullByDefault;

/// Outcome completing the future returned by {@link M3SnackbarController#show(M3SnackbarRequest)}.
@NotNullByDefault
public enum M3SnackbarResult {
    /// Dismissed via timeout, close icon, replacement, cancellation, or programmatic dismissal.
    DISMISSED,
    /// Dismissed because the user invoked the snackbar's action button.
    ACTION_PERFORMED
}
