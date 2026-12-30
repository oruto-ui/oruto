package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.spi.dialog.FileTransferPayload;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;

/// GraalVM Web Image driver implementing file selection, reading, and downloads via DOM APIs.
@NotNullByDefault
public final class WasmFileTransferBrowserDriver implements WasmFileTransferBinding.Driver {
    /// Creates a browser file transfer driver.
    WasmFileTransferBrowserDriver() {}

    /// Opens a fresh `<input type="file">` so picking the same file twice still fires `change`.
    @Override public void openFile(String accept, int maxBytes, Consumer<FileTransferPayload> onLoaded,
                                   Runnable onCancelled, Consumer<Throwable> onFailed) {
        choose(JSString.of(accept),
                file -> readBrowserFile(file, maxBytes, onLoaded, name -> onFailed.accept(
                        new IllegalArgumentException("Failed to read file: " + name))),
                onCancelled,
                () -> onFailed.accept(new IllegalStateException("File picker unavailable")));
    }

    /// Starts a browser download using the supplied bytes and MIME type.
    @Override public void saveFile(String fileName, String mimeType, byte[] data) {
        WasmResources.download(fileName, mimeType, data);
    }

    /// Validates `file.size` before creating an object URL or copying bytes into WebAssembly memory.
    public static void readBrowserFile(JSObject file, int maxBytes,
                                       Consumer<FileTransferPayload> onLoaded,
                                       Consumer<String> onRejected) {
        String name = fileName(file);
        double size = fileSize(file);
        if (!Double.isFinite(size) || size > maxBytes) {
            onRejected.accept(name);
            return;
        }
        String mime = fileMime(file);
        var url = objectURL(file);
        WasmResources.fetch(url.asString(), bytes -> {
            revoke(url);
            if (bytes.length > maxBytes) {
                onRejected.accept(name);
                return;
            }
            onLoaded.accept(new FileTransferPayload(name, mime, bytes));
        }, _ -> {
            revoke(url);
            onRejected.accept(name);
        });
    }

    /// Returns a non-blank file name from a DOM `File`.
    @JS.Coerce
    @JS(args = {"file"}, value = "return (typeof file?.name === 'string' && file.name.trim()) ? file.name : 'file';")
    private static native String fileName(JSObject file);

    /// Returns the numeric byte length reported by a DOM `File`.
    @JS.Coerce
    @JS(args = {"file"}, value = "return Number(file?.size);")
    private static native double fileSize(JSObject file);

    /// Returns a non-blank MIME type from a DOM `File`, defaulting to `application/octet-stream`.
    @JS.Coerce
    @JS(args = {"file"}, value = """
            return (typeof file?.type === 'string' && file.type.trim()) ? file.type : 'application/octet-stream';
            """)
    private static native String fileMime(JSObject file);

    /// Opens a fresh file input element and delivers selection, cancel, or launch failure.
    @JS(args = {"accept", "selected", "cancelled", "failed"}, value = """
            const input = document.createElement("input");
            input.type = "file";
            input.accept = accept;
            input.onchange = () => {
                const file = input.files && input.files[0];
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
    private static native void choose(JSString accept, Consumer<JSObject> selected,
                                      Runnable cancelled, Runnable failed);

    /// Exposes a local file temporarily to the binary fetch helper.
    @JS(args = {"file"}, value = "return URL.createObjectURL(file);")
    private static native JSString objectURL(JSObject file);

    /// Releases the temporary object URL after the fetch completes or fails.
    @JS(args = {"url"}, value = "URL.revokeObjectURL(url);")
    private static native void revoke(JSString url);
}
