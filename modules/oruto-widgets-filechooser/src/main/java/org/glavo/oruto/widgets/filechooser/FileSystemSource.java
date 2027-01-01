package org.glavo.oruto.widgets.filechooser;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.glavo.oruto.base.CancellationToken;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pluggable directory browsing backend consumed by {@link FileChooserWidget}.
///
/// Implementations may wrap local filesystems, sandboxed kiosk roots, archives, remote mounts,
/// or in-memory test fixtures.
@NotNullByDefault
public interface FileSystemSource {
    /// Returns ordered quick-access locations for the sidebar and compact switcher.
    @Unmodifiable List<FilePlace> places();

    /// Returns the default directory opened when no explicit initial directory is supplied.
    Path defaultDirectory();

    /// Enumerates entries inside {@code directory}, honoring {@code cancellation} cooperatively.
    @Unmodifiable List<FileEntry> listDirectory(Path directory, CancellationToken cancellation) throws IOException;

    /// Reports whether an entry exists at {@code path}.
    boolean exists(Path path);

    /// Reports whether {@code path} exists and refers to a directory.
    boolean isDirectory(Path path);

    /// Creates a child directory named {@code name} directly under {@code parent}.
    Path createDirectory(Path parent, String name) throws IOException;

    /// Returns the navigable parent of {@code path}, or {@code null} at a root or jail boundary.
    @Nullable Path parentOf(Path path);

    /// Parses user-entered path text relative to {@code currentDirectory}, returning {@code null} if invalid or out of root.
    @Nullable Path resolveInput(Path currentDirectory, String rawInput);

    /// Reports whether {@code path} lies inside this source's permitted root boundary.
    default boolean isWithinRoot(Path path) {
        return true;
    }
}
