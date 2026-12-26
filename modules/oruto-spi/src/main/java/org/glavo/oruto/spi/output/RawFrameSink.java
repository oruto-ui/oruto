package org.glavo.oruto.spi.output;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.IntRect;
import java.lang.foreign.MemorySegment;

/// Synchronous top-down pixel stream.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface RawFrameSink {
    /// Pixels are borrowed only during this call. Copy for retention. Null damage denotes the entire frame.
    void onFrame(long frameId, int width, int height, int strideBytes, boolean bgraOrder,
                 MemorySegment pixels, @Nullable IntRect physicalDamage);
}
