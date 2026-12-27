package org.glavo.oruto.core.host;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.spi.dialog.FileDialogCapability;
import org.glavo.oruto.spi.dialog.FileDialogMode;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adapts [FileDialogCapability] and an optional [FileDownloadCapability] to [FileTransferCapability].
@NotNullByDefault
@SuppressWarnings("exports")
public final class HostFileTransfer implements FileTransferCapability {
    /// Owning platform host providing the event loop for download handoffs.
    private final PlatformHost host;
    /// Underlying path-based file dialog provider.
    private final FileDialogCapability dialogs;
    /// Optional download handoff for staged save destinations on JVM Web hosts.
    private final @Nullable FileDownloadCapability downloads;

    /// Creates an adapter backed by the host's file dialog and optional download capabilities.
    public HostFileTransfer(PlatformHost host, FileDialogCapability dialogs,
                            @Nullable FileDownloadCapability downloads) {
        this.host = Objects.requireNonNull(host, "host");
        this.dialogs = Objects.requireNonNull(dialogs, "dialogs");
        this.downloads = downloads;
    }

    /// Prompts for one file and reads its bytes on a virtual thread while enforcing `maxBytes`.
    @Override public CompletableFuture<@Nullable FileTransferPayload> openFile(@Nullable WindowSurface owner,
                                                                               FileOpenRequest request) {
        Objects.requireNonNull(request, "request");
        var dialogRequest = new FileDialogRequest(FileDialogMode.OPEN_FILE, request.title(), null, null,
                request.filters());
        return dialogs.showFileDialog(owner, dialogRequest).thenCompose(paths -> {
            if (paths.isEmpty()) return CompletableFuture.completedFuture(null);
            Path path = paths.getFirst();
            return CompletableFuture.supplyAsync(() -> readPayload(path, request.maxBytes()),
                    Thread::startVirtualThread);
        });
    }

    /// Defensively clones `data`, prompts for a save path, writes on a virtual thread, and triggers download if needed.
    @Override public CompletableFuture<@Nullable String> saveFile(@Nullable WindowSurface owner,
                                                                  FileSaveRequest request, byte[] data) {
        Objects.requireNonNull(request, "request");
        byte[] payload = Objects.requireNonNull(data, "data").clone();
        var dialogRequest = new FileDialogRequest(FileDialogMode.SAVE_FILE, request.title(), null,
                request.suggestedFileName(), request.filters());
        return dialogs.showFileDialog(owner, dialogRequest).thenCompose(paths -> {
            if (paths.isEmpty()) return CompletableFuture.completedFuture(null);
            Path path = paths.getFirst();
            return CompletableFuture.supplyAsync(() -> writeFile(path, payload), Thread::startVirtualThread)
                    .thenCompose(written -> {
                        String fileName = fileName(written, request.suggestedFileName());
                        if (downloads == null) return CompletableFuture.completedFuture(fileName);
                        var result = new CompletableFuture<@Nullable String>();
                        host.eventLoop().post(() -> {
                            try {
                                downloads.download(written);
                                result.complete(fileName);
                            } catch (Throwable failure) {
                                result.completeExceptionally(failure);
                            }
                        });
                        return result;
                    });
        });
    }

    /// Verifies file size before allocating, then reads and labels the selected payload.
    private static FileTransferPayload readPayload(Path path, int maxBytes) {
        try {
            long size = Files.size(path);
            if (size > maxBytes) {
                throw new IllegalArgumentException("File exceeds maximum size of " + maxBytes + " bytes");
            }
            byte[] data = Files.readAllBytes(path);
            if (data.length > maxBytes) {
                throw new IllegalArgumentException("File exceeds maximum size of " + maxBytes + " bytes");
            }
            String name = fileName(path, "file");
            String mime = probeMimeType(path);
            return new FileTransferPayload(name, mime, data);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Writes the defensively copied bytes to the selected destination.
    private static Path writeFile(Path path, byte[] payload) {
        try {
            return Files.write(path, payload);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    /// Resolves a safe MIME type string with an octet-stream fallback.
    private static String probeMimeType(Path path) {
        try {
            @Nullable String probed = Files.probeContentType(path);
            return probed == null || probed.isBlank() || probed.indexOf(0) >= 0
                    ? "application/octet-stream"
                    : probed;
        } catch (IOException ignored) {
            return "application/octet-stream";
        }
    }

    /// Returns the leaf file name, or `fallback` when the path has no name element.
    private static String fileName(Path path, String fallback) {
        @Nullable Path name = path.getFileName();
        return name == null ? fallback : name.toString();
    }
}
