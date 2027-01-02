package org.glavo.oruto.image.gif;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageDecodeCancelledException;
import org.glavo.oruto.image.gif.internal.GIFLZWEncoder;
import org.glavo.oruto.image.gif.internal.GIFParser;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java multi-frame animated GIF89a encoder with minimal dirty-subrect bounding box diffing
/// and exact disposal selection for opaque-to-transparent frame transitions.
@NotNullByDefault
public final class AnimatedGIFEncoder {
    /// ASCII bytes for {@code "GIF89a"}.
    private static final byte[] HEADER_89A = "GIF89a".getBytes(StandardCharsets.US_ASCII);
    /// ASCII bytes for {@code "NETSCAPE2.0"}.
    private static final byte[] NETSCAPE_ID = "NETSCAPE2.0".getBytes(StandardCharsets.US_ASCII);
    /// Maximum GIF canvas dimension allowed by unsigned 16-bit header fields.
    private static final int MAX_GIF_DIMENSION = 0xFFFF;
    /// Maximum GIF delay value in 10 ms centiseconds.
    private static final int MAX_DELAY_CENTISECONDS = 0xFFFF;

    /// Static encoder methods only.
    private AnimatedGIFEncoder() {}

    /// Encodes a sequence of frames to {@code output} without closing it.
    /// Floyd-Steinberg dithering is enabled when {@code !options.lossless() || options.quality() < 100}
    /// and automatically bypassed whenever a frame fits losslessly in the palette.
    public static void encodeAnimation(
            List<GIFFrame> frames,
            int loopCount,
            EncodeOptions options,
            OutputStream output
    ) throws IOException {
        Objects.requireNonNull(options);
        boolean dither = !options.lossless() || options.quality() < 100;
        encodeAnimation(frames, loopCount, dither, options, output);
    }

