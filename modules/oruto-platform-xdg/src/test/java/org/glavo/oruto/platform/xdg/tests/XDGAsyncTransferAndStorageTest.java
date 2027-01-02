package org.glavo.oruto.platform.xdg.tests;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.platform.xdg.internal.XDGAsyncTransfer;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.storage.WellKnownFolder;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Cross-platform tests for XDG lazy MIME normalization and {@code user-dirs.dirs} parsing.
@NotNullByDefault
final class XDGAsyncTransferAndStorageTest {
    /// Verifies MIME alias normalization and that enumeration never opens a lazy pipe reader.
    @Test
    void lazyTransferNormalizesAliases() {
        var offered = new LinkedHashSet<String>();
        offered.add(XDGAsyncTransfer.UTF8_ALIAS);
        offered.add(DataTransfer.TEXT_HTML);
        offered.add(DataTransfer.IMAGE_PNG);

        var reads = new AtomicInteger();
        var closeCount = new AtomicInteger();
        try (var transfer = XDGAsyncTransfer.buildLazyTransfer(offered, raw -> {
            reads.incrementAndGet();
            return CompletableFuture.completedFuture(("raw:" + raw).getBytes(StandardCharsets.UTF_8));
        }, closeCount::incrementAndGet)) {
            assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML, DataTransfer.IMAGE_PNG),
                    transfer.mimeTypes());
            assertEquals(0, reads.get());

            assertEquals("raw:" + XDGAsyncTransfer.UTF8_ALIAS, transfer.readTextAsync().join());
            assertEquals(1, reads.get());
        }
        assertEquals(1, closeCount.get());
    }

    /// Verifies freedesktop {@code user-dirs.dirs} parsing with {@code $HOME} expansion and comments.
    @Test
    void parsesUserDirs() {
        Path home = Path.of("/home/alice");
        String content = """
                # XDG user directories
                XDG_DESKTOP_DIR="$HOME/MyDesktop"
                XDG_DOCUMENTS_DIR="$HOME/Docs"
                XDG_DOWNLOAD_DIR="/mnt/downloads"
                XDG_PICTURES_DIR="$HOME/Photos"
                """;
        Map<WellKnownFolder, Path> parsed = XDGAsyncTransfer.parseUserDirs(content, home);
        assertEquals(home, parsed.get(WellKnownFolder.HOME));
        assertEquals(home.resolve("MyDesktop"), parsed.get(WellKnownFolder.DESKTOP));
        assertEquals(home.resolve("Docs"), parsed.get(WellKnownFolder.DOCUMENTS));
        assertEquals(Path.of("/mnt/downloads"), parsed.get(WellKnownFolder.DOWNLOADS));
        assertEquals(home.resolve("Photos"), parsed.get(WellKnownFolder.PICTURES));
        assertNull(parsed.get(WellKnownFolder.VIDEOS));
    }
}
