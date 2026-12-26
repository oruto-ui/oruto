package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.NotNullByDefault;

/// One streamed frame. Close each region before acquiring another or committing.
@SuppressWarnings("exports")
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

    /// Borrows one transfer buffer, waiting for reuse if necessary. Null indicates invalidation.
    @Nullable SoftwareRegion acquireRegion(IntRect physicalBounds);

    /// Completes all submitted regions once. Null denotes a full redraw and empty denotes no change.
    void commitFrame(@Nullable IntDamageRegion totalPhysicalDamage);

    /// Bytes copied or uploaded in this frame, or zero when unavailable.
    default long lastSyncedBytes() { return 0L; }

    /// Ends this session, invalidating incomplete frame state if uncommitted.
    @Override void close();
}
