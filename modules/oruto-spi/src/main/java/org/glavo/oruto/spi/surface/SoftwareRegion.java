package org.glavo.oruto.spi.surface;

import org.glavo.oruto.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Exclusive write lease for a single region. Storage is borrowed until presentation or close.
@SuppressWarnings("exports")
@NotNullByDefault
public interface SoftwareRegion extends AutoCloseable {
    /// Physical bounds inside the frame with a 32-pixel aligned origin.
    IntRect bounds();

    /// Writable rows starting at the region's top-left pixel.
    MemorySegment pixels();

    /// Byte distance between rows, at least the packed row size.
    int strideBytes();

    /// Layout agreed at the start of this frame.
    SoftwarePixelLayout pixelLayout();

    /// Submits once. The session manages storage reuse after asynchronous transfers.
    void present();

    /// Ends the lease and discards any unsubmitted writes.
    @Override void close();
}
