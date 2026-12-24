package cloud.oruto.demo;

import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.spi.clipboard.DataTransfer;
import cloud.oruto.spi.dialog.FileDialogRequest;
import cloud.oruto.spi.dialog.FileDownloadCapability;
import cloud.oruto.spi.dialog.FileFilter;
import cloud.oruto.spi.host.PlatformHost;
import cloud.oruto.spi.surface.DropAction;
import cloud.oruto.spi.surface.DropEffect;
import cloud.oruto.spi.surface.HostDropEvent;
import cloud.oruto.spi.surface.WindowSurface;
import cloud.oruto.widgets.editor.DocumentSnapshot;
import cloud.oruto.widgets.editor.PieceTableDocument;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// UTF-8 file handoff for the notes page. Only the UI thread edits the live document.
@NotNullByDefault
final class NoteFiles {
    /// Supported picker suffixes.
    private static final FileFilter FILTER = new FileFilter("Text files", List.of("txt", "java", "md"));
    /// File tasks drained before host staging is retired.
    private final ExecutorService jobs;
    /// Dialog owner.
    private final WindowSurface window;
    /// Current environment source.
    private final WindowHostSession session;
    /// Present for hosts that stage downloads locally.
    private final @Nullable FileDownloadCapability downloads;
    /// Shared across page changes.
    private final PieceTableDocument notes;
    /// Active showcase page.
    private final Signal<Integer> page;
    /// Destination page revealed when a file is dropped.
    private final int notesPage;
    /// Latest operation result.
    private final Signal<String> status = Signal.of("Drop text or a file here");

    /// Binds file actions without requiring a mounted editor.
    NoteFiles(PlatformHost host, WindowSurface window, WindowHostSession session,
              PieceTableDocument notes, Signal<Integer> page, int notesPage, ExecutorService jobs) {
        this.jobs = jobs;
        this.window = window;
        this.session = session;
        this.notes = notes;
        this.page = page;
        this.notesPage = notesPage;
        downloads = host.queryCapability(FileDownloadCapability.class);
    }

    /// Reactive status label.
    String status() { return status.get(); }

    /// Environment of the mounted showcase.
    private Environment environment() {
        return Objects.requireNonNull(session.runtime().root()).environment();
    }

    /// Captures the current revision before opening a non-blocking picker.
    void choose(boolean save) {
        @Nullable var dialogs = environment().get(Environment.FILE_DIALOG);
        if (dialogs == null) {
            status.set("File picker unavailable");
            return;
        }
        var snapshot = notes.snapshot();
        var ui = environment().get(Environment.UI_EXECUTOR);
        var request = save ? FileDialogRequest.save("Save notes", "notes.txt", FILTER)
                : FileDialogRequest.open("Open notes", FILTER);
        dialogs.showFileDialog(window, request).whenCompleteAsync((files, failure) -> {
            if (failure != null) status.set("File picker failed");
            else if (files.isEmpty()) status.set("Cancelled");
            else transfer(files.getFirst(), snapshot, save, ui);
        }, ui);
    }

    /// Performs disk I/O off the event loop and rejects stale reads.
    private void transfer(Path path, DocumentSnapshot snapshot, boolean save, Executor ui) {
        status.set(save ? "Saving..." : "Opening...");
        try {
            jobs.execute(() -> {
                try {
                    if (save) {
                        Files.writeString(path, snapshot.fullText());
                        postUi(ui, () -> {
                            try {
                                if (downloads != null) downloads.download(path);
                                status.set(downloads == null ? "Saved " + path.getFileName() : "Download requested");
                            } catch (IllegalArgumentException | UncheckedIOException unavailable) {
                                status.set("Download unavailable");
                            }
                        });
                    } else {
                        String text = Files.readString(path);
                        postUi(ui, () -> {
                            if (notes.snapshot() != snapshot) status.set("Notes changed during open");
                            else replace(text, "Opened " + path.getFileName());
                        });
                    }
                } catch (IOException | SecurityException ex) {
                    postUi(ui, () -> status.set("Cannot " + (save ? "save " : "open ") + path.getFileName()));
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            status.set("Editor closed");
        }
    }

    /// Posts a UI status update while ignoring shutdown rejections.
    private static void postUi(Executor ui, Runnable action) {
        try {
            ui.execute(action);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Host is shutting down.
        }
    }

    /// Keeps replacement undoable as one edit.
    private void replace(String text, String message) {
        notes.replace(0, notes.snapshot().length(), text);
        status.set(message);
    }

    /// Accepts host-produced file URIs or literal text, never a path inferred from plain text.
    DropEffect drop(HostDropEvent event) {
        if (event.action() == DropAction.LEAVE) return DropEffect.NONE;
        if (event.action() != DropAction.DROP) return DropEffect.COPY;
        page.set(notesPage);
        byte @Nullable [] paths = event.data().getBytes(DataTransfer.TEXT_URI_LIST);
        if (paths != null) {
            var file = new String(paths, StandardCharsets.UTF_8).lines()
                    .filter(line -> line.startsWith("file:///")).findFirst();
            if (file.isPresent()) {
                try {
                    var path = Path.of(URI.create(file.get()));
                    transfer(path, notes.snapshot(), false, environment().get(Environment.UI_EXECUTOR));
                    return DropEffect.COPY;
                } catch (IllegalArgumentException ex) {
                    status.set("Invalid file URI");
                    return DropEffect.NONE;
                }
            }
        }
        @Nullable String text = event.data().getText();
        if (text == null) return DropEffect.NONE;
        replace(text, "Inserted dropped text");
        return DropEffect.COPY;
    }
}
