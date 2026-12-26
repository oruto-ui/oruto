package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.*;
/// Detaches a retired graphics API without replacing the top-level window.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface PresentationSurfaceResetCapability {
    /// Refreshes the native target after all old presentation resources have closed.
    boolean resetPresentationSurface();

    /// Services synchronous native requests while the platform thread waits for a presenter.
    default void servicePresentationRequests() {}
}
