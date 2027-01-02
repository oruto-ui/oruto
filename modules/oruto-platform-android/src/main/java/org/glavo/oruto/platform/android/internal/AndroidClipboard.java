package org.glavo.oruto.platform.android.internal;

import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.platform.android.AndroidHostBridge;
import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adapts [AndroidHostBridge] clipboard operations to [ClipboardCapability].
@NotNullByDefault
public final class AndroidClipboard implements ClipboardCapability {
    /// Outgoing Activity clipboard bridge.
    private final AndroidHostBridge bridge;
    /// Last published local snapshot.
    private DataTransfer cache = DataTransfer.empty();
    /// Optional change observer invoked on the platform thread.
    private @Nullable Runnable changeListener;

    /// Creates a clipboard adapter backed by [bridge].
    public AndroidClipboard(AndroidHostBridge bridge) {
        this.bridge = bridge;
    }

    /// Publishes plain text to the Android clipboard and caches the full snapshot.
    @Override
    public void write(DataTransfer data) {
        cache = data;
        @Nullable String text = data.getText();
        if (text != null) bridge.writeClipboardText(text);
        notifyChanged();
    }

    /// Reads clipboard text asynchronously without blocking the UI thread.
    @Override
    public CompletableFuture<DataTransfer> readAsync() {
        return bridge.readClipboardText().thenApply(text -> text == null ? DataTransfer.empty() : DataTransfer.ofText(text));
    }

    /// Reads multi-item Android {@code ClipData} asynchronously via {@link AndroidHostBridge#readClipboardItems()}.
    @Override
    public CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        return bridge.readClipboardItems();
    }

    /// Reports format availability based on the cached snapshot.
    @Override
    public boolean hasFormat(String mimeType) {
        return cache.hasMime(mimeType);
    }

    /// Installs or clears the clipboard change listener.
    @Override
    public void setChangeListener(@Nullable Runnable listener) {
        changeListener = listener;
    }

    /// Delivers an external clipboard change notification on the platform thread.
    public void notifyChanged() {
        if (changeListener != null) changeListener.run();
    }
}
