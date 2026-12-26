package org.glavo.oruto.spi.session;

import org.glavo.oruto.spi.resource.ResourceKey;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Session-ordered notification retained even when visual frames are skipped.
@SuppressWarnings("exports")
@NotNullByDefault
public record ReliableRecord(long sequenceNumber, ReliableRecordKind kind, long commitVersion,
                             @Nullable ResourceKey resourceKey, @Nullable String payload) {
    /// Accepts nonnegative sequence and commit numbers.
    public ReliableRecord {
        Objects.requireNonNull(kind);
        if (sequenceNumber < 0 || commitVersion < 0) {
            throw new IllegalArgumentException("Negative sequence or commit version");
        }
    }
}
