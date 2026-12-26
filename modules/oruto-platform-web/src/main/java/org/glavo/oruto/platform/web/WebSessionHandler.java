package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;

/// Installs a per-tab application on the platform thread.
@NotNullByDefault
@FunctionalInterface
@SuppressWarnings("exports")
public interface WebSessionHandler {
    /// The returned scope closes on disconnect, before the window is released.
    AutoCloseable onSessionOpened(WebPlatformHost host, WindowSurface window);
}
