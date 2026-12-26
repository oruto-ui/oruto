package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.dialog.FileDialogRequest;
import org.glavo.oruto.spi.dialog.FileDownloadCapability;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.surface.DropAction;
import org.glavo.oruto.spi.surface.DropEffect;
import org.glavo.oruto.spi.surface.HostDropEvent;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.widgets.editor.DocumentSnapshot;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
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
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// UTF-8 file open/save/drop coordinator for the Code Editor page.
@NotNullByDefault
final class NoteFiles implements EditorPage.FileActions {
    /// Gallery state providing active localization messages.
    private final GalleryState state;
    /// Virtual-thread executor performing disk I/O off the UI thread.
    private final ExecutorService jobs;
    /// Dialog owner surface.
    private final WindowSurface window;
    /// Window session providing the mounted environment.
    private final WindowHostSession session;
    /// Download staging capability for browser hosts.
    private final @Nullable FileDownloadCapability downloads;
    /// Shared piece-table document.
    private final PieceTableDocument document;
    /// Active page signal.
    private final Signal<Integer> page;
    /// Editor destination page revealed on file drop.
    private final int editorPage;
    /// Latest localized transfer status function.
    private final Signal<Function<StudioMessages, String>> status = Signal.of(StudioMessages::dkDrop);

    /// Binds file operations to the given document and host session.
    NoteFiles(PlatformHost host, WindowSurface window, WindowHostSession session,
              PieceTableDocument document, Signal<Integer> page, int editorPage,
              ExecutorService jobs, GalleryState state) {
        this.state = state;
        this.jobs = jobs;
        this.window = window;
        this.session = session;
        this.document = document;
        this.page = page;
        this.editorPage = editorPage;
        this.downloads = host.queryCapability(FileDownloadCapability.class);
    }

    /// Returns the reactive localized status label.
    @Override public String status() {
        return status.get().apply(state.messages());
    }

    /// Returns the active root environment.
    private Environment environment() {
        return Objects.requireNonNull(session.runtime().root()).environment();
    }

    /// Opens an asynchronous OS file dialog for reading or saving UTF-8 text.
    @Override public void choose(boolean save) {
        @Nullable var dialogs = environment().get(Environment.FILE_DIALOG);
        if (dialogs == null) {
            status.set(StudioMessages::dkNoPicker);
            return;
        }
        var snapshot = document.snapshot();
        var ui = environment().get(Environment.UI_EXECUTOR);
        var m = state.messages();
        var filter = new FileFilter(m.dkTextFiles(), List.of("json", "txt", "java", "md"));
        var request = save
                ? FileDialogRequest.save(m.dkSaveDlg(), "oruto-studio.json", filter)
                : FileDialogRequest.open(m.dkOpenDlg(), filter);
        dialogs.showFileDialog(window, request).whenCompleteAsync((files, failure) -> {
            if (failure != null) status.set(StudioMessages::dkPickerFailed);
            else if (files.isEmpty()) status.set(StudioMessages::dkCancelled);
            else transfer(files.getFirst(), snapshot, save, ui);
        }, ui);
    }

    /// Executes file I/O on a worker thread and rejects stale reads after concurrent edits.
    private void transfer(Path path, DocumentSnapshot snapshot, boolean save, Executor ui) {
        status.set(save ? StudioMessages::dkSaving : StudioMessages::dkOpening);
        try {
            jobs.execute(() -> {
                try {
                    if (save) {
                        Files.writeString(path, snapshot.fullText());
                        postUi(ui, () -> {
                            try {
                                if (downloads != null) downloads.download(path);
                                status.set(downloads == null
                                        ? m -> m.dkSaved(fileName(path))
                                        : StudioMessages::dkDownload);
                            } catch (IllegalArgumentException | UncheckedIOException unavailable) {
                                status.set(StudioMessages::dkNoDownload);
                            }
                        });
                    } else {
                        String text = Files.readString(path);
                        postUi(ui, () -> {
                            if (document.snapshot() != snapshot) status.set(StudioMessages::dkChanged);
                            else replace(text, m -> m.dkOpened(fileName(path)));
                        });
                    }
                } catch (IOException | SecurityException ex) {
                    postUi(ui, () -> status.set(m -> save
                            ? m.dkSaveFailed(fileName(path))
                            : m.dkOpenFailed(fileName(path))));
                }
            });
        } catch (RejectedExecutionException stopped) {
            status.set(StudioMessages::dkClosed);
        }
    }

    /// Returns the display file name, falling back to the full path string for root paths.
    private static String fileName(Path path) {
        @Nullable Path name = path.getFileName();
        return name == null ? path.toString() : name.toString();
    }

    /// Posts a status callback while ignoring shutdown rejections.
    private static void postUi(Executor ui, Runnable action) {
        try {
            ui.execute(action);
        } catch (RejectedExecutionException ignored) {
            // Host is shutting down.
        }
    }

    /// Replaces the entire document as a single undoable edit.
    private void replace(String text, Function<StudioMessages, String> message) {
        document.replace(0, document.snapshot().length(), text);
        status.set(message);
    }

    /// Handles dropped file URIs or literal plain text payloads.
    DropEffect drop(HostDropEvent event) {
        if (event.action() == DropAction.LEAVE) return DropEffect.NONE;
        if (event.action() != DropAction.DROP) return DropEffect.COPY;
        page.set(editorPage);
        byte @Nullable [] paths = event.data().getBytes(DataTransfer.TEXT_URI_LIST);
        if (paths != null) {
            var file = new String(paths, StandardCharsets.UTF_8).lines()
                    .filter(line -> line.startsWith("file:///")).findFirst();
            if (file.isPresent()) {
                try {
                    var path = Path.of(URI.create(file.get()));
                    transfer(path, document.snapshot(), false, environment().get(Environment.UI_EXECUTOR));
                    return DropEffect.COPY;
                } catch (IllegalArgumentException ex) {
                    status.set(StudioMessages::dkInvalidUri);
                    return DropEffect.NONE;
                }
            }
        }
        @Nullable String text = event.data().getText();
        if (text == null) return DropEffect.NONE;
        replace(text, StudioMessages::dkInserted);
        return DropEffect.COPY;
    }
}
