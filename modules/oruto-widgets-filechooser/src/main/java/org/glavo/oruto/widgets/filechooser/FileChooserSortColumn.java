package org.glavo.oruto.widgets.filechooser;

import org.jetbrains.annotations.NotNullByDefault;

/// Sortable columns displayed by {@link FileChooserWidget}.
@NotNullByDefault
public enum FileChooserSortColumn {
    /// Lexicographic case-insensitive entry name.
    NAME,
    /// File byte size (directories sort ahead of files regardless of direction).
    SIZE,
    /// Last modification timestamp.
    MODIFIED,
    /// Lowercase trailing file extension.
    TYPE
}
