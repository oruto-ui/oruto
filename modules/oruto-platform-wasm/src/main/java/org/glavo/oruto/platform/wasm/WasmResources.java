package org.glavo.oruto.platform.wasm;

import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.function.Consumer;

/// Asynchronous binary resources for browser-hosted Web Images.
@NotNullByDefault
public final class WasmResources {
    /// Static operations only.
    private WasmResources() {}

    /// Fetches a resource relative to the page URL. Exactly one callback runs on the browser thread.
    /// The caller owns the returned bytes. HTTP errors and failed requests deliver a diagnostic.
    public static void fetch(String url, Consumer<byte[]> onLoad, Consumer<String> onError) {
        Objects.requireNonNull(onLoad);
        Objects.requireNonNull(onError);
        request(JSString.of(Objects.requireNonNull(url)),
                data -> onLoad.accept(data.asString().getBytes(StandardCharsets.ISO_8859_1)),
                error -> onError.accept(error.asString()));
    }

    /// Carries each octet in one code unit, bounding the argument count of fromCharCode.
    @JS(args = {"url", "loaded", "failed"}, value = """
            fetch(url).then(response => {
                if (!response.ok) throw new Error(url + " (HTTP " + response.status + ")");
                return response.arrayBuffer();
            }).then(buffer => {
                const bytes = new Uint8Array(buffer);
                const parts = [];
                for (let i = 0; i < bytes.length; i += 8192)
                    parts.push(String.fromCharCode(...bytes.subarray(i, i + 8192)));
                return parts.join("");
            }).then(loaded, error => failed(String(error)));
            """)
    private static native void request(JSString url, Consumer<JSString> loaded, Consumer<JSString> failed);
}
