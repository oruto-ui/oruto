package org.glavo.oruto.example.gallery;

import org.glavo.oruto.platform.wasm.WasmResources;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;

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
        open(accept, Integer.MAX_VALUE, loaded, cancelled, failed);
    }

    /// Rejects oversized files before creating an object URL or copying bytes into Wasm.
    static void open(String accept, int maxBytes, BiConsumer<String, byte[]> loaded, Runnable cancelled,
                     Consumer<String> failed) {
        choose(JSString.of(accept), file -> {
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
        }, cancelled, () -> failed.accept(""));
    }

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
