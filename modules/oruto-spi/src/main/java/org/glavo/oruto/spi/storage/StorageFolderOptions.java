package org.glavo.oruto.spi.storage;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Options controlling {@link StorageCapability#pickFoldersAsync}.
///
/// @param title Dialog title shown to the user.
/// @param allowMultiple Whether the user may select multiple folders.
/// @param suggestedStartLocation Optional initial folder handle.
@NotNullByDefault
public record StorageFolderOptions(
        String title,
        boolean allowMultiple,
        @Nullable StorageFolder suggestedStartLocation
) {
    /// Validates dialog title text.
    public StorageFolderOptions {
        Objects.requireNonNull(title, "title");
        if (title.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog title");
        }
    }

    /// Creates single-folder picker options with the supplied title.
    public static StorageFolderOptions of(String title) {
        return new StorageFolderOptions(title, false, null);
    }
}
