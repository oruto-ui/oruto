package org.glavo.oruto.spi.storage;

import java.util.List;
import java.util.Objects;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Options controlling {@link StorageCapability#openFilesAsync}.
///
/// @param title Dialog title shown to the user.
/// @param filters Optional extension filters; empty permits all files.
/// @param allowMultiple Whether the user may select more than one file.
/// @param suggestedStartLocation Optional initial folder handle.
@NotNullByDefault
public record StorageOpenOptions(
        String title,
        @Unmodifiable List<FileFilter> filters,
        boolean allowMultiple,
        @Nullable StorageFolder suggestedStartLocation
) {
    /// Validates title and snapshots the filter list.
    public StorageOpenOptions {
        Objects.requireNonNull(title, "title");
        if (title.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog title");
        }
        filters = List.copyOf(filters);
    }

    /// Creates single-file open options with the supplied title and optional filters.
    public static StorageOpenOptions of(String title, FileFilter... filters) {
        return new StorageOpenOptions(title, List.of(filters), false, null);
    }

    /// Creates multi-file open options with the supplied title and optional filters.
    public static StorageOpenOptions multiple(String title, FileFilter... filters) {
        return new StorageOpenOptions(title, List.of(filters), true, null);
    }
}
