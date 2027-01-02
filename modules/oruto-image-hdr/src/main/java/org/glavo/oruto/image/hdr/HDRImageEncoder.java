package org.glavo.oruto.image.hdr;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.hdr.internal.HDRColor;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;

/// Radiance HDR ({@code 32-bit_rle_rgbe}) writer supporting {@link PixelFormat#RGBA16_FLOAT} and
/// linear-converted 8/16-bit source buffers. Uses adaptive new RLE for scanline widths in {@code [8, 32767]}
/// and uncompressed 4-byte RGBE otherwise.
@NotNullByDefault
public final class HDRImageEncoder implements ImageEncoder {
    /// Shared stateless encoder instance.
    public static final HDRImageEncoder INSTANCE = new HDRImageEncoder();
    /// Output batch buffer size avoiding per-byte writes to unbuffered streams.
    private static final int BUFFER_SIZE = 16384;
    /// Minimum scanline width for Radiance adaptive new RLE.
    private static final int MIN_RLE_WIDTH = 8;
    /// Maximum scanline width for Radiance adaptive new RLE.
    private static final int MAX_RLE_WIDTH = 32767;

    /// Buffered output writer flushing directly to the caller's stream.
    @NotNullByDefault
    private static final class Writer {
        /// Caller-owned target stream.
        private final OutputStream output;
        /// Staging byte array.
        private final byte[] buffer = new byte[BUFFER_SIZE];
        /// Number of valid bytes in {@link #buffer}.
        private int position;

        /// Creates a buffered writer over {@code output}.
        private Writer(OutputStream output) {
            this.output = output;
        }

        /// Ensures room for at least {@code count} bytes in {@link #buffer}.
        private void ensure(int count) throws IOException {
            if (position + count > buffer.length) {
                flush();
            }
        }

        /// Writes one byte.
        private void writeByte(int value) throws IOException {
            ensure(1);
            buffer[position++] = (byte) value;
        }

        /// Writes a byte slice.
        private void writeBytes(byte[] bytes, int offset, int length) throws IOException {
            if (length >= buffer.length) {
                flush();
                output.write(bytes, offset, length);
                return;
            }
            ensure(length);
            System.arraycopy(bytes, offset, buffer, position, length);
            position += length;
        }

        /// Writes an ASCII string.
        private void writeASCII(String text) throws IOException {
            byte[] bytes = text.getBytes(StandardCharsets.US_ASCII);
            writeBytes(bytes, 0, bytes.length);
        }

        /// Flushes any buffered bytes to {@link #output}.
        private void flush() throws IOException {
            if (position > 0) {
                output.write(buffer, 0, position);
                position = 0;
            }
        }
    }

    /// Creates a stateless Radiance HDR encoder.
    public HDRImageEncoder() {}

    /// Identifies the Radiance HDR format.
    @Override
    public ImageFormat format() {
        return ImageFormat.HDR;
    }

    /// Writes a Radiance HDR image without closing {@code source} or {@code output}.
    /// {@link PixelFormat#R8_UNORM} buffers are expanded to grayscale {@code (r, r, r)}.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        var format = source.pixelFormat();
        switch (format) {
            case RGBA16_FLOAT, RGBA8_UNORM, BGRA8_UNORM, RGBA16_UNORM, R8_UNORM -> {}
        }
        int width = source.width();
        int height = source.height();
        boolean premultiplied = source.alphaMode() == AlphaMode.PREMULTIPLIED;
        boolean linear = source.colorSpace().isLinear();
        var storage = source.segment();

        options.cancellationToken().throwIfCancelled();

        var writer = new Writer(output);
        writer.writeASCII("#?RADIANCE\nFORMAT=32-bit_rle_rgbe\n\n-Y " + height + " +X " + width + "\n");

        byte[] rCh = new byte[width];
        byte[] gCh = new byte[width];
        byte[] bCh = new byte[width];
        byte[] eCh = new byte[width];
        boolean useRLE = width >= MIN_RLE_WIDTH && width <= MAX_RLE_WIDTH;

