package org.glavo.oruto.image.qoi;

import org.glavo.oruto.image.qoi.internal.*;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageEncoder;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Lossless QOI writer for strided RGBA and BGRA pixels.
@NotNullByDefault
public final class QOIImageEncoder implements ImageEncoder {
    /// Output batch buffer avoiding per-byte writes to unbuffered streams.
    private static final int BUFFER_SIZE = 16384;

    /// Lightweight big-endian byte buffer flushing directly to the caller's stream.
    @NotNullByDefault
    private static final class Writer {
        private final OutputStream out;
        private final byte[] buf = new byte[BUFFER_SIZE];
        private int pos;

        Writer(OutputStream out) {
            this.out = out;
        }

        void ensure(int n) throws IOException {
            if (pos + n > buf.length) flush();
        }

        void writeByte(int v) throws IOException {
            ensure(1);
            buf[pos++] = (byte) v;
        }

        void writeInt(int v) throws IOException {
            ensure(4);
            buf[pos++] = (byte) (v >>> 24);
            buf[pos++] = (byte) (v >>> 16);
            buf[pos++] = (byte) (v >>> 8);
            buf[pos++] = (byte) v;
        }

        void writeLong(long v) throws IOException {
            writeInt((int) (v >>> 32));
            writeInt((int) v);
        }

        void flush() throws IOException {
            if (pos > 0) {
                out.write(buf, 0, pos);
                pos = 0;
            }
        }
    }

    /// Identifies the output container.
    @Override
    public ImageFormat format() {
        return ImageFormat.QOI;
    }

    /// Recovers straight channels with nearest rounding, using black at zero alpha.
    private static int straight(int channel, int alpha) {
        return alpha == 0 ? 0 : Math.min(255, (channel * 255 + alpha / 2) / alpha);
    }

    /// Emits a nonrepeating pixel with the smallest applicable chunk.
    private static void writePixel(Writer out, int[] index, int previous, int pixel) throws IOException {
        int slot = QOI.hash(pixel);
        if (index[slot] == pixel) {
            out.writeByte(slot);
            return;
        }
        index[slot] = pixel;
        if ((pixel & 255) != (previous & 255)) {
            out.writeByte(0xff);
            out.writeInt(pixel);
            return;
        }
        int dr = (byte) ((pixel >>> 24) - (previous >>> 24));
        int dg = (byte) ((pixel >>> 16) - (previous >>> 16));
        int db = (byte) ((pixel >>> 8) - (previous >>> 8));
        int rg = (byte) (dr - dg), bg = (byte) (db - dg);
        if (dr >= -2 && dr <= 1 && dg >= -2 && dg <= 1 && db >= -2 && db <= 1) {
            out.writeByte(0x40 | (dr + 2) << 4 | (dg + 2) << 2 | (db + 2));
        } else if (dg >= -32 && dg <= 31 && rg >= -8 && rg <= 7 && bg >= -8 && bg <= 7) {
            out.writeByte(0x80 | (dg + 32));
            out.writeByte((rg + 8) << 4 | (bg + 8));
        } else {
            out.writeInt(0xfe000000 | pixel >>> 8);
        }
    }

    /// Writes one complete image without taking ownership of the stream.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        int red = switch (source.pixelFormat()) {
            case RGBA8_UNORM -> 0;
            case BGRA8_UNORM -> 2;
            default -> throw new UnsupportedImageFormatException("QOI requires RGBA8 or BGRA8");
        };
        boolean opaque = source.alphaMode() == AlphaMode.OPAQUE;
        boolean premultiplied = source.alphaMode() == AlphaMode.PREMULTIPLIED;
        if (source.colorSpace() != ColorSpace.SRGB && source.colorSpace() != ColorSpace.LINEAR_SRGB) {
            throw new UnsupportedImageFormatException("QOI requires sRGB or linear sRGB");
        }
        long rowBytes = source.pixelFormat().minStrideBytes(source.width());
        if (rowBytes > Integer.MAX_VALUE - 8) {
            throw new ImageLimitExceededException("QOI row exceeds array size");
        }
        options.cancellationToken().throwIfCancelled();
        var storage = source.segment();
        var out = new Writer(output);
        out.writeInt(QOI.MAGIC);
        out.writeInt(source.width());
        out.writeInt(source.height());
        out.writeByte(opaque ? 3 : 4);
        out.writeByte(source.colorSpace() == ColorSpace.SRGB ? 0 : 1);

        int[] index = new int[64];
        byte[] row = new byte[(int) rowBytes];
        int previous = QOI.BLACK;
        int run = 0;
        for (int y = 0; y < source.height(); y++) {
            options.cancellationToken().throwIfCancelled();
            MemorySegment.copy(storage, JAVA_BYTE, source.rowOffset(y), row, 0, row.length);
            for (int i = 0; i < row.length; i += 4) {
                int r = row[i + red] & 255, g = row[i + 1] & 255, b = row[i + 2 - red] & 255;
                int a = opaque ? 255 : row[i + 3] & 255;
                if (premultiplied) {
                    r = straight(r, a);
                    g = straight(g, a);
                    b = straight(b, a);
                }
                int pixel = r << 24 | g << 16 | b << 8 | a;
                if (pixel == previous) {
                    if (++run == 62) {
                        out.writeByte(0xfd);
                        run = 0;
                    }
                } else {
                    if (run != 0) {
                        out.writeByte(0xc0 | (run - 1));
                        run = 0;
                    }
                    writePixel(out, index, previous, pixel);
                    previous = pixel;
                }
            }
        }
        if (run != 0) {
            out.writeByte(0xc0 | (run - 1));
        }
        out.writeLong(1);
        out.flush();
    }
}