    /// Encodes a sequence of frames to {@code output} with explicit dithering control, without closing {@code output}.
    public static void encodeAnimation(
            List<GIFFrame> frames,
            int loopCount,
            boolean dither,
            EncodeOptions options,
            OutputStream output
    ) throws IOException {
        Objects.requireNonNull(frames);
        Objects.requireNonNull(options);
        Objects.requireNonNull(output);
        if (frames.isEmpty()) {
            throw new IllegalArgumentException("GIF requires at least one frame");
        }
        if (loopCount < 0 || loopCount > 0xFFFF) {
            throw new IllegalArgumentException("GIF loopCount must be in 0..65535: " + loopCount);
        }
        checkCancelled(options);

        var firstPixels = frames.getFirst().pixels();
        int width = firstPixels.width();
        int height = firstPixels.height();
        if (width <= 0 || height <= 0 || width > MAX_GIF_DIMENSION || height > MAX_GIF_DIMENSION) {
            throw new IllegalArgumentException("Invalid GIF dimensions: " + width + "x" + height);
        }
        for (int i = 1; i < frames.size(); i++) {
            var p = frames.get(i).pixels();
            if (p.width() != width || p.height() != height) {
                throw new IllegalArgumentException(
                        "All GIF frames must share canvas dimensions " + width + "x" + height);
            }
        }

        // Write GIF89a header and Logical Screen Descriptor (no GCT; each frame uses its own optimal LCT).
        output.write(HEADER_89A);
        writeU16LE(output, width);
        writeU16LE(output, height);
        output.write(0x70); // No GCT, 8-bit color resolution, unsorted.
        output.write(0);    // Background color index.
        output.write(0);    // Pixel aspect ratio.

        if (frames.size() > 1) {
            writeNetscapeLoopExtension(output, loopCount);
        }

        GIFLZWEncoder lzw = new GIFLZWEncoder();
        int frameCount = frames.size();
        int[] currRGBA = GIFPaletteQuantizer.extractRGBA(frames.getFirst().pixels());
        int[] nextRGBA = frameCount > 1 ? GIFPaletteQuantizer.extractRGBA(frames.get(1).pixels()) : currRGBA;
        int[] prevRGBA = currRGBA;
        boolean prevCleared = true;

        for (int i = 0; i < frameCount; i++) {
            checkCancelled(options);
            long durationNanos = frames.get(i).durationNanos();
            int delayCentiseconds = (int) Math.clamp(Math.round(durationNanos / 10_000_000.0), 0L, MAX_DELAY_CENTISECONDS);
            boolean hasNext = i + 1 < frameCount;
            boolean clearAfterThis = hasNext && hasOpaqueToTransparent(currRGBA, nextRGBA);

            int left, top, subW, subH, disposal;
            int[] subRGBA;

            if (clearAfterThis) {
                // Full-canvas RESTORE_BACKGROUND guarantees every opaque pixel that turns transparent in frame i+1 is cleared.
                left = 0;
                top = 0;
                subW = width;
                subH = height;
                subRGBA = currRGBA;
                disposal = GIFParser.DISPOSAL_RESTORE_BACKGROUND;
            } else {
                disposal = GIFParser.DISPOSAL_DO_NOT_DISPOSE;
                int[] bounds = prevCleared
                        ? opaqueBounds(currRGBA, width, height)
                        : diffBounds(prevRGBA, currRGBA, width, height);
                if (bounds == null) {
                    // Nothing visible or nothing changed: emit a minimal 1x1 transparent frame to preserve timing.
                    left = 0;
                    top = 0;
                    subW = 1;
                    subH = 1;
                    subRGBA = new int[]{0};
                } else {
                    left = bounds[0];
                    top = bounds[1];
                    subW = bounds[2];
                    subH = bounds[3];
                    if (prevCleared) {
                        subRGBA = extractSubRect(currRGBA, width, left, top, subW, subH);
                    } else {
                        subRGBA = extractDiffSubRect(prevRGBA, currRGBA, width, left, top, subW, subH);
                    }
                }
            }

            GIFPaletteQuantizer.Result quantized = GIFPaletteQuantizer.quantize(subRGBA, subW, subH, dither);
            writeGraphicControlExtension(output, disposal, quantized.transparentIndex(), delayCentiseconds);
            writeImageFrame(output, left, top, subW, subH, quantized, lzw);

            prevRGBA = currRGBA;
            prevCleared = clearAfterThis;
            if (hasNext) {
                currRGBA = nextRGBA;
                nextRGBA = (i + 2 < frameCount) ? GIFPaletteQuantizer.extractRGBA(frames.get(i + 2).pixels()) : currRGBA;
            }
        }

        output.write(GIFParser.TRAILER);
    }

