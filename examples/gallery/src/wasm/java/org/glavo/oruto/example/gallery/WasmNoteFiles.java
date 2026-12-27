package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.dialog.FileFilter;
import org.glavo.oruto.spi.dialog.FileOpenRequest;
import org.glavo.oruto.spi.dialog.FileSaveRequest;
import org.glavo.oruto.spi.dialog.FileTransferCapability;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.glavo.oruto.widgets.editor.DocumentSnapshot;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;

/// UTF-8 editor transfers using [FileTransferCapability].
@NotNullByDefault
final class WasmNoteFiles implements EditorPage.FileActions {
    /// Document and translations shared across page changes.
    private final GalleryState state;
    /// Window receiving asynchronous file results.
    private final WindowHostSession session;
    /// Latest transfer status in the current language.
    private final Signal<Function<StudioMessages, String>> status = Signal.of(StudioMessages::ready);
    /// Only the latest action can replace the document or update its status.
    private int request;

    /// Keeps file operations alive when the user leaves the editor.
    WasmNoteFiles(GalleryState state, WindowHostSession session) {
        this.state = state;
        this.session = session;
    }

    /// Returns the localized status of the last action.
    @Override public String status() {
        return status.get().apply(state.messages());
    }

    /// Resolves the active file transfer capability from the environment or platform host.
    private @Nullable FileTransferCapability transfer() {
        @Nullable var root = session.runtime().root();
        if (root != null) {
            @Nullable var bound = root.environment().get(Environment.FILE_TRANSFER);
            if (bound != null) return bound;
        }
        return session.platformHost().queryCapability(FileTransferCapability.class);
    }

    /// Downloads a snapshot or replaces the unchanged document as one undoable edit.
    @Override public void choose(boolean save) {
        @Nullable var files = transfer();
        if (files == null) {
            status.set(StudioMessages::dkNoPicker);
            return;
        }
        var m = state.messages();
        var filter = new FileFilter(m.dkTextFiles(), List.of("json", "txt", "java", "md"));
        if (save) {
            int current = ++request;
            var snapshot = state.document.snapshot();
            var saveRequest = FileSaveRequest.of(m.dkSaveDlg(), "oruto-studio.json", "application/json", filter);
            files.saveFile(null, saveRequest, snapshot.fullText().getBytes(StandardCharsets.UTF_8))
                    .whenComplete((name, failure) -> complete(current, () -> {
                        if (failure != null) status.set(msg -> msg.dkSaveFailed("oruto-studio.json"));
                        else if (name == null) status.set(StudioMessages::dkCancelled);
                        else status.set(StudioMessages::dkDownload);
                    }));
        } else {
            int current = ++request;
            var snapshot = state.document.snapshot();
            status.set(StudioMessages::dkOpening);
            var openRequest = FileOpenRequest.of(m.dkOpenDlg(), filter);
            files.openFile(null, openRequest).whenComplete((payload, failure) -> complete(current, () -> {
                if (failure != null) status.set(StudioMessages::dkPickerFailed);
                else if (payload == null) status.set(StudioMessages::dkCancelled);
                else applyPayload(snapshot, payload);
            }));
        }
    }

    /// Applies the same stale-document and UTF-8 checks to dropped files.
    void open(FileTransferPayload payload) {
        request++;
        var snapshot = state.document.snapshot();
        status.set(StudioMessages::dkOpening);
        applyPayload(snapshot, payload);
    }

    /// Reports a dropped file that exceeded limits or could not be read.
    void rejected(String fileName) {
        int current = ++request;
        complete(current, () -> status.set(m -> fileName.isEmpty() ? m.dkPickerFailed() : m.dkOpenFailed(fileName)));
    }

    /// Decodes UTF-8 contents and replaces the document if it has not changed concurrently.
    private void applyPayload(DocumentSnapshot snapshot, FileTransferPayload payload) {
        if (state.document.snapshot() != snapshot) {
            status.set(StudioMessages::dkChanged);
            return;
        }
        String name = payload.fileName();
        try {
            var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload.copyBytes())).toString();
            state.document.replace(0, snapshot.length(), text);
            status.set(m -> m.dkOpened(name));
        } catch (CharacterCodingException _) {
            status.set(m -> m.dkOpenFailed(name));
        }
    }

    /// Ignores late callbacks after another transfer or window close.
    private void complete(int current, Runnable action) {
        if (request == current && !session.runtime().isClosed()) session.runtime().runEventBatch(action);
    }
}
