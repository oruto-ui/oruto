package org.glavo.oruto.spi.resource;

import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;

/// A queue belongs to exactly one device incarnation.
@NotNullByDefault
public record QueueKey(long deviceGeneration, int queueId) {
    /// Process-wide monotonic device generation allocator preventing collisions across GPU backends.
    private static final AtomicLong NEXT_GENERATION = new AtomicLong(1L);

    /// Requires a positive generation and a nonnegative queue number.
    public QueueKey {
        if (deviceGeneration <= 0 || queueId < 0) {
            throw new IllegalArgumentException("Invalid device generation or queue number");
        }
    }

    /// Allocates a globally unique positive device generation identifier.
    public static long nextGeneration() {
        return NEXT_GENERATION.getAndIncrement();
    }
}
