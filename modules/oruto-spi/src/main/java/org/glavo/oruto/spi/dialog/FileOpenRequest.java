package org.glavo.oruto.spi.dialog;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Path-independent options for selecting and reading a single file.
@NotNullByDefault
@SuppressWarnings("exports")
public record FileOpenRequest(
        String title,
        @Unmodifiable List<FileFilter> filters,
        @Unmodifiable List<String> mimeTypes,
        int maxBytes) {
    /// Default maximum file size accepted when reading into memory (64 MiB).
    public static final int DEFAULT_MAX_BYTES = 64 * 1024 * 1024;

    /// Validates title, byte limit, filters, and HTML-accept-safe MIME types.
    public FileOpenRequest {
        Objects.requireNonNull(title, "title");
        if (title.indexOf(0) >= 0) {
            throw new IllegalArgumentException("Invalid dialog title");
        }
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        filters = List.copyOf(filters);
        mimeTypes = List.copyOf(mimeTypes.stream().map(FileOpenRequest::validateMimeType).toList());
    }

    /// Rejects blank entries or characters unsafe for comma-delimited HTML `accept` attributes.
    private static String validateMimeType(String mimeType) {
        Objects.requireNonNull(mimeType, "mimeType");
        if (mimeType.isBlank()
                || mimeType.indexOf(0) >= 0
                || mimeType.indexOf(',') >= 0
                || mimeType.indexOf('\r') >= 0
                || mimeType.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Invalid MIME type: " + mimeType);
        }
        return mimeType;
    }

    /// Creates a request using the supplied extension filters and [DEFAULT_MAX_BYTES].
    public static FileOpenRequest of(String title, FileFilter... filters) {
        return new FileOpenRequest(title, List.of(filters), List.of(), DEFAULT_MAX_BYTES);
    }

    /// Returns a copy with the specified MIME media types.
    public FileOpenRequest withMimeTypes(String... mimeTypes) {
        return new FileOpenRequest(title, filters, List.of(mimeTypes), maxBytes);
    }

    /// Returns a copy with the specified maximum payload size in bytes.
    public FileOpenRequest withMaxBytes(int maxBytes) {
        return new FileOpenRequest(title, filters, mimeTypes, maxBytes);
    }
}
