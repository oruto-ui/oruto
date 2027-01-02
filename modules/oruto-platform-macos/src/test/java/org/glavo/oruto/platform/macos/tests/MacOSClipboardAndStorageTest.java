package org.glavo.oruto.platform.macos.tests;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.platform.macos.internal.MacOSPasteboardMapper;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageItem;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

/// Cross-platform tests for macOS UTI mapping, lazy pasteboard transfers, and bookmark token encoding.
@NotNullByDefault
final class MacOSClipboardAndStorageTest {
    /// Verifies UTI mapping and lazy per-item reading without invoking the reader during enumeration.
    @Test
    void lazyPasteboardAndFileUrlItem(@TempDir Path tempDir) throws Exception {
        assertEquals(DataTransfer.TEXT_PLAIN, MacOSPasteboardMapper.utiToMime(MacOSPasteboardMapper.UTI_UTF8_TEXT));
        assertEquals(DataTransfer.TEXT_HTML, MacOSPasteboardMapper.utiToMime(MacOSPasteboardMapper.UTI_HTML));
        assertEquals(DataTransfer.IMAGE_PNG, MacOSPasteboardMapper.utiToMime(MacOSPasteboardMapper.UTI_PNG));
        assertEquals(DataTransfer.TEXT_URI_LIST, MacOSPasteboardMapper.utiToMime(MacOSPasteboardMapper.UTI_FILE_URL));
        assertEquals(MacOSPasteboardMapper.UTI_PNG, MacOSPasteboardMapper.mimeToUTI(DataTransfer.IMAGE_PNG));

        Path sample = tempDir.resolve("note.txt");
        Files.writeString(sample, "macos-note", StandardCharsets.UTF_8);

        var reads = new AtomicInteger();
        var itemUTIs = List.of(
                List.of(MacOSPasteboardMapper.UTI_UTF8_TEXT, MacOSPasteboardMapper.UTI_HTML),
                List.of(MacOSPasteboardMapper.UTI_FILE_URL)
        );
        try (var transfer = MacOSPasteboardMapper.buildLazyTransfer(itemUTIs, (index, uti) -> {
            reads.incrementAndGet();
            if (index == 0 && uti.equals(MacOSPasteboardMapper.UTI_HTML)) {
                return CompletableFuture.completedFuture("<p>hi</p>".getBytes(StandardCharsets.UTF_8));
            }
            if (index == 1 && uti.equals(MacOSPasteboardMapper.UTI_FILE_URL)) {
                return CompletableFuture.completedFuture(sample.toUri().toASCIIString().getBytes(StandardCharsets.UTF_8));
            }
            return CompletableFuture.completedFuture(null);
        }, null)) {
            assertEquals(2, transfer.items().size());
            assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML, DataTransfer.TEXT_URI_LIST),
                    transfer.mimeTypes());
            assertEquals(0, reads.get());

            assertEquals("<p>hi</p>", transfer.readHTMLAsync().join());
            assertEquals(1, reads.get());

            @Nullable StorageItem fileItem = transfer.items().get(1).tryAsStorageItemAsync().join();
            assertInstanceOf(StorageFile.class, fileItem);
            assertEquals(sample.toAbsolutePath().normalize(), fileItem.tryGetLocalPath().orElseThrow());
            assertEquals(2, reads.get());
        }
    }

    /// Verifies versioned security-scoped bookmark token encode/decode round-trip and rejection of foreign tokens.
    @Test
    void bookmarkTokenCodec() {
        byte[] raw = new byte[]{1, 2, 3, 4, 5, 6, 7, 8};
        String encoded = MacOSPasteboardMapper.encodeBookmark(raw);
        assertTrue(encoded.startsWith(MacOSPasteboardMapper.BOOKMARK_PREFIX));
        assertArrayEquals(raw, MacOSPasteboardMapper.decodeBookmark(encoded));
        assertNull(MacOSPasteboardMapper.decodeBookmark("oruto-local-v1:1234"));
        assertNull(MacOSPasteboardMapper.decodeBookmark(MacOSPasteboardMapper.BOOKMARK_PREFIX + "!!!invalid!!!"));
    }
}
