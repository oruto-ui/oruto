package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.clipboard.AsyncDataTransfer;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.platform.wasm.internal.WasmStorageBinding;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/// Plain text bridge with a window-local snapshot when browser permissions are unavailable.
@NotNullByDefault
final class WasmClipboard implements ClipboardCapability, AutoCloseable {
    /// Outstanding reads completed on the browser thread.
    private final Set<CompletableFuture<DataTransfer>> pending = new HashSet<>();
    /// Last local write, including formats that cannot be sent as plain text.
    private DataTransfer local = DataTransfer.empty();
    /// Receives local changes while the window is alive.
    private @Nullable Runnable listener;
    /// Rejects late responses and further transfers after teardown.
    private boolean closed;

    /// Sends text during the user gesture and preserves the local snapshot on denial.
    @Override public void write(DataTransfer data) {
        if (closed) return;
        @Nullable String text = data.getText();
        if (text != null) publish(JSString.of(text));
        remember(data);
    }

    /// Records an already handled DOM copy without writing to the system twice.
    void copied(String text) {
        if (!closed) remember(DataTransfer.ofText(text));
    }

    /// A newer write supersedes any outstanding browser reads.
    private void remember(DataTransfer data) {
        local = data;
        finishPending(data);
        if (listener != null) listener.run();
    }

    /// Requests plain text only on demand. Denial or timeout returns the local snapshot.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        if (closed) return CompletableFuture.completedFuture(DataTransfer.empty());
        var result = new CompletableFuture<DataTransfer>();
        pending.add(result);
        request(text -> {
            if (pending.remove(result)) result.complete(DataTransfer.ofText(text.asString()));
        }, () -> {
            if (pending.remove(result)) result.complete(local);
        });
        return result;
    }

    /// Reads {@code navigator.clipboard.read()} {@code ClipboardItem} metadata lazily so
    /// {@code item.getType(mime)} executes strictly for requested formats.
    @Override public CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        if (closed) return CompletableFuture.completedFuture(AsyncDataTransfer.empty());
        var result = new CompletableFuture<AsyncDataTransfer>();
        readClipboardItems(
                itemsHandle -> {
                    if (closed) {
                        result.complete(AsyncDataTransfer.empty());
                        return;
                    }
                    String meta = readItemsMeta(itemsHandle).asString();
                    var itemMimes = new ArrayList<@Unmodifiable List<String>>();
                    if (!meta.isEmpty()) {
                        for (String line : meta.split("\n")) {
                            if (line.isEmpty()) continue;
                            itemMimes.add(List.of(line.split(",")));
                        }
                    }
                    result.complete(WasmStorageBinding.buildLazyClipboardTransfer(itemMimes,
                            (index, mime) -> fetchClipboardItemMime(itemsHandle, index, mime),
                            null));
                },
                () -> readAsync().thenApply(AsyncDataTransfer::fromSnapshot).whenComplete((transfer, failure) -> {
                    if (failure != null) result.completeExceptionally(failure);
                    else result.complete(transfer);
                }));
        return result;
    }

    /// Invokes {@code item.getType(mime)} strictly for the requested item index and MIME type.
    private CompletableFuture<byte @Nullable []> fetchClipboardItemMime(JSObject itemsHandle, int index, String mime) {
        if (closed) return CompletableFuture.completedFuture(null);
        var future = new CompletableFuture<byte @Nullable []>();
        getClipboardItemBytes(itemsHandle, index, JSString.of(mime), future::complete, () -> future.complete(null));
        return future;
    }

    /// Inspects the local snapshot without prompting for clipboard access.
    @Override public boolean hasFormat(String mimeType) {
        return local.hasMime(mimeType);
    }

    /// Observes local writes and native editor copies.
    @Override public void setChangeListener(@Nullable Runnable listener) {
        if (!closed) this.listener = listener;
    }

    /// Detaches pending futures before invoking potentially reentrant application callbacks.
    private void finishPending(DataTransfer value) {
        @Unmodifiable Set<CompletableFuture<DataTransfer>> reads = Set.copyOf(pending);
        pending.clear();
        for (var read : reads) read.complete(value);
    }

    /// Releases cached content and makes delayed browser callbacks inert.
    @Override public void close() {
        closed = true;
        listener = null;
        local = DataTransfer.empty();
        finishPending(local);
    }

    /// Clipboard writes may be denied even if the browser exposes the API.
    @JS(args = "text", value = """
            try {
                navigator.clipboard?.writeText(text).catch(() => {});
            } catch {
                // The local clipboard remains available.
            }
            """)
    private static native void publish(JSString text);

    /// Bounds a permission prompt without blocking the browser's event loop.
    @JS(args = {"loaded", "failed"}, value = """
            let timer;
            const timeout = new Promise((_, reject) => { timer = setTimeout(reject, 5000); });
            const read = async () => navigator.clipboard.readText();
            Promise.race([read(), timeout]).finally(() => clearTimeout(timer)).then(loaded, () => failed());
            """)
    private static native void request(Consumer<JSString> loaded, Runnable failed);

    /// Calls {@code navigator.clipboard.read()} and returns item handles without invoking {@code getType}.
    @JS(args = {"loaded", "failed"}, value = """
            if (!navigator.clipboard || typeof navigator.clipboard.read !== 'function') {
                failed();
                return;
            }
            let timer;
            const timeout = new Promise((_, reject) => { timer = setTimeout(reject, 5000); });
            Promise.race([navigator.clipboard.read(), timeout])
                .finally(() => clearTimeout(timer))
                .then(loaded, () => failed());
            """)
    private static native void readClipboardItems(Consumer<JSObject> loaded, Runnable failed);

    /// Extracts newline-separated comma-delimited MIME lists from {@code ClipboardItem[]}.
    @JS(args = {"items"}, value = "return items.map(item => (item.types || []).join(',')).join('\\n');")
    private static native JSString readItemsMeta(JSObject items);

    /// Resolves {@code items[index].getType(mime)} lazily as a byte array.
    @JS(args = {"items", "index", "mime", "loaded", "failed"}, value = """
            const item = items && items[index];
            if (!item || typeof item.getType !== 'function') {
                failed();
                return;
            }
            item.getType(mime)
                .then(blob => blob.arrayBuffer())
                .then(buf => loaded(Array.from(new Int8Array(buf))), () => failed());
            """)
    private static native void getClipboardItemBytes(JSObject items, int index, JSString mime,
                                                     Consumer<byte[]> loaded, Runnable failed);
}
