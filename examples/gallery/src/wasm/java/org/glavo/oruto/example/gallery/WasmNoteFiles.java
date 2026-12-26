package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;

/// UTF-8 editor transfers using the browser's file picker and downloads.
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

    /// Downloads a snapshot or replaces the unchanged document as one undoable edit.
    @Override public void choose(boolean save) {
        if (save) {
            request++;
            var snapshot = state.document.snapshot();
            WasmResources.download("oruto-studio.json", "application/json",
                    snapshot.fullText().getBytes(StandardCharsets.UTF_8));
            status.set(StudioMessages::dkDownload);
        } else {
            open(null);
        }
    }

    /// Applies the same stale-document check to the picker and file drops.
    void open(@Nullable JSObject file) {
        int current = ++request;
        var snapshot = state.document.snapshot();
        status.set(StudioMessages::dkOpening);
        WasmFilePicker.open(".json,.txt,.java,.md", file, Integer.MAX_VALUE, (name, bytes) -> complete(current, () -> {
            if (state.document.snapshot() != snapshot) {
                status.set(StudioMessages::dkChanged);
                return;
            }
            try {
                var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
                state.document.replace(0, snapshot.length(), text);
                status.set(m -> m.dkOpened(name));
            } catch (CharacterCodingException _) {
                status.set(m -> m.dkOpenFailed(name));
            }
        }), () -> complete(current, () -> status.set(StudioMessages::dkCancelled)),
                name -> complete(current, () -> status.set(m -> name.isEmpty()
                        ? m.dkPickerFailed() : m.dkOpenFailed(name))));
    }

    /// Ignores late callbacks after another transfer or window close.
    private void complete(int current, Runnable action) {
        if (request == current && !session.runtime().isClosed()) session.runtime().runEventBatch(action);
    }
}
