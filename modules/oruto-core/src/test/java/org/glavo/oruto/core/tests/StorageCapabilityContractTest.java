package org.glavo.oruto.core.tests;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.glavo.oruto.core.host.HostStorage;
import org.glavo.oruto.core.host.InMemoryStorageCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.spi.storage.LocalStorageCapability;
import org.glavo.oruto.spi.storage.StorageCapability;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Contract tests shared across {@link LocalStorageCapability} and {@link InMemoryStorageCapability}.
@NotNullByDefault
final class StorageCapabilityContractTest {
    /// Verifies streaming I/O, truncate vs append, folders, and bookmark lifecycle on local storage.
    @Test
    void localStorageContract(@TempDir Path tempDir) throws Exception {
        var storage = new LocalStorageCapability(null, Thread::startVirtualThread, folder -> tempDir);
        StorageFolder root = storage.wrapFolder(tempDir);
        assertTrue(root.tryGetLocalPath().isPresent());
        assertEquals(tempDir.toAbsolutePath().normalize(), root.tryGetLocalPath().orElseThrow());
        verifyContract(storage, root, true);
    }

    /// Verifies streaming I/O, truncate vs append, folders, and bookmark lifecycle on virtual storage.
    @Test
    void inMemoryStorageContract() throws Exception {
        var storage = new InMemoryStorageCapability();
        StorageFolder root = storage.rootFolder();
        assertTrue(root.tryGetLocalPath().isEmpty());
        verifyContract(storage, root, false);

        try (var host = new VirtualOutputHost()) {
            @Nullable StorageCapability resolved = HostStorage.resolve(host);
            assertNotNull(resolved);
            assertSame(host.storage(), resolved);
            assertNotNull(resolved.wellKnownFolderAsync(WellKnownFolder.DOCUMENTS).join());
        }
    }

    /// Executes the common storage capability contract against {@code root}.
    private static void verifyContract(StorageCapability storage, StorageFolder root, boolean expectLocalPath)
            throws Exception {
        assertTrue(storage.canBookmark());

        // Invalid child names must be rejected cleanly.
        assertNull(root.createFileAsync("..").join());
        assertNull(root.createFolderAsync("a/b").join());
        assertNull(root.createFileAsync("   ").join());

        // Folder creation and nested child lookup.
        @Nullable StorageFolder sub = root.createFolderAsync("sub").join();
        assertNotNull(sub);
        assertEquals(expectLocalPath, sub.tryGetLocalPath().isPresent());

        @Nullable StorageFile conflict = root.createFileAsync("sub").join();
        assertNull(conflict);

        @Nullable StorageFile file = sub.createFileAsync("data.bin").join();
        assertNotNull(file);
        assertEquals(expectLocalPath, file.tryGetLocalPath().isPresent());
        assertEquals("data.bin", file.name());
        assertNotNull(sub.getChildAsync("data.bin").join());
        assertNull(sub.getChildAsync("missing.bin").join());

        List<StorageItem> children = sub.listChildrenAsync().join();
        assertEquals(1, children.size());
        assertEquals("data.bin", children.getFirst().name());

        // Multi-MiB chunked streaming write and read back.
        int totalBytes = 2 * 1024 * 1024 + 137;
        byte[] chunk = new byte[64 * 1024];
        for (int i = 0; i < chunk.length; i++) {
            chunk[i] = (byte) (i * 31 + 7);
        }
        try (OutputStream out = file.openWriteAsync(StorageWriteMode.TRUNCATE).join()) {
            int remaining = totalBytes;
            while (remaining > 0) {
                int toWrite = Math.min(remaining, chunk.length);
                out.write(chunk, 0, toWrite);
                remaining -= toWrite;
            }
        }
        assertEquals(totalBytes, file.propertiesAsync().join().sizeBytes());

        byte[] readBuf = new byte[49_152];
        int readTotal = 0;
        try (InputStream in = file.openReadAsync().join()) {
            int n;
            while ((n = in.read(readBuf)) >= 0) {
                for (int i = 0; i < n; i++) {
                    byte expected = chunk[(readTotal + i) % chunk.length];
                    assertEquals(expected, readBuf[i], "Mismatch at offset " + (readTotal + i));
                }
                readTotal += n;
            }
        }
        assertEquals(totalBytes, readTotal);

        // TRUNCATE replaces content; APPEND preserves and extends content.
        try (OutputStream out = file.openWriteAsync(StorageWriteMode.TRUNCATE).join()) {
            out.write("Hello".getBytes(StandardCharsets.UTF_8));
        }
        try (OutputStream out = file.openWriteAsync(StorageWriteMode.APPEND).join()) {
            out.write(" Oruto!".getBytes(StandardCharsets.UTF_8));
        }
        try (InputStream in = file.openReadAsync().join()) {
            assertEquals("Hello Oruto!", new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }

        // Bookmark save -> open -> verify -> release -> null.
        assertTrue(file.canBookmark());
        @Nullable String token = file.saveBookmarkAsync().join();
        assertNotNull(token);
        assertFalse(token.isBlank());

        try (@Nullable StorageItem reopened = storage.openBookmarkAsync(token).join()) {
            assertInstanceOf(StorageFile.class, reopened);
            try (InputStream in = ((StorageFile) reopened).openReadAsync().join()) {
                assertEquals("Hello Oruto!", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }

        storage.releaseBookmarkAsync(token).join();
        assertNull(storage.openBookmarkAsync(token).join());

        // Well-known folder resolves on both providers in this test.
        @Nullable StorageFolder docs = storage.wellKnownFolderAsync(WellKnownFolder.DOCUMENTS).join();
        assertNotNull(docs);
        assertTrue(Arrays.stream(WellKnownFolder.values()).count() == 7);
    }
}
