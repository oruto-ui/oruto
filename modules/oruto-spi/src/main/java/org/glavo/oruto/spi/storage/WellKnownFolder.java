package org.glavo.oruto.spi.storage;

import org.jetbrains.annotations.NotNullByDefault;

/// Standard user-facing directory locations resolvable through {@link StorageCapability#wellKnownFolderAsync}.
@NotNullByDefault
public enum WellKnownFolder {
    /// User's desktop directory.
    DESKTOP,
    /// User's documents directory.
    DOCUMENTS,
    /// User's downloads directory.
    DOWNLOADS,
    /// User's pictures directory.
    PICTURES,
    /// User's music directory.
    MUSIC,
    /// User's videos directory.
    VIDEOS,
    /// User's home directory.
    HOME
}
