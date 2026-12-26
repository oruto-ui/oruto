package org.glavo.oruto.spi.controller;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.spi.host.HostEventLoop;

/// Optional controller driver discovered by service loading.
@NotNullByDefault
@SuppressWarnings("exports")
public interface ControllerProvider {
    /// Stable backend identifier.
    String id();
    /// Higher priorities take precedence.
    int priority();
    /// Whether this provider can run here.
    boolean isAvailable();
    /// Whether the provider replaces native controller input.
    default boolean suppressesOsDrivers() { return false; }
    /// Binds to the host event loop.
    ControllerCapability create(HostEventLoop eventLoop);
}
