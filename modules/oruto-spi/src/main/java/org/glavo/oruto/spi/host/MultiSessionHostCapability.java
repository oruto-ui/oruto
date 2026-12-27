package org.glavo.oruto.spi.host;

import org.glavo.oruto.spi.surface.WindowSurface;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNullByDefault;

/// Hosts an isolated platform and initial window per client. All sessions must finish before
/// the server event loop returns.
@SuppressWarnings("exports")
@NotNullByDefault
public interface MultiSessionHostCapability {
    /// Opens each session on its platform thread and closes the result there on disconnect.
    void setSessionHandler(BiFunction<PlatformHost, WindowSurface, AutoCloseable> handler);

    /// Returns the number of live isolated client sessions.
    int activeSessionCount();
}
