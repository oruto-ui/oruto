package org.glavo.oruto.image.spi;

import org.glavo.oruto.image.DecodeStepResult;
import org.glavo.oruto.image.ImageHeader;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-consumer decoder driven by cumulative input prefixes.
@SuppressWarnings("exports")
@NotNullByDefault
public interface IncrementalDecodeSession extends AutoCloseable {
    /// Borrows the entire prefix until the next update or close. The final update seals input.
    void updateData(MemorySegment prefix, boolean endOfStream);

    /// Advances by one event. Returned frames belong to the caller.
    DecodeStepResult stepDecode();

    /// Returns metadata once ready.
    @Nullable ImageHeader header();

    /// Releases session resources.
    @Override
    void close();
}
