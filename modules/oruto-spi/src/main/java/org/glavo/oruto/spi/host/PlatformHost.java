package org.glavo.oruto.spi.host;

import org.glavo.oruto.spi.CapabilityProvider;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;

/// Supplies a platform event loop, clock and window factory.
@SuppressWarnings("exports")
@NotNullByDefault
public interface PlatformHost extends CapabilityProvider, AutoCloseable {
    /// Human-readable backend identifier.
    String name();

    /// Event loop shared by the host's windows.
    HostEventLoop eventLoop();

    /// Creates a window on the platform thread.
    WindowSurface createWindow(WindowDescriptor descriptor);

    /// Monotonic time in the host clock domain.
    long nanoTime();

    /// Releases host resources.
    @Override
    void close();
}
