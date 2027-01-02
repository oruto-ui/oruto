package org.glavo.oruto.platform.wasm.tests;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.internal.WasmStorageBinding;
import org.glavo.oruto.platform.wasm.internal.WasmStorageBinding.HandleDescriptor;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageFolderOptions;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageOpenOptions;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// JVM unit tests for {@link WasmStorageBinding} and lazy browser clipboard item transfers.
@NotNullByDefault
final class WasmStorageAndClipboardTest {
    /// Verifies File System Access handle operations, streaming I/O, bookmarks, and empty local path.
    @Test
    void wasmStorageContractWithMockDriver() throws Exception {
        Map<String, byte[]> files = new HashMap<>();
        Map<String, HandleDescriptor> bookmarks = new HashMap<>();
        var fileDesc = new HandleDescriptor("f1", "doc.txt", false, 5, 1000L);
        var dirDesc = new HandleDescriptor("d1", "workspace", true, -1L, 1000L);
        files.put("f1", "hello".getBytes(StandardCharsets.UTF_8));

        var driver = new WasmStorageBinding.Driver() {
            @Override public boolean supportsFileSystemAccess() { return true; }
            @Override public boolean supportsBookmarks() { return true; }
            @Override public void openFiles(String accept, boolean multiple,
                                            Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                                            Consumer<Throwable> onFailed) {
                onLoaded.accept(List.of(fileDesc));
            }
            @Override public void saveFile(@Nullable String suggestedName, String accept,
                                           Consumer<@Nullable HandleDescriptor> onLoaded,
                                           Consumer<Throwable> onFailed) {
                onLoaded.accept(fileDesc);
            }
            @Override public void pickFolders(Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                                              Consumer<Throwable> onFailed) {
                onLoaded.accept(List.of(dirDesc));
            }
            @Override public void readFile(String handleId, Consumer<byte[]> onLoaded, Consumer<Throwable> onFailed) {
                onLoaded.accept(files.getOrDefault(handleId, new byte[0]));
            }
            @Override public void writeFile(String handleId, byte[] bytes, StorageWriteMode mode,
                                            Runnable onDone, Consumer<Throwable> onFailed) {
                files.put(handleId, bytes);
                onDone.run();
            }
            @Override public void listChildren(String folderHandleId,
                                               Consumer<@Unmodifiable List<HandleDescriptor>> onLoaded,
                                               Consumer<Throwable> onFailed) {
                onLoaded.accept(List.of(fileDesc));
            }
            @Override public void createFile(String folderHandleId, String name,
                                             Consumer<@Nullable HandleDescriptor> onLoaded,
                                             Consumer<Throwable> onFailed) {
                var created = new HandleDescriptor("f2", name, false, 0, 2000L);
                files.put("f2", new byte[0]);
                onLoaded.accept(created);
            }
            @Override public void createFolder(String folderHandleId, String name,
                                               Consumer<@Nullable HandleDescriptor> onLoaded,
                                               Consumer<Throwable> onFailed) {
                onLoaded.accept(new HandleDescriptor("d2", name, true, -1L, 2000L));
            }
            @Override public void getChild(String folderHandleId, String name,
                                           Consumer<@Nullable HandleDescriptor> onLoaded,
                                           Consumer<Throwable> onFailed) {
                onLoaded.accept("doc.txt".equals(name) ? fileDesc : null);
            }
            @Override public void saveBookmark(String handleId, Consumer<@Nullable String> onLoaded,
                                               Consumer<Throwable> onFailed) {
                bookmarks.put("idb:1", "f1".equals(handleId) ? fileDesc : dirDesc);
                onLoaded.accept("idb:1");
            }
            @Override public void openBookmark(String token, Consumer<@Nullable HandleDescriptor> onLoaded,
                                               Consumer<Throwable> onFailed) {
                onLoaded.accept(bookmarks.get(token));
            }
            @Override public void releaseBookmark(String token, Runnable onDone) {
                bookmarks.remove(token);
                onDone.run();
            }
        };

        try (var storage = new WasmStorageBinding(driver)) {
            assertTrue(storage.canOpenFiles());
            assertTrue(storage.canSaveFiles());
            assertTrue(storage.canPickFolders());
            assertTrue(storage.canBookmark());

            StorageFile file = storage.openFilesAsync(null, StorageOpenOptions.of("Open")).join().getFirst();
            assertEquals("wasm-fs", file.uri().getScheme());
            assertTrue(file.tryGetLocalPath().isEmpty());
            try (InputStream in = file.openReadAsync().join()) {
                assertEquals("hello", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
            try (OutputStream out = file.openWriteAsync(StorageWriteMode.TRUNCATE).join()) {
                out.write("wasm-updated".getBytes(StandardCharsets.UTF_8));
            }
            try (InputStream in = file.openReadAsync().join()) {
                assertEquals("wasm-updated", new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }

            StorageFolder folder = storage.pickFoldersAsync(null, StorageFolderOptions.of("Folder")).join().getFirst();
            assertEquals(1, folder.listChildrenAsync().join().size());
            assertNotNull(folder.getChildAsync("doc.txt").join());
            assertNull(folder.getChildAsync("nope.txt").join());

            @Nullable String token = file.saveBookmarkAsync().join();
            assertEquals("idb:1", token);
            @Nullable StorageItem reopened = storage.openBookmarkAsync(token).join();
            assertInstanceOf(StorageFile.class, reopened);
            storage.releaseBookmarkAsync(token).join();
            assertNull(storage.openBookmarkAsync(token).join());
        }
    }

    /// Verifies lazy browser clipboard item builder only calls {@code getType} for requested formats.
    @Test
    void lazyClipboardItemsDoNotFetchEagerly() {
        var fetches = new AtomicInteger();
        var itemMimes = List.of(
                List.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML),
                List.of(DataTransfer.IMAGE_PNG)
        );
        try (var transfer = WasmStorageBinding.buildLazyClipboardTransfer(itemMimes, (index, mime) -> {
            fetches.incrementAndGet();
            return CompletableFuture.completedFuture(("item" + index + ":" + mime).getBytes(StandardCharsets.UTF_8));
        }, null)) {
            assertEquals(2, transfer.items().size());
            assertEquals(Set.of(DataTransfer.TEXT_PLAIN, DataTransfer.TEXT_HTML, DataTransfer.IMAGE_PNG),
                    transfer.mimeTypes());
            assertEquals(0, fetches.get());

            assertEquals("item0:" + DataTransfer.TEXT_HTML, transfer.readHTMLAsync().join());
            assertEquals(1, fetches.get());
        }
    }
}
