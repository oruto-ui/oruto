package org.glavo.oruto.spi.resource;

import org.jetbrains.annotations.NotNullByDefault;

/// A queue belongs to exactly one device incarnation.
@SuppressWarnings("exports")
@NotNullByDefault
public record QueueKey(long deviceGeneration, int queueId) {
    /// Requires a positive generation and a nonnegative queue number.
    public QueueKey {
        if (deviceGeneration <= 0 || queueId < 0) {
            throw new IllegalArgumentException("Invalid device generation or queue number");
        }
    }
}
