package org.glavo.oruto.widgets.filechooser.tests;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.OperationCancelledException;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.widgets.filechooser.FileEntry;
import org.glavo.oruto.widgets.filechooser.FilePlace;
import org.glavo.oruto.widgets.filechooser.FilePlaceKind;
import org.glavo.oruto.widgets.filechooser.LocalFileSystemSource;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link LocalFileSystemSource} metadata extraction, multi-dot filtering, jail safety, and cancellation.
@NotNullByDefault
final class LocalFileSystemSourceTest {
    /// Lists files and directories, extracts metadata, and matches multi-dot filter extensions.
    @Test void listsMetadataAndMultiDotFilters(@TempDir Path tempDir) throws IOException {
        Path sub = Files.createDirectory(tempDir.resolve("docs"));
        Path archive = Files.writeString(tempDir.resolve("backup.tar.gz"), "compressed");
        Path hidden = Files.writeString(tempDir.resolve(".env"), "SECRET=1");

        var source = LocalFileSystemSource.rooted(tempDir);
        var entries = source.listDirectory(tempDir, new CancellationSource().token());
        assertEquals(3, entries.size());

        FileEntry dirEntry = entries.stream().filter(e -> e.name().equals("docs")).findFirst().orElseThrow();
        assertTrue(dirEntry.directory());
        assertNull(dirEntry.extension());

        FileEntry archiveEntry = entries.stream().filter(e -> e.name().equals("backup.tar.gz")).findFirst().orElseThrow();
        assertFalse(archiveEntry.directory());
        assertEquals(Files.size(archive), archiveEntry.sizeBytes());
        assertNotNull(archiveEntry.lastModified());
        assertEquals("gz", archiveEntry.extension());

        FileEntry hiddenEntry = entries.stream().filter(e -> e.name().equals(".env")).findFirst().orElseThrow();
        assertTrue(hiddenEntry.hidden());

        var tarGzFilter = new FileFilter("Tarballs", List.of("tar.gz"));
        assertTrue(dirEntry.matchesFilter(tarGzFilter));
        assertTrue(archiveEntry.matchesFilter(tarGzFilter));
        assertFalse(hiddenEntry.matchesFilter(tarGzFilter));
        assertEquals(sub.toAbsolutePath().normalize(), dirEntry.path());
        assertEquals(hidden.toAbsolutePath().normalize(), hiddenEntry.path());
    }

    /// Enforces root containment across parent navigation, creation, input resolution, and directory listing.
    @Test void rootedSourceBlocksJailEscape(@TempDir Path parentDir) throws IOException {
        Path jail = Files.createDirectory(parentDir.resolve("jail"));
        Path nested = Files.createDirectory(jail.resolve("nested"));
        Path outside = Files.createDirectory(parentDir.resolve("outside"));
        Files.writeString(outside.resolve("secret.txt"), "nope");

        var source = LocalFileSystemSource.rooted(jail);
        assertEquals(jail.toAbsolutePath().normalize(), source.defaultDirectory());
        assertEquals(1, source.places().size());
        assertEquals(FilePlaceKind.ROOT, source.places().getFirst().kind());

        assertNull(source.parentOf(jail));
        assertEquals(jail.toAbsolutePath().normalize(), source.parentOf(nested));
        assertNull(source.resolveInput(jail, "../outside"));
        assertNull(source.resolveInput(nested, "../../outside"));
        assertEquals(nested.toAbsolutePath().normalize(), source.resolveInput(jail, "nested"));

        assertFalse(source.exists(outside.resolve("secret.txt")));
        assertThrows(AccessDeniedException.class,
                () -> source.listDirectory(outside, new CancellationSource().token()));
        assertThrows(IllegalArgumentException.class, () -> source.createDirectory(jail, ".."));
        assertThrows(IllegalArgumentException.class, () -> source.createDirectory(jail, "a/b"));
        assertThrows(IllegalArgumentException.class, () -> source.createDirectory(jail, "a\\b"));
        assertThrows(IllegalArgumentException.class, () -> source.createDirectory(jail, "   "));

        Path created = source.createDirectory(jail, "created");
        assertTrue(Files.isDirectory(created));
    }

    /// Honors cooperative cancellation tokens before enumerating directory entries.
    @Test void respectsCancellationToken(@TempDir Path tempDir) throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "a");
        var source = LocalFileSystemSource.create(List.of(
                new FilePlace("tmp", "Temp", tempDir, FilePlaceKind.BOOKMARK)));
        var cancelled = new CancellationSource();
        cancelled.cancel();
        assertThrows(OperationCancelledException.class,
                () -> source.listDirectory(tempDir, cancelled.token()));
    }

    /// Formats byte counts cleanly across binary units.
    @Test void formatsFileSizes() {
        assertEquals("--", FileEntry.formatSize(-1L));
        assertEquals("0 B", FileEntry.formatSize(0L));
        assertEquals("512 B", FileEntry.formatSize(512L));
        assertEquals("1.0 KB", FileEntry.formatSize(1024L));
        assertEquals("1.0 MB", FileEntry.formatSize(1024L * 1024L));
    }
}
