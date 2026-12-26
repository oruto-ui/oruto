package org.glavo.oruto.widgets;

import org.jetbrains.annotations.*;
import java.util.Objects;

/// Immutable notification. Zero duration makes the card sticky.
@NotNullByDefault
@SuppressWarnings("exports")
public record ToastRequest(String message, ToastTone tone, @Nullable String actionLabel,
                           @Nullable Runnable onAction, long durationMillis, boolean dismissible) {
    /// Requires paired action fields and a nonnegative lifetime.
    public ToastRequest {
        Objects.requireNonNull(message);
        Objects.requireNonNull(tone);
        if ((actionLabel == null) != (onAction == null) || durationMillis < 0 || durationMillis > Long.MAX_VALUE / 1_000_000)
            throw new IllegalArgumentException("Invalid toast action or duration");
    }

    /// Starts a neutral, dismissible four-second notification.
    public static ToastRequest builder(String message) { return new ToastRequest(message, ToastTone.NEUTRAL, null, null, 4000, true); }
    /// Creates an informational notification.
    public static ToastRequest info(String message) { return builder(message).tone(ToastTone.INFORMATIVE); }
    /// Creates a positive notification.
    public static ToastRequest success(String message) { return builder(message).tone(ToastTone.POSITIVE); }
    /// Creates a warning announced as an alert.
    public static ToastRequest warning(String message) { return builder(message).tone(ToastTone.WARNING); }
    /// Creates a failure announced as an alert.
    public static ToastRequest error(String message) { return builder(message).tone(ToastTone.NEGATIVE); }
    /// Returns a copy with the given urgency.
    public ToastRequest tone(ToastTone value) { return new ToastRequest(message, value, actionLabel, onAction, durationMillis, dismissible); }
    /// Adds a command that dismisses the card when invoked.
    public ToastRequest action(String label, Runnable action) { return new ToastRequest(message, tone, label, action, durationMillis, dismissible); }
    /// Sets the timeout in milliseconds, or zero for a sticky card.
    public ToastRequest durationMillis(long ms) { return new ToastRequest(message, tone, actionLabel, onAction, ms, dismissible); }
    /// Controls the explicit close button.
    public ToastRequest dismissible(boolean value) { return new ToastRequest(message, tone, actionLabel, onAction, durationMillis, value); }
    /// Returns this validated immutable request.
    public ToastRequest build() { return this; }
}
