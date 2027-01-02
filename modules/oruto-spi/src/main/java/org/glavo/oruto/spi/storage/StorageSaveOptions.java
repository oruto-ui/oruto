package org.glavo.oruto.spi.storage;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Options controlling {@link StorageCapability#saveFileAsync}.
///
/// @param title Dialog title shown to the user.
/// @param suggestedFileName Optional default file name.
/// @param defaultExtension Optional extension without leading dot appended when omitted by the user.
/// @param filters Optional extension filters.
/// @param suggestedStartLocation Optional initial folder handle.
/// @param showOverwritePrompt Whether native dialogs should confirm overwriting an existing file.
@NotNullByDefault
public record StorageSaveOptions(
        String title,
        @Nullable String suggestedFileName,
        @Nullable String defaultExtension,
        @Unmodifiable List<FileFilter> filters,
        @Nullable StorageFolder suggestedStartLocation,
        boolean showOverwritePrompt
) {
    /// Validates text fields and snapshots the filter list.
    public StorageSaveOptions {
        Objects.requireNonNull(title, "title");
        if (title.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog title");
        }
        if (suggestedFileName != null && suggestedFileName.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid suggestedFileName");
        }
        if (defaultExtension != null && (defaultExtension.isBlank() || defaultExtension.indexOf(0) >= 0)) {
            throw new IllegalArgumentException("Invalid defaultExtension");
        }
        filters = List.copyOf(filters);
    }

    /// Creates save options with overwrite confirmation enabled.
    public static StorageSaveOptions of(String title, @Nullable String suggestedFileName, FileFilter... filters) {
        return new StorageSaveOptions(title, suggestedFileName, null, List.of(filters), null, true);
    }
}
