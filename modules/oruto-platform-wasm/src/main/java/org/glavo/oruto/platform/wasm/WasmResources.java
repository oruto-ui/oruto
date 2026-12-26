package org.glavo.oruto.platform.wasm;

import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Consumer;

/// Binary resource transfers for browser-hosted Web Images.
@NotNullByDefault
public final class WasmResources {
    /// Static operations only.
    private WasmResources() {}

    /// Fetches a resource relative to the page URL. Exactly one callback runs on the browser thread.
    /// The caller owns the returned bytes. HTTP errors and failed requests deliver a diagnostic.
    public static void fetch(String url, Consumer<byte[]> onLoad, Consumer<String> onError) {
        Objects.requireNonNull(onLoad);
        Objects.requireNonNull(onError);
        read(request(JSString.of(Objects.requireNonNull(url))), onLoad, onError);
    }

    /// Copies a browser promise's ArrayBuffer into a caller-owned byte array.
    static void read(JSObject promise, Consumer<byte[]> onLoad, Consumer<String> onError) {
        transfer(promise,
                data -> onLoad.accept(data.asString().getBytes(StandardCharsets.ISO_8859_1)),
                error -> onError.accept(error.asString()));
    }

    /// Requests a browser download with a suggested file name. Call during a user action.
    /// The browser receives a snapshot of the bytes and decides whether to save the file.
    public static void download(String filename, String mimeType, byte[] data) {
        save(Objects.requireNonNull(filename), Objects.requireNonNull(mimeType), Objects.requireNonNull(data));
    }

    /// Keeps the object URL alive until the browser can start the download.
    @JS.Coerce
    @JS(args = {"filename", "mimeType", "data"}, value = """
            const blob = new Blob([new Uint8Array(data)], {type: mimeType});
            const link = document.createElement("a");
            const url = URL.createObjectURL(blob);
            try {
                link.download = filename;
                link.href = url;
                document.body.append(link);
                link.click();
            } finally {
                link.remove();
                setTimeout(() => URL.revokeObjectURL(url), 30000);
            }
            """)
    private static native void save(String filename, String mimeType, byte[] data);

    /// Rejects non-success responses before reading their contents.
    @JS(args = {"url"}, value = """
            return fetch(url).then(response => {
                if (!response.ok) throw new Error(url + " (HTTP " + response.status + ")");
                return response.arrayBuffer();
            });
            """)
    private static native JSObject request(JSString url);

    /// Carries each octet in one code unit, bounding the argument count of fromCharCode.
    @JS(args = {"promise", "loaded", "failed"}, value = """
            promise.then(buffer => {
                const bytes = new Uint8Array(buffer);
                const parts = [];
                for (let i = 0; i < bytes.length; i += 8192)
                    parts.push(String.fromCharCode(...bytes.subarray(i, i + 8192)));
                return parts.join("");
            }).then(loaded, error => failed(String(error)));
            """)
    private static native void transfer(JSObject promise, Consumer<JSString> loaded, Consumer<JSString> failed);
}
