package org.glavo.oruto.spi.surface;

import org.glavo.oruto.spi.CapabilityProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// A host-managed presentation target.
@SuppressWarnings("exports")
@NotNullByDefault
public interface Surface extends CapabilityProvider, AutoCloseable {
    /// Replaces the platform-thread listener or detaches it with null.
    default void setEventListener(@Nullable SurfaceEventListener listener) {}

    /// Stable logical identity.
    long surfaceId();

    /// Incarnation used to reject stale events and feedback.
    long surfaceGeneration();

    /// Current presentation availability.
    SurfaceLifecycleState lifecycleState();

    /// Current geometry and device scale.
    SurfaceMetrics metrics();

    /// Updates presentation scheduling.
    void setFramePacing(FramePacingConfig config);

    /// Requests a scheduling opportunity for pending work.
    void requestWakeup();

    /// Retires the target.
    @Override
    void close();
}
