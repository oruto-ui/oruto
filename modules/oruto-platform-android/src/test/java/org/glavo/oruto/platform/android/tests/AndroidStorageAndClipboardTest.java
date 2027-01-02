package org.glavo.oruto.platform.android.tests;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.core.host.InMemoryStorageCapability;
import org.glavo.oruto.platform.android.AccessibilityUpdate;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.platform.android.internal.AndroidClipboard;
import org.glavo.oruto.platform.android.internal.AndroidStorage;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageFolderOptions;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageOpenOptions;
import org.glavo.oruto.spi.storage.StorageSaveOptions;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Contract tests for {@link AndroidClipboard} async items and {@link AndroidStorage} SAF delegation.
@NotNullByDefault
final class AndroidStorageAndClipboardTest {
    /// Verifies default clipboard item bridge and full SAF storage delegation through {@link AndroidHostBridge}.
    @Test
    void delegatesClipboardAndSAFStorage() {
        var backing = new InMemoryStorageCapability();
        StorageFolder root = backing.rootFolder();
        StorageFile sample = assertNotNullOrFail(root.createFileAsync("saf.txt").join());
        var released = new AtomicBoolean();

        var bridge = new AndroidHostBridge() {
            @Override public void showSoftKeyboard(IMEInputOptions options) {}
            @Override public void hideSoftKeyboard() {}
            @Override public void updateIMESelection(int start, int end, int compStart, int compEnd) {}
            @Override public CompletableFuture<@Nullable String> readClipboardText() {
                return CompletableFuture.completedFuture("android-clip");
            }
            @Override public void writeClipboardText(String text) {}
            @Override public CompletableFuture<Boolean> openURI(URI uri) {
                return CompletableFuture.completedFuture(true);
            }
            @Override public CompletableFuture<@Unmodifiable List<Path>> openFileDialog(FileDialogRequest request) {
                return CompletableFuture.completedFuture(List.of());
            }
            @Override public void updateAccessibilityTree(AccessibilityUpdate update) {}
            @Override public void requestFinish() {}
            @Override public float currentDisplayScale() { return 2f; }
            @Override public int currentRefreshRateHz() { return 60; }
            @Override public SystemAppearance currentAppearance() { return SystemAppearance.DEFAULT; }

            @Override public boolean supportsStorageBookmarks() { return true; }
            @Override public CompletableFuture<@Unmodifiable List<StorageFile>> openStorageFiles(StorageOpenOptions options) {
                return CompletableFuture.completedFuture(List.of(sample));
            }
            @Override public CompletableFuture<@Nullable StorageFile> saveStorageFile(StorageSaveOptions options) {
                return CompletableFuture.completedFuture(sample);
            }
            @Override public CompletableFuture<@Unmodifiable List<StorageFolder>> pickStorageFolder(StorageFolderOptions options) {
                return CompletableFuture.completedFuture(List.of(root));
            }
            @Override public CompletableFuture<@Nullable StorageItem> openStorageBookmark(String bookmarkToken) {
                return CompletableFuture.completedFuture("saf-token".equals(bookmarkToken) ? sample : null);
            }
            @Override public CompletableFuture<Void> releaseStorageBookmark(String bookmarkToken) {
                released.set("saf-token".equals(bookmarkToken));
                return CompletableFuture.completedFuture(null);
            }
        };

        var clipboard = new AndroidClipboard(bridge);
        try (var items = clipboard.readItemsAsync().join()) {
            assertEquals("android-clip", items.readTextAsync().join());
        }

        var storage = new AndroidStorage(bridge);
        assertTrue(storage.canOpenFiles());
        assertTrue(storage.canSaveFiles());
        assertTrue(storage.canPickFolders());
        assertTrue(storage.canBookmark());
        assertEquals(List.of(sample), storage.openFilesAsync(null, StorageOpenOptions.of("Open")).join());
        assertEquals(sample, storage.saveFileAsync(null, StorageSaveOptions.of("Save", "saf.txt")).join());
        assertEquals(List.of(root), storage.pickFoldersAsync(null, StorageFolderOptions.of("Pick")).join());
        assertSame(sample, storage.openBookmarkAsync("saf-token").join());
        assertNull(storage.openBookmarkAsync("unknown").join());
        storage.releaseBookmarkAsync("saf-token").join();
        assertTrue(released.get());
    }

    /// Non-null assertion helper for strict nullness.
    private static <T> T assertNotNullOrFail(@Nullable T value) {
        assertNotNull(value);
        return value;
    }
}
