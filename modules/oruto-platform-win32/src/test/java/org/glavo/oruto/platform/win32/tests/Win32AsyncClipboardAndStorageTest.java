package org.glavo.oruto.platform.win32.tests;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.platform.win32.internal.Win32Clipboard;
import org.glavo.oruto.platform.win32.internal.Win32Storage;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for Win32 lazy multi-item clipboard transfers and {@link Win32Storage} mappings.
@NotNullByDefault
final class Win32AsyncClipboardAndStorageTest {
    /// Verifies format enumeration never triggers lazy readers and CF_HDROP exposes multi-file StorageItems.
    @Test
    void lazyClipboardAndHDropFileItems(@TempDir Path tempDir) throws Exception {
        Path fileA = tempDir.resolve("a.txt");
        Path fileB = tempDir.resolve("b.txt");
        Files.writeString(fileA, "alpha", StandardCharsets.UTF_8);
        Files.writeString(fileB, "beta", StandardCharsets.UTF_8);

        var reads = new AtomicInteger();
        var formats = new LinkedHashMap<String, Integer>();
        formats.put(DataTransfer.TEXT_PLAIN, 13);
        formats.put(DataTransfer.TEXT_HTML, 0xC100);

        try (var transfer = Win32Clipboard.buildLazyTransfer(formats, List.of(fileA, fileB), mime -> {
            reads.incrementAndGet();
            return CompletableFuture.completedFuture(("payload:" + mime).getBytes(StandardCharsets.UTF_8));
        })) {
            assertEquals(3, transfer.items().size());
            assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML, DataTransfer.TEXT_URI_LIST),
                    transfer.mimeTypes());
            assertEquals(0, reads.get());

            assertEquals("payload:" + DataTransfer.TEXT_PLAIN, transfer.readTextAsync().join());
            assertEquals(1, reads.get());

            @Nullable StorageItem itemA = transfer.items().get(1).tryAsStorageItemAsync().join();
            assertInstanceOf(StorageFile.class, itemA);
            assertEquals(fileA.toAbsolutePath().normalize(), itemA.tryGetLocalPath().orElseThrow());
            assertEquals(1, reads.get());
        }
    }

    /// Verifies Win32 known folder GUID/CSIDL mappings and temp-dir streaming storage operations.
    @Test
    void knownFolderMappingsAndStorageRoundTrip(@TempDir Path tempDir) throws Exception {
        for (WellKnownFolder folder : WellKnownFolder.values()) {
            assertNotNull(Win32Storage.knownFolderGUID(folder));
        }
        assertEquals(0x0010, Win32Storage.legacyCSIDL(WellKnownFolder.DESKTOP));
        assertEquals(-1, Win32Storage.legacyCSIDL(WellKnownFolder.DOWNLOADS));

        FileDialogCapability mockDialogs = (owner, req) -> CompletableFuture.completedFuture(List.of(tempDir.resolve("picked.txt")));
        var storage = new Win32Storage(mockDialogs);
        assertTrue(storage.canOpenFiles());
        assertTrue(storage.canSaveFiles());
        assertTrue(storage.canPickFolders());
        assertTrue(storage.canBookmark());

        var file = storage.wrapFile(tempDir.resolve("picked.txt"));
        try (var out = file.openWriteAsync(StorageWriteMode.TRUNCATE).join()) {
            out.write("win32-stream".getBytes(StandardCharsets.UTF_8));
        }
        try (var in = file.openReadAsync().join()) {
            assertEquals("win32-stream", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
