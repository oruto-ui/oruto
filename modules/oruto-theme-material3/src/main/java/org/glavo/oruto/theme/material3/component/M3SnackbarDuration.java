package org.glavo.oruto.theme.material3.component;

import java.time.Duration;
import org.jetbrains.annotations.NotNullByDefault;

/// Standard Material Design 3 snackbar auto-dismiss durations.
@NotNullByDefault
public enum M3SnackbarDuration {
    /// Short snackbar timeout (`4s`).
    SHORT(Duration.ofSeconds(4)),
    /// Long snackbar timeout (`10s`).
    LONG(Duration.ofSeconds(10)),
    /// Persistent snackbar requiring explicit dismissal or action.
    INDEFINITE(Duration.ZERO);

    /// Underlying timeout duration (`Duration.ZERO` disables auto-dismiss).
    private final Duration duration;

    /// Constructs a duration enum constant.
    M3SnackbarDuration(Duration duration) {
        this.duration = duration;
    }

    /// Returns the underlying {@link Duration}, or {@link Duration#ZERO} for {@link #INDEFINITE}.
    public Duration duration() {
        return duration;
    }
}
