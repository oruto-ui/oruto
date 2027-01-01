package org.glavo.oruto.platform.wasm;

import org.glavo.oruto.base.geometry.IntRect;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.function.Supplier;

/// Presents damaged RGBA bands to a reusable browser 2D context.
@NotNullByDefault
final class WasmSoftwareOutput {
    /// Selects a compatible canvas when the first frame arrives.
    private final Supplier<JSObject> canvas;
    /// Packed words have red in the low byte and alpha in the high byte.
    private static final ValueLayout.OfInt RGBA = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);
    /// One bounded transfer band, reused synchronously across frames.
    private int @Nullable [] packed;
    /// Canvas-local drawing context and reusable ImageData.
    private @Nullable JSObject output;

    /// Defers context acquisition so initial GPU negotiation remains possible.
    WasmSoftwareOutput(Supplier<JSObject> canvas) {
        this.canvas = canvas;
    }

    /// Whether the current canvas has been claimed for software rendering.
    boolean hasContext() {
        return output != null;
    }

    /// Drops transfer storage on a resize or loss of visibility.
    void discardBand() {
        packed = null;
    }

    /// Forgets the previous drawing context and its storage.
    void release() {
        discardBand();
        output = null;
    }

    /// Obtains the canvas context and bounded word buffer on first software use.
    private int[] transferBuffer() {
        if (output == null) {
            output = createOutput(canvas.get());
        }
        if (packed == null) packed = new int[RegionCanvasFrames.BUDGET / 4];
        return packed;
    }

    /// Sends region-local rows to their absolute location in the retaining canvas.
    void presentRegion(long id, int fullWidth, int fullHeight, IntRect region, int stride, MemorySegment pixels) {
        int[] band = transferBuffer();
        int w = region.width(), h = region.height();
        for (int row = 0; row < h; row++) {
            MemorySegment.copy(pixels, RGBA, (long) row * stride, band, row * w, w);
        }
        put(Objects.requireNonNull(output), fullWidth, fullHeight, w, h, region.x(), region.y(), w, h, band);
    }

    /// Sends only damaged pixels from a legacy full-frame lease.
    void present(long id, int width, int height, int stride, boolean bgra,
                 MemorySegment pixels, @Nullable IntRect damage) {
        int[] band = transferBuffer();
        int bandWidth = Math.min(width, band.length);
        int bandHeight = Math.min(height, band.length / bandWidth);
        int left = damage == null ? 0 : damage.x();
        int top = damage == null ? 0 : damage.y();
        int right = damage == null ? width : damage.right();
        int bottom = damage == null ? height : damage.bottom();
        for (int y = top; y < bottom; y += bandHeight) {
            int h = Math.min(bandHeight, bottom - y);
            for (int x = left; x < right; x += bandWidth) {
                int w = Math.min(bandWidth, right - x);
                for (int row = 0; row < h; row++) {
                    long offset = (long) (y + row) * stride + x * 4L;
                    MemorySegment.copy(pixels, RGBA, offset, band, row * w, w);
                }
                put(Objects.requireNonNull(output), width, height, bandWidth, bandHeight, x, y, w, h, band);
            }
        }
    }

    /// A failed adapter request normally leaves the original canvas unclaimed.
    @JS.Coerce
    @JS(args = {"canvas"}, value = "return !!canvas.getContext('2d');")
    static native boolean supportsSoftware(JSObject canvas);

    /// Keeps the reusable transfer image private to the binding.
    @JS(args = {"canvas"}, value = """
            const context = canvas.getContext("2d");
            if (!context) throw new Error("Canvas 2D unavailable");
            canvas.dataset.renderer = "cpu";
            return {context, image: null};
            """)
    private static native JSObject createOutput(JSObject canvas);

    /// Converts one premultiplied sRGB band to straight RGBA, clipping unused edge pixels.
    @JS.Coerce
    @JS(args = {"output", "width", "height", "bandWidth", "bandHeight", "x", "y", "w", "h", "data"}, value = """
            const canvas = output.context.canvas;
            if (canvas.width !== width) canvas.width = width;
            if (canvas.height !== height) canvas.height = height;
            if (!output.image || output.image.width !== bandWidth || output.image.height !== bandHeight) {
                output.image = new ImageData(bandWidth, bandHeight);
            }
            const bytes = output.image.data;
            const padding = (bandWidth - w) * 4;
            const end = bandWidth * h * 4;
            let i = 0, column = 0;
            // Iteration avoids a proxy property lookup for each numeric array index.
            for (const pixel of data) {
                const a = pixel >>> 24;
                const multiplier = a === 255 ? 1 : a ? 255 / a : 0;
                bytes[i++] = (pixel & 255) * multiplier;
                bytes[i++] = ((pixel >>> 8) & 255) * multiplier;
                bytes[i++] = ((pixel >>> 16) & 255) * multiplier;
                bytes[i++] = a;
                if (++column === w) {
                    column = 0;
                    i += padding;
                    if (i === end) break;
                }
            }
            output.context.putImageData(output.image, x, y, 0, 0, w, h);
            """)
    private static native void put(JSObject output, int width, int height, int bandWidth, int bandHeight,
                                   int x, int y, int w, int h, int[] data);
}
