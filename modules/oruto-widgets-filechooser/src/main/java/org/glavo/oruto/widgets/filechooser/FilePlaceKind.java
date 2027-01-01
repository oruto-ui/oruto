package org.glavo.oruto.widgets.filechooser;

import org.jetbrains.annotations.NotNullByDefault;

/// Category of a quick-access location shown in the file chooser sidebar or compact switcher.
@NotNullByDefault
public enum FilePlaceKind {
    /// Current user's home directory.
    HOME,
    /// Desktop folder.
    DESKTOP,
    /// Documents folder.
    DOCUMENTS,
    /// Downloads folder.
    DOWNLOADS,
    /// Pictures folder.
    PICTURES,
    /// Mounted drive, filesystem root, or external volume.
    VOLUME,
    /// Application-supplied bookmark.
    BOOKMARK,
    /// Jailed root directory in sandboxed mode.
    ROOT
}
