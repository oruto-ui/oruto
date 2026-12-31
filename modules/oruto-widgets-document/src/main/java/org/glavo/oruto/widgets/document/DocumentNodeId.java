package org.glavo.oruto.widgets.document;

import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;

/// Stable monotonic identity assigned to each structural block, row, and cell in a {@link RichDocument}.
///
/// Unmodified blocks keep their {@link DocumentNodeId} across transactions so downstream layout caches
/// can reuse previously shaped results in constant time.
@NotNullByDefault
public record DocumentNodeId(long value) {
    /// Process-wide monotonic identifier generator starting at 1.
    private static final AtomicLong GENERATOR = new AtomicLong(1L);

    /// Validates that {@code value} is positive.
    public DocumentNodeId {
        if (value <= 0L) {
            throw new IllegalArgumentException("DocumentNodeId must be positive: " + value);
        }
    }

    /// Allocates a fresh unique {@link DocumentNodeId}.
    public static DocumentNodeId next() {
        return new DocumentNodeId(GENERATOR.getAndIncrement());
    }
}
