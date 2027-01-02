package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Exclusive write lease for a single region. Storage is borrowed until {@link #present()} or {@link #close()}.
@NotNullByDefault
public interface SoftwareRegion extends AutoCloseable {
    /// Physical bounds inside the frame aligned to {@link SoftwareRegionConstraints#alignX()} and
    /// {@link SoftwareRegionConstraints#alignY()} (and at least
    /// {@link SoftwarePixelLayout#requiredXAlignment()} horizontally for sub-byte formats).
    /// Internal splits between oversized regions fall on tile boundaries compatible with those alignments.
    IntRect bounds();

    /// Writable rows starting at the region's top-left pixel.
    MemorySegment pixels();

    /// Byte distance between rows, at least {@link SoftwarePixelLayout#packedRowBytes(int) packedRowBytes(bounds().width())}.
    int strideBytes();

    /// Layout agreed at the start of this frame.
    SoftwarePixelLayout pixelLayout();

    /// Submits once, transferring read ownership of the leased {@link #pixels()} segment to the session's
    /// synchronous or asynchronous transport/encoder. On multi-slot sessions this returns without waiting
    /// for bus, encoder, or network completion while another buffer slot remains free.
    void present();

    /// Ends the lease. After {@link #present()}, this is a no-op; without {@link #present()},
    /// any unwritten or aborted work is discarded and the slot returns to the free pool immediately.
    @Override void close();
}
