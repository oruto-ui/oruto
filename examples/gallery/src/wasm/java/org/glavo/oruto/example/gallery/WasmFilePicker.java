package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

/// Reads a single user-selected browser file without a server round trip.
@NotNullByDefault
final class WasmFilePicker {
    /// Static operations only.
    private WasmFilePicker() {}

    /// Call during a user action. Completion is asynchronous on the browser thread.
    /// The failure callback receives an empty name if the picker itself failed.
    static void open(String accept, BiConsumer<String, byte[]> loaded, Runnable cancelled, Consumer<String> failed) {
        open(accept, null, Integer.MAX_VALUE, loaded, cancelled, failed);
    }

    /// Rejects oversized files before creating an object URL or copying bytes into Wasm.
    static void open(String accept, @Nullable JSObject supplied, int maxBytes, BiConsumer<String, byte[]> loaded,
                     Runnable cancelled, Consumer<String> failed) {
        Consumer<JSObject> read = file -> {
            String name = file.get("name", String.class);
            if (file.get("size", Double.class) > maxBytes) {
                failed.accept(name);
                return;
            }
            var url = objectUrl(file);
            WasmResources.fetch(url.asString(), data -> {
                revoke(url);
                loaded.accept(name, data);
            }, _ -> {
                revoke(url);
                failed.accept(name);
            });
        };
        if (supplied == null) choose(JSString.of(accept), read, cancelled, () -> failed.accept(""));
        else read.accept(supplied);
    }

    /// Routes local files to the active page across renderer changes.
    static void bind(WindowHostSession session, GalleryState state, WasmNoteFiles notes, WasmGraphics graphics) {
        var detach = listen(file -> {
            if (session.runtime().isClosed()) return;
            session.runtime().runEventBatch(() -> {
                switch (state.page.peek()) {
                    case GalleryState.PAGE_EDITOR -> notes.open(file);
                    case GalleryState.PAGE_GRAPHICS -> graphics.open(file);
                }
            });
        }, file -> {
            if (!session.runtime().isClosed() && state.page.peek() == GalleryState.PAGE_GRAPHICS) {
                session.runtime().runEventBatch(() -> graphics.open(file));
            }
        });
        session.addCloseListener(() -> detach.invoke());
    }

    /// Suppresses file navigation on the canvas and leaves text clipboard events to the focused editor.
    @JS(args = {"dropped", "pasted"}, value = """
            const controller = new AbortController();
            const options = {signal: controller.signal};
            const canvas = event => event.target === document.getElementById("oruto");
            for (const type of ["dragover", "drop"]) document.addEventListener(type, event => {
                if (!canvas(event) || !event.dataTransfer?.types.includes("Files")) return;
                event.preventDefault();
                if (type === "dragover") event.dataTransfer.dropEffect = "copy";
                else if (event.dataTransfer.files.length) dropped(event.dataTransfer.files[0]);
            }, options);
            document.addEventListener("paste", event => {
                if (!canvas(event) || !event.clipboardData) return;
                const image = Array.from(event.clipboardData.files).find(file => file.type.startsWith("image/"));
                if (image) pasted(image);
            }, options);
            return () => controller.abort();
            """)
    private static native JSObject listen(Consumer<JSObject> dropped, Consumer<JSObject> pasted);

    /// Opens a fresh input so selecting the same file twice still fires a change event.
    @JS(args = {"accept", "selected", "cancelled", "failed"}, value = """
            const input = document.createElement("input");
            input.type = "file";
            input.accept = accept;
            input.onchange = () => {
                const file = input.files[0];
                if (file) selected(file);
                else cancelled();
            };
            input.oncancel = () => cancelled();
            try {
                input.click();
            } catch {
                queueMicrotask(() => failed());
            }
            """)
    private static native void choose(JSString accept, Consumer<JSObject> selected, Runnable cancelled, Runnable failed);

    /// Exposes the local file to the existing binary resource loader.
    @JS(args = {"file"}, value = "return URL.createObjectURL(file);")
    private static native JSString objectUrl(JSObject file);

    /// Releases the file once the browser has finished reading it.
    @JS(args = {"url"}, value = "URL.revokeObjectURL(url);")
    private static native void revoke(JSString url);
}
