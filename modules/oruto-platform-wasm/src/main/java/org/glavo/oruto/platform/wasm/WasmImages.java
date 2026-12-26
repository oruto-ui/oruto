package org.glavo.oruto.platform.wasm;

import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.function.Consumer;

/// Asynchronous browser codecs for tightly packed sRGB images.
@NotNullByDefault
public final class WasmImages {
    /// Static operations only.
    private WasmImages() {}

    /// Caller-owned straight RGBA8 pixels and the time spent decoding and reading them in the browser.
    @NotNullByDefault
    public record Decoded(int width, int height, byte[] pixels, long decodeMicros) {}

    /// Encodes a straight RGBA8 snapshot as PNG on the browser thread.
    public static void encodePng(int width, int height, byte[] pixels, Consumer<byte[]> loaded, Consumer<String> failed) {
        if (width <= 0 || height <= 0 || (long) width * height != pixels.length / 4 || pixels.length % 4 != 0) {
            throw new IllegalArgumentException("Invalid RGBA dimensions");
        }
        WasmResources.read(encode(width, height, pixels), loaded, failed);
    }

    /// Decodes the first frame of a browser-supported image. Bounds the pixel transfer into Wasm.
    public static void decode(byte[] encoded, int maxPixels, Consumer<Decoded> loaded, Consumer<String> failed) {
        if (maxPixels <= 0) throw new IllegalArgumentException("Invalid pixel limit");
        var result = start(encoded, maxPixels);
        WasmResources.read(buffer(result), bytes -> loaded.accept(new Decoded(
                result.get("width", Integer.class), result.get("height", Integer.class), bytes,
                Math.max(1L, Math.round(result.get("elapsed", Double.class) * 1000)))), failed);
    }

    /// Preserves unsigned color components when copying Java bytes into ImageData.
    @JS.Coerce
    @JS(args = {"width", "height", "pixels"}, value = """
            return (async () => {
                const canvas = document.createElement("canvas");
                canvas.width = width;
                canvas.height = height;
                const rgba = new Uint8ClampedArray(new Uint8Array(pixels).buffer);
                canvas.getContext("2d").putImageData(new ImageData(rgba, width, height), 0, 0);
                const blob = await new Promise(resolve => canvas.toBlob(resolve, "image/png"));
                if (!blob) throw new Error("PNG encoding failed");
                return blob.arrayBuffer();
            })();
            """)
    private static native JSObject encode(int width, int height, byte[] pixels);

    /// Retains dimensions beside the promise so concurrent decodes cannot overwrite each other.
    @JS.Coerce
    @JS(args = {"encoded", "maxPixels"}, value = """
            const result = {};
            result.buffer = (async () => {
                const blob = new Blob([new Uint8Array(encoded)]);
                const start = performance.now();
                const bitmap = await createImageBitmap(blob);
                try {
                    const {width, height} = bitmap;
                    if (width * height > maxPixels) throw new Error("Image exceeds pixel limit");
                    const canvas = document.createElement("canvas");
                    result.width = canvas.width = width;
                    result.height = canvas.height = height;
                    const context = canvas.getContext("2d");
                    context.drawImage(bitmap, 0, 0);
                    const data = context.getImageData(0, 0, width, height).data;
                    result.elapsed = performance.now() - start;
                    return data.buffer;
                } finally {
                    bitmap.close();
                }
            })();
            return result;
            """)
    private static native JSObject start(byte[] encoded, int maxPixels);

    /// Returns the pending RGBA buffer.
    @JS(args = "result", value = "return result.buffer;")
    private static native JSObject buffer(JSObject result);
}
