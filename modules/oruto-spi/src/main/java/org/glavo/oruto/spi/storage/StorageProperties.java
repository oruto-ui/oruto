package org.glavo.oruto.spi.storage;

import org.jetbrains.annotations.NotNullByDefault;

/// Metadata snapshot for a {@link StorageItem}.
///
/// @param sizeBytes Logical byte length for files, or {@code -1} when unknown or not applicable to folders.
/// @param lastModifiedEpochMillis Last modification time as milliseconds since the Unix epoch, or {@code 0} if unknown.
/// @param readable Whether the item can currently be read.
/// @param writable Whether the item can currently be modified.
@NotNullByDefault
public record StorageProperties(
        long sizeBytes,
        long lastModifiedEpochMillis,
        boolean readable,
        boolean writable
) {
    /// Rejects invalid negative sizes other than the unknown sentinel {@code -1}.
    public StorageProperties {
        if (sizeBytes < -1L) {
            throw new IllegalArgumentException("sizeBytes must be >= -1: " + sizeBytes);
        }
    }
}
