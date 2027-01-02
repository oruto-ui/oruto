package org.glavo.oruto.platform.android;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.host.InteractionHints;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.ime.IMEInputOptions;
import org.glavo.oruto.spi.storage.StorageFile;
import org.glavo.oruto.spi.storage.StorageFolder;
import org.glavo.oruto.spi.storage.StorageFolderOptions;
import org.glavo.oruto.spi.storage.StorageItem;
import org.glavo.oruto.spi.storage.StorageOpenOptions;
import org.glavo.oruto.spi.storage.StorageSaveOptions;
import org.glavo.oruto.spi.storage.StorageWriteMode;
import org.glavo.oruto.spi.surface.SystemBarsConfig;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Outgoing asynchronous bridge connecting [AndroidPlatformHost] to an Android Activity or JNI shell.
/// Implementations must not block the Oruto UI thread waiting on Android's Main thread.
@NotNullByDefault
public interface AndroidHostBridge {
    /// Requests display of the soft keyboard configured for the supplied editor options.
    void showSoftKeyboard(IMEInputOptions options);

    /// Requests dismissal of the soft keyboard.
    void hideSoftKeyboard();

    /// Reports the current UTF-16 selection and composing range to Android's input connection.
    void updateIMESelection(int start, int end, int compStart, int compEnd);

    /// Asynchronously reads plain UTF-8 text from the Android clipboard, completing with null if absent.
    CompletableFuture<@Nullable String> readClipboardText();

    /// Asynchronously reads multi-item Android {@code ClipData} entries without eager full materialization.
    /// Defaults to wrapping {@link #readClipboardText()}.
    default CompletableFuture<AsyncDataTransfer> readClipboardItems() {
        return readClipboardText().thenApply(text -> text == null
                ? AsyncDataTransfer.empty()
                : AsyncDataTransfer.fromSnapshot(DataTransfer.ofText(text)));
    }

    /// Writes plain UTF-8 text to the Android clipboard.
    void writeClipboardText(String text);

    /// Requests opening an external URI via the system handler.
    CompletableFuture<Boolean> openURI(URI uri);

    /// Requests opening a Storage Access Framework picker or save dialog.
    CompletableFuture<@Unmodifiable List<Path>> openFileDialog(FileDialogRequest request);

    /// Publishes an incremental accessibility tree update notification.
    void updateAccessibilityTree(AccessibilityUpdate update);

    /// Requests finishing the hosting Activity when the application asks to exit.
    void requestFinish();

    /// Returns the current display density scale factor.
    float currentDisplayScale();

    /// Returns the active display refresh rate in hertz.
    int currentRefreshRateHz();

    /// Returns whether the active display advertises a wide color gamut (such as Display P3).
    default boolean isWideColorGamut() {
        return false;
    }

    /// Returns the current dark mode, high contrast and reduced motion preferences.
    SystemAppearance currentAppearance();

    /// Returns the current Android `ViewConfiguration`-derived interaction hints.
    default InteractionHints currentInteractionHints() {
        return InteractionHints.DEFAULT;
    }

    /// Requests controller vibration on Android where supported.
    default boolean setControllerRumble(long controllerId, float lowFrequency, float highFrequency, int durationMillis) {
        return false;
    }

    /// Reports whether this bridge supports persistable SAF URI bookmarks ({@code takePersistableUriPermission}).
    default boolean supportsStorageBookmarks() {
        return false;
    }

    /// Opens one or more documents via Android Storage Access Framework without staging copies.
    default CompletableFuture<@Unmodifiable List<StorageFile>> openStorageFiles(StorageOpenOptions options) {
        return CompletableFuture.completedFuture(List.of());
    }

    /// Prompts for a save destination via Android Storage Access Framework without staging copies.
    default CompletableFuture<@Nullable StorageFile> saveStorageFile(StorageSaveOptions options) {
        return CompletableFuture.completedFuture(null);
    }

    /// Prompts for a directory tree via Android {@code ACTION_OPEN_DOCUMENT_TREE}.
    default CompletableFuture<@Unmodifiable List<StorageFolder>> pickStorageFolder(StorageFolderOptions options) {
        return CompletableFuture.completedFuture(List.of());
    }

    /// Reopens a persisted SAF {@code content://} URI bookmark token.
    default CompletableFuture<@Nullable StorageItem> openStorageBookmark(String bookmarkToken) {
        return CompletableFuture.completedFuture(null);
    }

    /// Releases a persisted SAF {@code content://} URI bookmark permission.
    default CompletableFuture<Void> releaseStorageBookmark(String bookmarkToken) {
        return CompletableFuture.completedFuture(null);
    }

    /// Opens a streaming {@link InputStream} directly from an Android {@code content://} URI.
    default CompletableFuture<@Nullable InputStream> openURIInputStream(URI contentURI) {
        return CompletableFuture.completedFuture(null);
    }

    /// Opens a streaming {@link OutputStream} directly for an Android {@code content://} URI.
    default CompletableFuture<@Nullable OutputStream> openURIOutputStream(URI contentURI, StorageWriteMode mode) {
        return CompletableFuture.completedFuture(null);
    }

    /// Applies edge-to-edge, visibility, icon contrast, and scrim styling to Android system bars.
    default void applySystemBars(SystemBarsConfig config) {}

    /// Returns the most recently applied Android system-bar configuration.
    default SystemBarsConfig currentSystemBars() {
        return SystemBarsConfig.DEFAULT;
    }
}
