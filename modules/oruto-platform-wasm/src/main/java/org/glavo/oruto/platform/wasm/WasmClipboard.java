package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashSet;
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
}
