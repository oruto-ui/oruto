package org.glavo.oruto.spi.controller;

import java.util.Set;
import org.glavo.oruto.spi.host.HostEventLoop;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Optional controller driver discovered by service loading.
@NotNullByDefault
public interface ControllerProvider {
    /// Stable backend identifier.
    String id();
    /// Higher priorities take precedence.
    int priority();
    /// Whether this provider can run here.
    boolean isAvailable();
    /// Whether the provider replaces native controller input.
    default boolean suppressesOsDrivers() { return false; }
    /// Device categories reported by this provider.
    default @Unmodifiable Set<ControllerKind> supportedKinds() { return Set.of(ControllerKind.GAMEPAD); }
    /// Native device categories displaced when this provider is active.
    default @Unmodifiable Set<ControllerKind> suppressedNativeKinds() {
        return suppressesOsDrivers() ? supportedKinds() : Set.of();
    }
    /// Binds to the host event loop.
    ControllerCapability create(HostEventLoop eventLoop);
}
