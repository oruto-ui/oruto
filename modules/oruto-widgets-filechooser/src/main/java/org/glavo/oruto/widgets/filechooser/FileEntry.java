package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable metadata snapshot describing one entry enumerated by a {@link FileSystemSource}.
@NotNullByDefault
public record FileEntry(
        Path path,
        String name,
        boolean directory,
        boolean hidden,
        boolean symbolicLink,
        boolean readable,
        long sizeBytes,
        @Nullable Instant lastModified,
        @Nullable String extension
) {
    /// Validates non-null path and entry name.
    public FileEntry {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(name, "name");
    }

    /// Returns whether this entry matches {@code filter}; directories always remain visible for navigation.
    public boolean matchesFilter(FileFilter filter) {
        Objects.requireNonNull(filter, "filter");
        if (directory) return true;
        String lower = name.toLowerCase(Locale.ROOT);
        var extensions = filter.extensions();
        for (int i = 0, count = extensions.size(); i < count; i++) {
            if (lower.endsWith("." + extensions.get(i))) {
                return true;
            }
        }
        return false;
    }

    /// Extracts a lowercase trailing extension for non-directory names, or {@code null} when absent.
    public static @Nullable String extractExtension(String name, boolean directory) {
        if (directory) return null;
        int dot = name.lastIndexOf('.');
        if (dot <= 0 || dot == name.length() - 1) return null;
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /// Formats a byte count using compact binary units ({@code B}, {@code KB}, {@code MB}, {@code GB}, {@code TB}).
    public static String formatSize(long bytes) {
        if (bytes < 0L) return "--";
        if (bytes < 1024L) return bytes + " B";
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int idx = -1;
        while (value >= 1024.0 && idx < units.length - 1) {
            value /= 1024.0;
            idx++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[idx]);
    }
}
