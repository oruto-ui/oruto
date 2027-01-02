package org.glavo.oruto.image.gif.internal;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageFrame;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Reusable stateful GIF89a canvas compositor supporting disposal methods 0..3,
/// clipped out-of-bounds frame rects, and output pixel format / alpha conversions.
@NotNullByDefault
public final class GIFCanvasCompositor implements AutoCloseable {
    /// Logical canvas width in pixels.
    private final int canvasWidth;
    /// Logical canvas height in pixels.
    private final int canvasHeight;
    /// Decode options specifying format, alpha mode, allocator, and cancellation.
    private final DecodeOptions options;
    /// Resolved output pixel format ({@code RGBA8_UNORM} or {@code BGRA8_UNORM}).
    private final PixelFormat outputFormat;
    /// Resolved output alpha mode ({@code STRAIGHT}, {@code PREMULTIPLIED}, or {@code OPAQUE}).
    private final AlphaMode outputAlphaMode;
    /// Reusable packed {@code 0xRRGGBBAA} logical canvas buffer.
    private final int[] canvas;
    /// Reusable LZW decoder holding flat 4096-entry dictionary arrays.
    private final GIFLZWDecoder lzwDecoder = new GIFLZWDecoder();
    /// Lazy backup buffer used only when a frame requests {@code RESTORE_PREVIOUS}.
    private int @Nullable [] previousSnapshot;
    /// Most recently rendered frame descriptor awaiting disposal prior to the next frame.
    private @Nullable GIFParser.FrameDescriptor pendingDispose;
    /// Whether this compositor has been closed.
    private boolean closed;

    /// Creates a reusable compositor for a logical canvas of {@code canvasWidth x canvasHeight}.
    public GIFCanvasCompositor(int canvasWidth, int canvasHeight, DecodeOptions options, AlphaMode defaultAlpha) {
        long pixels = (long) canvasWidth * (long) canvasHeight;
        if (pixels <= 0 || pixels > Integer.MAX_VALUE / 4L) {
            throw new ImageLimitExceededException("GIF canvas pixel count exceeds supported range");
        }
        long rgbaBytes = pixels * 4L;
        if (rgbaBytes > options.maxPixelBytes()) {
            throw new ImageLimitExceededException(
                    "GIF canvas size " + rgbaBytes + " exceeds limit of " + options.maxPixelBytes() + " bytes");
        }
        this.canvasWidth = canvasWidth;
        this.canvasHeight = canvasHeight;
        this.options = options;
        PixelFormat requestedFormat = options.preferredPixelFormat();
        if (requestedFormat == null) {
            this.outputFormat = PixelFormat.RGBA8_UNORM;
        } else if (requestedFormat == PixelFormat.RGBA8_UNORM || requestedFormat == PixelFormat.BGRA8_UNORM) {
            this.outputFormat = requestedFormat;
        } else {
            throw new UnsupportedImageFormatException("Unsupported GIF output pixel format: " + requestedFormat);
        }
        AlphaMode requestedAlpha = options.preferredAlphaMode();
        this.outputAlphaMode = requestedAlpha != null ? requestedAlpha : defaultAlpha;
        this.canvas = new int[(int) pixels];
    }

    /// Clears the canvas to transparent black and drops any pending disposal state.
    public void reset() {
        ensureOpen();
        Arrays.fill(canvas, 0);
        pendingDispose = null;
    }

    /// Applies prior disposal, decodes {@code frame} onto the canvas, and optionally snapshots the result.
    public @Nullable ImageFrame renderFrame(
            MemorySegment source,
            GIFParser.FrameDescriptor frame,
            int[] globalColorTable,
            boolean emitSnapshot
    ) {
        ensureOpen();
        GIFParser.checkCancelled(options.cancellationToken());

        // Apply disposal requested by the previous frame before rendering this frame.
        if (pendingDispose != null) {
            applyDisposal(pendingDispose);
            pendingDispose = null;
        }

        // Snapshot the clipped sub-rect before painting if this frame asks to restore previous contents.
        if (frame.disposalMethod() == GIFParser.DISPOSAL_RESTORE_PREVIOUS) {
            savePrevious(frame);
        }

        lzwDecoder.decodeFrame(
                source,
                frame,
                frame.activePalette(globalColorTable),
                canvas,
                canvasWidth,
                canvasHeight,
                options.cancellationToken()
        );

        pendingDispose = frame;
        if (!emitSnapshot) {
            return null;
        }
        return snapshot(frame);
    }