    /// Encodes a sequence of frames into a byte array, wrapping any {@link IOException} in {@link UncheckedIOException}.
    public static byte[] encodeAnimationToBytes(List<GIFFrame> frames, int loopCount, EncodeOptions options) {
        var out = new ByteArrayOutputStream();
        try {
            encodeAnimation(frames, loopCount, options, out);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return out.toByteArray();
    }

    /// Returns true if any pixel transitions from opaque in {@code curr} to transparent in {@code next}.
    private static boolean hasOpaqueToTransparent(int[] curr, int[] next) {
        for (int i = 0; i < curr.length; i++) {
            if ((curr[i] & 0xFF) != 0 && (next[i] & 0xFF) == 0) {
                return true;
            }
        }
        return false;
    }

    /// Computes {@code [left, top, width, height]} of all opaque pixels, or {@code null} if all transparent.
    private static int @Nullable [] opaqueBounds(int[] rgba, int width, int height) {
        int minX = width, minY = height, maxX = -1, maxY = -1;
        int idx = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if ((rgba[idx++] & 0xFF) != 0) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
            }
        }
        if (maxX < minX) {
            return null;
        }
        return new int[]{minX, minY, maxX - minX + 1, maxY - minY + 1};
    }

    /// Computes {@code [left, top, width, height]} of pixels differing between {@code prev} and {@code curr},
    /// or {@code null} if identical.
    private static int @Nullable [] diffBounds(int[] prev, int[] curr, int width, int height) {
        int minX = width, minY = height, maxX = -1, maxY = -1;
        int idx = 0;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (prev[idx] != curr[idx]) {
                    if (x < minX) minX = x;
                    if (x > maxX) maxX = x;
                    if (y < minY) minY = y;
                    if (y > maxY) maxY = y;
                }
                idx++;
            }
        }
        if (maxX < minX) {
            return null;
        }
        return new int[]{minX, minY, maxX - minX + 1, maxY - minY + 1};
    }

    /// Copies a sub-rectangle out of a full-canvas normalized RGBA array.
    private static int[] extractSubRect(int[] src, int stride, int left, int top, int w, int h) {
        if (left == 0 && top == 0 && w == stride && src.length == w * h) {
            return src;
        }
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            System.arraycopy(src, (top + y) * stride + left, out, y * w, w);
        }
        return out;
    }

    /// Copies a dirty sub-rectangle, marking unchanged pixels transparent so prior canvas contents show through.
    private static int[] extractDiffSubRect(int[] prev, int[] curr, int stride, int left, int top, int w, int h) {
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) {
            int srcRow = (top + y) * stride + left;
            int dstRow = y * w;
            for (int x = 0; x < w; x++) {
                int c = curr[srcRow + x];
                out[dstRow + x] = (c == prev[srcRow + x]) ? 0 : c;
            }
        }
        return out;
    }

    /// Writes the {@code NETSCAPE2.0} looping application extension.
    private static void writeNetscapeLoopExtension(OutputStream output, int loopCount) throws IOException {
        output.write(GIFParser.EXTENSION_INTRODUCER);
        output.write(GIFParser.APP_EXTENSION_LABEL);
        output.write(11);
        output.write(NETSCAPE_ID);
        output.write(3);
        output.write(1);
        writeU16LE(output, loopCount);
        output.write(0);
    }

    /// Writes a Graphic Control Extension for a single frame.
    private static void writeGraphicControlExtension(
            OutputStream output,
            int disposal,
            int transparentIndex,
            int delayCentiseconds
    ) throws IOException {
        boolean hasTransparency = transparentIndex >= 0;
        int packed = ((disposal & 0x07) << 2) | (hasTransparency ? 1 : 0);
        output.write(GIFParser.EXTENSION_INTRODUCER);
        output.write(GIFParser.GCE_LABEL);
        output.write(4);
        output.write(packed);
        writeU16LE(output, delayCentiseconds);
        output.write(hasTransparency ? transparentIndex : 0);
        output.write(0);
    }

    /// Writes an Image Descriptor, Local Color Table, and LZW-compressed pixel data.
    private static void writeImageFrame(
            OutputStream output,
            int left,
            int top,
            int width,
            int height,
            GIFPaletteQuantizer.Result quantized,
            GIFLZWEncoder lzw
    ) throws IOException {
        int tableSize = quantized.colorTableSize();
        int sizeField = 0;
        while ((1 << (sizeField + 1)) < tableSize && sizeField < 7) {
            sizeField++;
        }
        output.write(GIFParser.IMAGE_DESCRIPTOR);
        writeU16LE(output, left);
        writeU16LE(output, top);
        writeU16LE(output, width);
        writeU16LE(output, height);
        output.write(0x80 | sizeField); // Has LCT, non-interlaced, unsorted.
        output.write(quantized.paletteRGB());

        int minCodeSize = GIFLZWEncoder.minCodeSizeForPalette(tableSize);
        lzw.encode(quantized.indices(), minCodeSize, output);
    }

    /// Writes an unsigned 16-bit integer in little-endian byte order.
    private static void writeU16LE(OutputStream output, int value) throws IOException {
        output.write(value & 0xFF);
        output.write((value >>> 8) & 0xFF);
    }

    /// Throws {@link ImageDecodeCancelledException} if cooperative cancellation was requested.
    private static void checkCancelled(EncodeOptions options) {
        if (options.cancellationToken().isCancelled()) {
            throw new ImageDecodeCancelledException("GIF encode cancelled");
        }
    }
}
