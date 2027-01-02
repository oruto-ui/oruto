package org.glavo.oruto.core.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Reason why {@link WindowManager#requestShutdown(ShutdownReason)} was initiated.
@NotNullByDefault
public enum ShutdownReason {
    /// The last remaining managed window closed under {@link WindowClosePolicy#EXIT_WHEN_LAST_CLOSED}
    /// or {@link WindowClosePolicy#PLATFORM_DEFAULT}.
    LAST_WINDOW_CLOSED,
    /// The primary managed window closed under {@link WindowClosePolicy#EXIT_WHEN_PRIMARY_CLOSED}.
    PRIMARY_WINDOW_CLOSED,
    /// The operating system requested session termination or application quit.
    OS_SESSION_ENDING,
    /// The application or user explicitly requested shutdown.
    EXPLICIT_REQUEST
}
