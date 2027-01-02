package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// One streamed frame using the single-writer, multi-slot in-flight overlap model.
/// Only one {@link SoftwareRegion} write lease may be open at a time; close or present it before
/// acquiring the next region or committing. Calling {@link SoftwareRegion#present()} transfers read
/// ownership to the host's asynchronous transport/encoder while subsequent {@link #acquireRegion(IntRect)}
/// calls hand out free ping-pong slots, applying backpressure only when all {@link #maxInFlightRegions()}
/// slots are occupied.
@NotNullByDefault
public interface SoftwareRegionSession extends AutoCloseable {
    /// Monotonically increasing identifier on this output.
    long frameId();

    /// Physical frame width.
    int width();

    /// Physical frame height.
    int height();

    /// Stable transfer limits and retention policy for this frame.
    SoftwareRegionConstraints constraints();

    /// Maximum number of presented regions allowed in flight concurrently ({@code 1} for synchronous,
    /// {@code 2+} for ping-pong asynchronous overlap).
    default int maxInFlightRegions() { return constraints().maxInFlightRegions(); }

    /// Borrows the next free transfer slot, applying backpressure only when all slots are in flight.
    /// Returns {@code null} to signal invalidation or temporary unavailability.
    @Nullable SoftwareRegion acquireRegion(IntRect physicalBounds);

    /// Drains all in-flight regions for this frame and emits the frame-completion fence once.
    /// {@code null} denotes a full redraw and an empty region denotes no change.
    void commitFrame(@Nullable IntDamageRegion totalPhysicalDamage);

    /// Drains all in-flight regions for this frame and forwards a display refresh waveform hint
    /// such as e-paper partial, grayscale quality, or full clean.
    default void commitFrame(@Nullable IntDamageRegion totalPhysicalDamage, SoftwareRefreshHint hint) {
        commitFrame(totalPhysicalDamage);
    }

    /// Bytes copied or uploaded in this frame, or zero when unavailable.
    default long lastSyncedBytes() { return 0L; }

    /// Ends this session, draining or invalidating incomplete frame state if uncommitted.
    @Override void close();
}
