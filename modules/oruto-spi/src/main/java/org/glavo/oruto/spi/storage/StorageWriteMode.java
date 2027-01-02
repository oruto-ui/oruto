package org.glavo.oruto.spi.storage;

import org.jetbrains.annotations.NotNullByDefault;

/// Mode used when opening a {@link StorageFile} for streaming writes.
@NotNullByDefault
public enum StorageWriteMode {
    /// Truncates existing content to zero bytes before writing from offset zero.
    TRUNCATE,
    /// Preserves existing content and appends written bytes at the end of the file.
    APPEND
}
