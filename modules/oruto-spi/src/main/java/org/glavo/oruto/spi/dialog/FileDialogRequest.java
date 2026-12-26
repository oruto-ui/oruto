package org.glavo.oruto.spi.dialog;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable selection options with optional directory and suggested file name.
@NotNullByDefault
public record FileDialogRequest(FileDialogMode mode, String title, @Nullable Path initialDirectory,
                                @Nullable String defaultFileName, @Unmodifiable List<FileFilter> filters) {
    /// Rejects embedded nulls in native strings.
    public FileDialogRequest {
        Objects.requireNonNull(mode);
        if (title.indexOf(0) >= 0 || defaultFileName != null && defaultFileName.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog text");
        }
        filters = List.copyOf(filters);
    }

    /// Selects one existing file.
    public static FileDialogRequest open(String title, FileFilter... filters) {
        return new FileDialogRequest(FileDialogMode.OPEN_FILE, title, null, null, List.of(filters));
    }

    /// Selects a save destination.
    public static FileDialogRequest save(String title, String name, FileFilter... filters) {
        return new FileDialogRequest(FileDialogMode.SAVE_FILE, title, null, name, List.of(filters));
    }
}
