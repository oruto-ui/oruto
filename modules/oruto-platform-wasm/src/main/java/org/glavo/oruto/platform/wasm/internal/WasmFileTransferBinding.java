package org.glavo.oruto.platform.wasm.internal;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure-Java [FileTransferCapability] managing asynchronous pickers and downloads over a [Driver].
@NotNullByDefault
public final class WasmFileTransferBinding implements FileTransferCapability, AutoCloseable {
    /// Underlying platform adapter performing file selection and download triggers.
    @NotNullByDefault
    public interface Driver {
        /// Opens a single-file picker and reports exactly one terminal callback on the browser thread.
        void openFile(String accept, int maxBytes, Consumer<FileTransferPayload> onLoaded,
                      Runnable onCancelled, Consumer<Throwable> onFailed);

        /// Triggers a save or browser download with a snapshot of `data`.
        void saveFile(String fileName, String mimeType, byte[] data);
    }

    /// Platform driver owned by this binding.
    private final Driver driver;
    /// Enforces owning-thread access.
    private final Runnable checkThread;
    /// Outstanding file-open futures cancelled cleanly on close.
    private final Set<CompletableFuture<@Nullable FileTransferPayload>> pendingOpens = new HashSet<>();
    /// Prevents new transfers and suppresses late callbacks after teardown.
    private boolean closed;

    /// Creates a binding backed by browser `<input type="file">` and blob downloads.
    public static WasmFileTransferBinding browser(Runnable checkThread) {
        return new WasmFileTransferBinding(new WasmFileTransferBrowserDriver(), checkThread);
    }

    /// Creates a binding without additional thread verification for unit tests.
    public WasmFileTransferBinding(Driver driver) {
        this(driver, () -> {});
    }

    /// Creates a binding with explicit thread verification.
    public WasmFileTransferBinding(Driver driver, Runnable checkThread) {
        this.driver = Objects.requireNonNull(driver, "driver");
        this.checkThread = Objects.requireNonNull(checkThread, "checkThread");
    }

    /// Converts MIME types and extension filters into a deduplicated comma-separated HTML `accept` string.
    public static String acceptAttribute(FileOpenRequest request) {
        Objects.requireNonNull(request, "request");
        var entries = new LinkedHashSet<String>();
        for (String mimeType : request.mimeTypes()) {
            entries.add(mimeType.strip());
        }
        for (FileFilter filter : request.filters()) {
            for (String extension : filter.extensions()) {
                entries.add("." + extension);
            }
        }
        return String.join(",", entries);
    }

    /// Opens a single file picker enforcing `request.maxBytes()` and completes with `null` on cancellation.
    @Override public CompletableFuture<@Nullable FileTransferPayload> openFile(@Nullable WindowSurface owner,
                                                                               FileOpenRequest request) {
        checkThread.run();
        Objects.requireNonNull(request, "request");
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("File transfer closed"));
        }
        var result = new CompletableFuture<@Nullable FileTransferPayload>();
        pendingOpens.add(result);
        boolean[] finished = {false};
        String accept = acceptAttribute(request);
        try {
            driver.openFile(accept, request.maxBytes(), payload -> {
                checkThread.run();
                if (closed || finished[0]) return;
                finished[0] = true;
                pendingOpens.remove(result);
                if (payload.byteLength() > request.maxBytes()) {
                    result.completeExceptionally(new IllegalArgumentException(
                            "File exceeds maximum size of " + request.maxBytes() + " bytes"));
                } else {
                    result.complete(payload);
                }
            }, () -> {
                checkThread.run();
                if (closed || finished[0]) return;
                finished[0] = true;
                pendingOpens.remove(result);
                result.complete(null);
            }, failure -> {
                checkThread.run();
                if (closed || finished[0]) return;
                finished[0] = true;
                pendingOpens.remove(result);
                result.completeExceptionally(failure);
            });
        } catch (RuntimeException | Error ex) {
            finished[0] = true;
            pendingOpens.remove(result);
            result.completeExceptionally(ex);
        }
        return result;
    }

    /// Clones `data` and initiates a download returning the suggested file name.
    @Override public CompletableFuture<@Nullable String> saveFile(@Nullable WindowSurface owner,
                                                                  FileSaveRequest request, byte[] data) {
        checkThread.run();
        Objects.requireNonNull(request, "request");
        byte[] payload = Objects.requireNonNull(data, "data").clone();
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("File transfer closed"));
        }
        try {
            driver.saveFile(request.suggestedFileName(), request.mimeType(), payload);
            return CompletableFuture.completedFuture(request.suggestedFileName());
        } catch (RuntimeException | Error ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    /// Completes any pending open requests with `null` and rejects future transfers idempotently.
    @Override public void close() {
        checkThread.run();
        if (closed) return;
        closed = true;
        @Unmodifiable Set<CompletableFuture<@Nullable FileTransferPayload>> remaining = Set.copyOf(pendingOpens);
        pendingOpens.clear();
        for (var pending : remaining) {
            pending.complete(null);
        }
    }
}
