package org.glavo.oruto.spi.dialog;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Path-independent options for saving or downloading a byte payload.
@NotNullByDefault
@SuppressWarnings("exports")
public record FileSaveRequest(
        String title,
        String suggestedFileName,
        String mimeType,
        @Unmodifiable List<FileFilter> filters) {
    /// Validates text fields and snapshots the filter list.
    public FileSaveRequest {
        Objects.requireNonNull(title, "title");
        if (title.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog title");
        }
        Objects.requireNonNull(suggestedFileName, "suggestedFileName");
        if (suggestedFileName.isBlank() || suggestedFileName.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid suggestedFileName");
        }
        Objects.requireNonNull(mimeType, "mimeType");
        if (mimeType.isBlank() || mimeType.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid mimeType");
        }
        filters = List.copyOf(filters);
    }

    /// Creates a save request with the given name, media type, and optional filters.
    public static FileSaveRequest of(String title, String suggestedFileName, String mimeType, FileFilter... filters) {
        return new FileSaveRequest(title, suggestedFileName, mimeType, List.of(filters));
    }
}
