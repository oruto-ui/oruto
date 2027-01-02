package org.glavo.oruto.spi.clipboard.tests;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.AsyncDataTransferItem;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.surface.DropAction;
import org.glavo.oruto.spi.surface.HostDropEvent;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link AsyncDataTransfer}, {@link AsyncDataTransferItem}, and clipboard/drop bridges.
@NotNullByDefault
final class AsyncDataTransferTest {
    /// Verifies that inspecting MIME metadata never invokes lazy snapshot suppliers or async readers.
    @Test
    void formatEnumerationDoesNotMaterializeLazyPayloads() {
        var textCalls = new AtomicInteger();
        var pngCalls = new AtomicInteger();
        var snapshot = DataTransfer.builder()
                .putLazy(DataTransfer.TEXT_PLAIN, () -> {
                    textCalls.incrementAndGet();
                    return "hello world".getBytes(StandardCharsets.UTF_8);
                })
                .putLazy(DataTransfer.IMAGE_PNG, () -> {
                    pngCalls.incrementAndGet();
                    return new byte[]{1, 2, 3};
                })
                .build();

        try (var transfer = AsyncDataTransfer.fromSnapshot(snapshot)) {
            assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.IMAGE_PNG), transfer.mimeTypes());
            assertTrue(transfer.hasMime(DataTransfer.TEXT_PLAIN));
            assertTrue(transfer.hasMime(DataTransfer.IMAGE_PNG));
            assertFalse(transfer.hasMime(DataTransfer.TEXT_HTML));
            assertEquals(0, textCalls.get());
            assertEquals(0, pngCalls.get());

            assertEquals("hello world", transfer.readTextAsync().join());
            assertEquals(1, textCalls.get());
            assertEquals(0, pngCalls.get());
        }
    }

    /// Verifies multi-item isolation, UTF-8 decoding, stream reading, and cancellation propagation.
    @Test
    void multiItemIsolationStreamsAndCancellation() throws Exception {
        var item0Reads = new AtomicInteger();
        var item1Reads = new AtomicInteger();
        var cancelledFuture = new CompletableFuture<byte @Nullable []>();

        var item0 = new AsyncDataTransferItem() {
            @Override
            public @Unmodifiable Set<String> mimeTypes() {
                return Set.of(DataTransfer.TEXT_PLAIN);
            }

            @Override
            public CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
                item0Reads.incrementAndGet();
                return cancelledFuture;
            }
        };

        var item1 = new AsyncDataTransferItem() {
            @Override
            public @Unmodifiable Set<String> mimeTypes() {
                return Set.of(DataTransfer.TEXT_HTML, "application/x-custom");
            }

            @Override
            public CompletableFuture<byte @Nullable []> readBytesAsync(String mimeType) {
                item1Reads.incrementAndGet();
                return switch (mimeType) {
                    case DataTransfer.TEXT_HTML -> CompletableFuture.completedFuture(
                            "<b>你好 Oruto</b>".getBytes(StandardCharsets.UTF_8));
                    case "application/x-custom" -> CompletableFuture.completedFuture(new byte[]{10, 20, 30, 40});
                    default -> CompletableFuture.completedFuture(null);
                };
            }
        };

        var closeCount = new AtomicInteger();
        var transfer = AsyncDataTransfer.ofItems(List.of(item0, item1), closeCount::incrementAndGet);

        assertEquals(2, transfer.items().size());
        assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML, "application/x-custom"),
                transfer.mimeTypes());
        assertEquals(0, item0Reads.get());
        assertEquals(0, item1Reads.get());

        // Reading from item 1 must never trigger item 0.
        assertEquals("<b>你好 Oruto</b>", transfer.readHTMLAsync().join());
        assertEquals(0, item0Reads.get());
        assertEquals(1, item1Reads.get());

        // Streaming default wraps readBytesAsync cleanly.
        try (@Nullable InputStream stream = item1.openStreamAsync("application/x-custom").join()) {
            assertNotNull(stream);
            assertArrayEquals(new byte[]{10, 20, 30, 40}, stream.readAllBytes());
        }
        assertNull(item1.openStreamAsync("missing/type").join());
        assertNull(item1.tryAsStorageItemAsync().join());

        // Cancellation propagates on in-flight reads.
        var pending = item0.readBytesAsync(DataTransfer.TEXT_PLAIN);
        assertTrue(pending.cancel(true));
        assertTrue(pending.isCancelled());
        assertEquals(1, item0Reads.get());

        // Close hook is idempotent.
        transfer.close();
        transfer.close();
        assertEquals(1, closeCount.get());
    }

    /// Verifies default ClipboardCapability.readItemsAsync() and HostDropEvent backward compatibility.
    @Test
    void clipboardAndDropEventDefaults() {
        var snapshot = DataTransfer.ofText("clipboard-text");
        var clipboard = new ClipboardCapability() {
            @Override
            public void write(DataTransfer data) {}

            @Override
            public CompletableFuture<DataTransfer> readAsync() {
                return CompletableFuture.completedFuture(snapshot);
            }

            @Override
            public boolean hasFormat(String mimeType) {
                return snapshot.hasMime(mimeType);
            }
        };

        try (var items = clipboard.readItemsAsync().join()) {
            assertEquals("clipboard-text", items.readTextAsync().join());
        }

        var legacyDrop = new HostDropEvent(DropAction.OVER, 10f, 20f, DataTransfer.empty(), 0);
        assertNull(legacyDrop.asyncData());

        try (var async = AsyncDataTransfer.fromSnapshot(snapshot)) {
            var modernDrop = new HostDropEvent(DropAction.ENTER, 1f, 2f, DataTransfer.empty(), 0, async);
            assertSame(async, modernDrop.asyncData());
            assertTrue(modernDrop.asyncData().hasMime(DataTransfer.TEXT_PLAIN));
        }

        assertTrue(AsyncDataTransfer.empty().items().isEmpty());
        assertTrue(AsyncDataTransfer.empty().mimeTypes().isEmpty());
        assertNull(AsyncDataTransfer.empty().readTextAsync().join());
        assertNull(AsyncDataTransfer.empty().readBytesAsync(DataTransfer.IMAGE_PNG).join());
    }
}
