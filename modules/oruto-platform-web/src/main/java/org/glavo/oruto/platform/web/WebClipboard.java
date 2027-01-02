package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.clipboard.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Per-session cache. Browser permission failures resolve to the last local write.
@NotNullByDefault
final class WebClipboard implements ClipboardCapability {
    /// Sends control messages to this clipboard's browser peers.
    private final Consumer<String> send;
    /// Maximum browser read latency in milliseconds.
    private final long timeout;
    /// Decoded image size limit.
    private final long limit;
    /// Outstanding requests indexed by the echoed browser request identifier.
    private final ConcurrentMap<Long, CompletableFuture<DataTransfer>> pending = new ConcurrentHashMap<>();
    /// Last local write, used when the browser cannot answer.
    private DataTransfer cache = DataTransfer.empty();
    /// Last issued clipboard request identifier.
    private long sequence;

    /// Binds the clipboard to the configured timeout and session sender.
    WebClipboard(WebServerConfig config, Consumer<String> send) {
        limit = config.maxUploadBytes();
        timeout = config.clipboardReadTimeoutMillis();
        this.send = send;
    }

    /// Caches all formats and forwards text, HTML and bounded PNG data to the browser.
    @Override public void write(DataTransfer data) {
        cache = data;
        changed();
        byte @Nullable [] png = data.getBytes(DataTransfer.IMAGE_PNG);
        if (png != null && png.length > limit && data.getText() == null && data.getHTML() == null) return;
        send.accept(Wire.message("clipboard_write", 0, "text", data.getText(), "html", data.getHTML(),
                "pngBase64", png != null && png.length <= limit ? java.util.Base64.getEncoder().encodeToString(png) : null));
    }

    /// Checks the last local write without requesting browser permissions.
    @Override public boolean hasFormat(String mime) { return cache.hasMime(mime); }

    /// Requests browser data, falling back to the current snapshot on timeout.
    @Override public CompletableFuture<DataTransfer> readAsync() {
        long id = ++sequence;
        var result = new CompletableFuture<DataTransfer>();
        pending.put(id, result);
        result.whenComplete((_, _) -> pending.remove(id));
        send.accept(Wire.message("clipboard_read", 0, "requestId", id));
        return result.completeOnTimeout(cache, timeout, TimeUnit.MILLISECONDS);
    }

    /// Exposes advertised clipboard items lazily by wrapping {@link #readAsync()} without eager byte decoding.
    @Override public CompletableFuture<AsyncDataTransfer> readItemsAsync() {
        return readAsync().thenApply(AsyncDataTransfer::fromSnapshot);
    }

    /// Completes only the matching pending read, ignoring late replies.
    void receive(Wire wire) {
        @Nullable CompletableFuture<DataTransfer> result = pending.remove(wire.number("requestId", -1).longValue());
        if (result == null) return;
        var data = DataTransfer.builder();
        if (wire.fields().get("text") instanceof String text) data.putText(text);
        if (wire.fields().get("html") instanceof String html) data.putHTML(html);
        if (wire.fields().get("pngBase64") instanceof String png && png.length() <= (limit+2)/3*4) {
            try {
                byte[] bytes = java.util.Base64.getDecoder().decode(png);
                if (bytes.length <= limit) data.putBytes(DataTransfer.IMAGE_PNG, bytes);
            } catch (IllegalArgumentException ignored) {
                // Keep valid text formats.
            }
        }
        result.complete(data.build());
    }

    /// Resolves outstanding reads from the cache during shutdown.
    void close() { change = null; pending.values().forEach(future -> future.complete(cache)); }

    /// Optional browser event subscription.
    private @Nullable Runnable change;

    /// Adds document event handlers only while a subscriber exists.
    @Override public void setChangeListener(@Nullable Runnable next) {
        boolean transition = (change == null) != (next == null);
        change = next;
        if (transition) send.accept(Wire.message("clipboard_watch", 0, "enabled", next != null));
    }

    /// Used when restoring shared tabs.
    boolean observing() { return change != null; }

    /// Delivers local and peer notifications.
    void changed() { if (change != null) change.run(); }
}
