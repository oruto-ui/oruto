package org.glavo.oruto.widgets.filechooser;

import java.nio.file.Path;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable quick-access directory bookmark exposed by a {@link FileSystemSource}.
@NotNullByDefault
public record FilePlace(String id, String label, Path path, FilePlaceKind kind) {
    /// Validates required identifiers, label, path, and kind.
    public FilePlace {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(kind, "kind");
        if (id.isBlank()) throw new IllegalArgumentException("FilePlace id must not be blank");
        if (label.isBlank()) throw new IllegalArgumentException("FilePlace label must not be blank");
    }
}
