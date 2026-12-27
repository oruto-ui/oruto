package org.glavo.oruto.platform.web;

import org.glavo.oruto.platform.web.internal.net.Connection;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.*;
import org.glavo.oruto.spi.surface.*;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Browser file selections are local snapshots valid until host shutdown.
/// Saving reserves a staging file. Only an explicit download sends its contents to the requester.
@NotNullByDefault
final class WebFiles implements FileDialogCapability, FileDownloadCapability, AutoCloseable {
    /// Browser tab that may answer one picker request.
    @NotNullByDefault
    private record Request(Connection peer, boolean multiple, CompletableFuture<@Unmodifiable List<Path>> reply) {}

    /// A single-use destination for an application-initiated download.
    @NotNullByDefault
    private record Download(Connection peer, String name) {}

    /// Event loop and connection scope.
    private final WebSurfaceOwner host;
    /// Picker requests awaiting browser input.
    private final Map<Long, Request> pending = new HashMap<>();
    /// Reserved destinations indexed by exact local path.
    private final Map<Path, Download> downloads = new HashMap<>();
    /// Private staging directory created on first use.
    private @Nullable Path directory;
    /// Cumulative staged file count, including empty files.
    private int count;
    /// Cumulative upload bytes retained for this host.
    private long used;

    /// Binds the file service to one host.
    WebFiles(WebSurfaceOwner host) { this.host = host; }

    /// Strips platform path components and unsafe filename characters.
    private static String basename(@Nullable String name) {
        if (name == null) return "document.txt";
        String clean = name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\')) + 1)
                .replaceAll("[^\\p{L}\\p{N}_.-]", "_").replaceAll("^\\.+|\\.+$", "");
        return clean.isBlank() || clean.length() > 64 ? "document.txt" : clean;
    }

    /// Random prefixes prevent collisions and Windows device-name aliases.
    private Path reserve(String name) throws IOException {
        if (count >= 4096) throw new IOException("Staging file limit reached");
        if (directory == null) directory = Files.createTempDirectory("oruto-web-uploads-");
        count++;
        return Files.createTempFile(directory, "file-", "-" + name);
    }

    /// Opens a browser picker or reserves a private local save target.
    @Override public CompletableFuture<@Unmodifiable List<Path>> showFileDialog(
            @Nullable WindowSurface owner, FileDialogRequest request) {
        host.check();
        @Nullable Connection peer = host.viewer(owner);
        if (peer == null || request.mode() == FileDialogMode.SELECT_DIRECTORY)
            return CompletableFuture.completedFuture(List.of());
        if (request.mode() == FileDialogMode.SAVE_FILE) {
            try {
                String name = basename(request.defaultFileName());
                Path target = reserve(name);
                downloads.put(target, new Download(peer, name));
                return CompletableFuture.completedFuture(List.of(target));
            } catch (IOException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        }
        long id = host.nextId();
        var reply = new CompletableFuture<@Unmodifiable List<Path>>();
        boolean multiple = request.mode() == FileDialogMode.OPEN_MULTIPLE;
        pending.put(id, new Request(peer, multiple, reply));
        String accept = request.filters().stream().flatMap(f -> f.extensions().stream())
                .map(ext -> "." + ext).collect(Collectors.joining(","));
        peer.text(Wire.message("file_dialog_open", owner == null ? 0 : owner.surfaceId(),
                "requestId", id, "multiple", multiple, "accept", accept));
        return reply;
    }

    /// Sends a bounded snapshot to the original browser only, never following symbolic links.
    @Override public void download(Path stagedFile) {
        host.check();
        @Nullable Download target = downloads.remove(stagedFile);
        if (target == null) throw new IllegalArgumentException("Unknown staging file");
        try (var input = Files.newInputStream(stagedFile, LinkOption.NOFOLLOW_LINKS)) {
            int limit = host.config().maxUploadBytes();
            byte[] bytes = input.readNBytes(limit);
            if (input.read() >= 0) throw new IOException("Download exceeds limit");
            target.peer.text(Wire.message("file_download", 0, "name", target.name,
                    "dataBase64", Base64.getEncoder().encodeToString(bytes)));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Validates the entire batch before creating any files.
    private @Unmodifiable List<Path> stage(List<?> entries, int textBytes) throws IOException {
        if (entries.size() > 128) throw new IllegalArgumentException("Too many files");
        int limit = host.config().maxUploadBytes() - textBytes;
        int remaining = limit;
        var payloads = new ArrayList<byte[]>();
        var names = new ArrayList<String>();
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> map) || !(map.get("dataBase64") instanceof String data))
                throw new IllegalArgumentException("Invalid file payload");
            if (data.length() > (remaining + 2L) / 3 * 4) throw new IllegalArgumentException("Upload too large");
            var bytes = Base64.getDecoder().decode(data);
            remaining -= bytes.length;
            if (remaining < 0 || used + limit - remaining > 256L * 1024 * 1024)
                throw new IllegalArgumentException("Upload budget exceeded");
            payloads.add(bytes);
            names.add(basename(new Wire(map).text("name", "")));
        }
        used += limit - remaining;
        var paths = new ArrayList<Path>();
        for (int i = 0; i < payloads.size(); i++) {
            paths.add(Files.write(reserve(names.get(i)), payloads.get(i), LinkOption.NOFOLLOW_LINKS, StandardOpenOption.WRITE));
        }
        return List.copyOf(paths);
    }