    /// Copies the clipped region covered by {@code frame} into the lazy backup buffer.
    private void savePrevious(GIFParser.FrameDescriptor frame) {
        int[] backup = previousSnapshot;
        if (backup == null) {
            backup = new int[canvas.length];
            previousSnapshot = backup;
        }
        int x0 = Math.max(0, frame.left());
        int y0 = Math.max(0, frame.top());
        int x1 = Math.min(canvasWidth, frame.left() + frame.width());
        int y1 = Math.min(canvasHeight, frame.top() + frame.height());
        if (x0 >= x1 || y0 >= y1) {
            return;
        }
        int len = x1 - x0;
        for (int y = y0; y < y1; y++) {
            int offset = y * canvasWidth + x0;
            System.arraycopy(canvas, offset, backup, offset, len);
        }
    }

    /// Applies disposal for {@code frame} to its clipped canvas rectangle.
    private void applyDisposal(GIFParser.FrameDescriptor frame) {
        int method = frame.disposalMethod();
        if (method == GIFParser.DISPOSAL_UNSPECIFIED || method == GIFParser.DISPOSAL_DO_NOT_DISPOSE) {
            return;
        }
        int x0 = Math.max(0, frame.left());
        int y0 = Math.max(0, frame.top());
        int x1 = Math.min(canvasWidth, frame.left() + frame.width());
        int y1 = Math.min(canvasHeight, frame.top() + frame.height());
        if (x0 >= x1 || y0 >= y1) {
            return;
        }
        if (method == GIFParser.DISPOSAL_RESTORE_BACKGROUND) {
            for (int y = y0; y < y1; y++) {
                int start = y * canvasWidth + x0;
                Arrays.fill(canvas, start, start + (x1 - x0), 0);
            }
        } else if (method == GIFParser.DISPOSAL_RESTORE_PREVIOUS && previousSnapshot != null) {
            int len = x1 - x0;
            for (int y = y0; y < y1; y++) {
                int offset = y * canvasWidth + x0;
                System.arraycopy(previousSnapshot, offset, canvas, offset, len);
            }
        }
    }

    /// Allocates a caller-owned {@link PixelBuffer} and converts the current canvas state into it.
    private ImageFrame snapshot(GIFParser.FrameDescriptor frame) {
        PixelBuffer buffer = options.allocator().allocate(
                canvasWidth, canvasHeight, outputFormat, outputAlphaMode, ColorSpace.SRGB);
        try {
            MemorySegment dst = buffer.segment();
            boolean isBGRA = outputFormat == PixelFormat.BGRA8_UNORM;
            boolean forceOpaque = outputAlphaMode == AlphaMode.OPAQUE;
            int rOff = isBGRA ? 2 : 0;
            int bOff = isBGRA ? 0 : 2;
            for (int y = 0; y < canvasHeight; y++) {
                long rowBase = buffer.rowOffset(y);
                int srcRow = y * canvasWidth;
                for (int x = 0; x < canvasWidth; x++) {
                    int rgba = canvas[srcRow + x];
                    int r = (rgba >>> 24) & 0xFF;
                    int g = (rgba >>> 16) & 0xFF;
                    int b = (rgba >>> 8) & 0xFF;
                    int a = forceOpaque ? 0xFF : (rgba & 0xFF);
                    if (outputAlphaMode == AlphaMode.PREMULTIPLIED && a < 255) {
                        r = (r * a + 127) / 255;
                        g = (g * a + 127) / 255;
                        b = (b * a + 127) / 255;
                    }
                    long off = rowBase + (long) x * 4L;
                    dst.set(JAVA_BYTE, off + rOff, (byte) r);
                    dst.set(JAVA_BYTE, off + 1, (byte) g);
                    dst.set(JAVA_BYTE, off + bOff, (byte) b);
                    dst.set(JAVA_BYTE, off + 3, (byte) a);
                }
            }
            return new ImageFrame(buffer, frame.durationNanos(), frame.index());
        } catch (RuntimeException | Error failure) {
            buffer.close();
            throw failure;
        }
    }

    /// Rejects operations after {@link #close()}.
    private void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("GIF compositor closed");
        }
    }

    /// Marks the compositor closed and clears buffer references.
    @Override
    public void close() {
        closed = true;
        previousSnapshot = null;
    }
}