        for (int y = 0; y < height; y++) {
            options.cancellationToken().throwIfCancelled();
            long rowOffset = source.rowOffset(y);
            convertScanline(storage, rowOffset, width, format, premultiplied, linear, rCh, gCh, bCh, eCh);
            if (useRLE) {
                writer.writeByte(0x02);
                writer.writeByte(0x02);
                writer.writeByte((width >>> 8) & 0xFF);
                writer.writeByte(width & 0xFF);
                writeAdaptiveRLEChannel(writer, rCh, width);
                writeAdaptiveRLEChannel(writer, gCh, width);
                writeAdaptiveRLEChannel(writer, bCh, width);
                writeAdaptiveRLEChannel(writer, eCh, width);
            } else {
                for (int x = 0; x < width; x++) {
                    writer.writeByte(rCh[x] & 0xFF);
                    writer.writeByte(gCh[x] & 0xFF);
                    writer.writeByte(bCh[x] & 0xFF);
                    writer.writeByte(eCh[x] & 0xFF);
                }
            }
        }
        writer.flush();
    }

    /// Converts one source pixel row into separated {@code R, G, B, E} channel arrays.
    private static void convertScanline(MemorySegment storage, long rowOffset, int width, PixelFormat format,
                                        boolean premultiplied, boolean linear,
                                        byte[] rCh, byte[] gCh, byte[] bCh, byte[] eCh) {
        switch (format) {
            case RGBA16_FLOAT -> {
                for (int x = 0; x < width; x++) {
                    long offset = rowOffset + (long) x * 8L;
                    float r = Float.float16ToFloat(storage.get(JAVA_SHORT_UNALIGNED, offset));
                    float g = Float.float16ToFloat(storage.get(JAVA_SHORT_UNALIGNED, offset + 2));
                    float b = Float.float16ToFloat(storage.get(JAVA_SHORT_UNALIGNED, offset + 4));
                    if (premultiplied) {
                        float a = Float.float16ToFloat(storage.get(JAVA_SHORT_UNALIGNED, offset + 6));
                        if (a > 0.0f) {
                            r /= a;
                            g /= a;
                            b /= a;
                        } else {
                            r = 0.0f;
                            g = 0.0f;
                            b = 0.0f;
                        }
                    }
                    if (!linear) {
                        r = HDRColor.srgbToLinear(r);
                        g = HDRColor.srgbToLinear(g);
                        b = HDRColor.srgbToLinear(b);
                    }
                    HDRColor.encodeRGBE(r, g, b, rCh, gCh, bCh, eCh, x);
                }
            }
            case RGBA8_UNORM, BGRA8_UNORM -> {
                int redOffset = format == PixelFormat.RGBA8_UNORM ? 0 : 2;
                int blueOffset = format == PixelFormat.RGBA8_UNORM ? 2 : 0;
                for (int x = 0; x < width; x++) {
                    long offset = rowOffset + (long) x * 4L;
                    float r = (storage.get(JAVA_BYTE, offset + redOffset) & 0xFF) / 255.0f;
                    float g = (storage.get(JAVA_BYTE, offset + 1) & 0xFF) / 255.0f;
                    float b = (storage.get(JAVA_BYTE, offset + blueOffset) & 0xFF) / 255.0f;
                    if (premultiplied) {
                        float a = (storage.get(JAVA_BYTE, offset + 3) & 0xFF) / 255.0f;
                        if (a > 0.0f) {
                            r /= a;
                            g /= a;
                            b /= a;
                        } else {
                            r = 0.0f;
                            g = 0.0f;
                            b = 0.0f;
                        }
                    }
                    if (!linear) {
                        r = HDRColor.srgbToLinear(r);
                        g = HDRColor.srgbToLinear(g);
                        b = HDRColor.srgbToLinear(b);
                    }
                    HDRColor.encodeRGBE(r, g, b, rCh, gCh, bCh, eCh, x);
                }
            }
            case RGBA16_UNORM -> {
                for (int x = 0; x < width; x++) {
                    long offset = rowOffset + (long) x * 8L;
                    float r = (storage.get(JAVA_SHORT_UNALIGNED, offset) & 0xFFFF) / 65535.0f;
                    float g = (storage.get(JAVA_SHORT_UNALIGNED, offset + 2) & 0xFFFF) / 65535.0f;
                    float b = (storage.get(JAVA_SHORT_UNALIGNED, offset + 4) & 0xFFFF) / 65535.0f;
                    if (premultiplied) {
                        float a = (storage.get(JAVA_SHORT_UNALIGNED, offset + 6) & 0xFFFF) / 65535.0f;
                        if (a > 0.0f) {
                            r /= a;
                            g /= a;
                            b /= a;
                        } else {
                            r = 0.0f;
                            g = 0.0f;
                            b = 0.0f;
                        }
                    }
                    if (!linear) {
                        r = HDRColor.srgbToLinear(r);
                        g = HDRColor.srgbToLinear(g);
                        b = HDRColor.srgbToLinear(b);
                    }
                    HDRColor.encodeRGBE(r, g, b, rCh, gCh, bCh, eCh, x);
                }
            }
            case R8_UNORM -> {
                for (int x = 0; x < width; x++) {
                    float v = (storage.get(JAVA_BYTE, rowOffset + x) & 0xFF) / 255.0f;
                    if (!linear) {
                        v = HDRColor.srgbToLinear(v);
                    }
                    HDRColor.encodeRGBE(v, v, v, rCh, gCh, bCh, eCh, x);
                }
            }
        }
    }

    /// Encodes one separated channel using Radiance adaptive new RLE runs and literals.
    private static void writeAdaptiveRLEChannel(Writer writer, byte[] channel, int width) throws IOException {
        int i = 0;
        while (i < width) {
            byte value = channel[i];
            int runEnd = i + 1;
            while (runEnd < width && runEnd - i < 127 && channel[runEnd] == value) {
                runEnd++;
            }
            int runLen = runEnd - i;
            if (runLen >= 4) {
                writer.writeByte(128 + runLen);
                writer.writeByte(value & 0xFF);
                i = runEnd;
            } else {
                int literalStart = i;
                i = runEnd;
                while (i < width && i - literalStart < 128) {
                    int lookAhead = 1;
                    while (i + lookAhead < width && lookAhead < 4 && channel[i + lookAhead] == channel[i]) {
                        lookAhead++;
                    }
                    if (lookAhead == 4) {
                        break;
                    }
                    i++;
                }
                int literalLen = i - literalStart;
                writer.writeByte(literalLen);
                writer.writeBytes(channel, literalStart, literalLen);
            }
        }
    }
}