    /// Resolves a matching picker, treating cancellation or invalid data as no selection.
    void result(Connection peer, Wire wire) {
        long id = wire.number("requestId", -1).longValue();
        @Nullable Request request = pending.get(id);
        if (request == null || request.peer != peer) return;
        pending.remove(id);
        try {
            request.reply.complete(!wire.flag("cancelled") && wire.fields().get("files") instanceof List<?> files
                    && (request.multiple || files.size() == 1) ? stage(files, 0) : List.of());
        } catch (IllegalArgumentException invalid) {
            request.reply.complete(List.of());
        } catch (IOException failure) {
            request.reply.completeExceptionally(failure);
        }
    }

    /// URI lists are created exclusively from files staged by this host.
    void drop(Wire wire, DropTargetHandler handler) {
        var action = DropAction.valueOf(wire.text("action", "DROP"));
        var data = DataTransfer.builder();
        if (action == DropAction.DROP) {
            int textBytes = 0;
            if (wire.fields().get("text") instanceof String text) {
                textBytes = text.getBytes(StandardCharsets.UTF_8).length;
                if (textBytes > host.config().maxUploadBytes()) return;
                data.putText(text);
            }
            if (wire.fields().get("files") instanceof List<?> files && !files.isEmpty()) {
                try {
                    String uris = stage(files, textBytes).stream().map(path -> path.toUri().toASCIIString())
                            .collect(Collectors.joining("\r\n", "", "\r\n"));
                    data.putBytes(DataTransfer.TEXT_URI_LIST, uris.getBytes(StandardCharsets.UTF_8));
                } catch (IllegalArgumentException | IOException failure) {
                    return;
                }
            }
        }
        handler.onDropEvent(new HostDropEvent(action, wire.coordinate("x", 0), wire.coordinate("y", 0),
                data.build(), wire.integer("modifiersMask")));
    }

    /// Cancels pending operations without redirecting them to another viewer.
    void disconnect(Connection peer) {
        downloads.values().removeIf(target -> target.peer == peer);
        for (long id : List.copyOf(pending.keySet())) {
            @Nullable Request request = pending.get(id);
            if (request != null && request.peer == peer) {
                pending.remove(id);
                request.reply.complete(List.of());
            }
        }
    }

    /// Removes all host-owned snapshots without following links.
    @Override public void close() {
        if (directory == null) return;
        try {
            @Unmodifiable List<Path> files;
            try (var paths = Files.walk(directory)) {
                files = paths.sorted(Comparator.reverseOrder()).toList();
            }
            for (var path : files) Files.deleteIfExists(path);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
