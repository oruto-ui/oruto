package org.glavo.oruto.core.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Application exit policy enforced by {@link WindowManager} as top-level windows close.
@NotNullByDefault
public enum WindowClosePolicy {
    /// Requests event-loop exit after the last managed window has closed.
    EXIT_WHEN_LAST_CLOSED,
    /// Closes all remaining managed windows and requests event-loop exit when the primary window closes.
    EXIT_WHEN_PRIMARY_CLOSED,
    /// Tracks window closures without calling {@code requestExit()}.
    MANUAL,
    /// Follows {@link org.glavo.oruto.spi.host.PlatformBehavior#quitOnLastWindowClosed()} when the last window closes.
    PLATFORM_DEFAULT
}
