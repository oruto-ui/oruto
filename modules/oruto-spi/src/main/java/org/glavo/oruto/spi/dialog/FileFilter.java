package org.glavo.oruto.spi.dialog;

import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Named group of plain file extensions without a leading dot.
@NotNullByDefault
public record FileFilter(String description, @Unmodifiable List<String> extensions) {
    /// Normalizes case and excludes wildcard and path syntax.
    public FileFilter {
        if (description.isBlank() || description.indexOf(0) >= 0 || extensions.isEmpty()) {
            throw new IllegalArgumentException("Empty or invalid file filter");
        }
        extensions = extensions.stream().map(extension -> {
            String suffix = extension.strip().toLowerCase(Locale.ROOT);
            if (!suffix.matches("[a-z0-9][a-z0-9_+-]*(\\.[a-z0-9][a-z0-9_+-]*)*")) {
                throw new IllegalArgumentException("Invalid extension: " + extension);
            }
            return suffix;
        }).distinct().toList();
    }
}
