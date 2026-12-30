package org.glavo.oruto.image.qoi.internal;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Bounded chunk reader retaining color history across row boundaries.
@NotNullByDefault
public final class QOIReader {
    /// Payload excluding header and terminator.
    private final MemorySegment chunks;
    /// Staged input for array-only byte reads.
    private final byte[] block = new byte[8192];
    /// Next source offset to stage.
    private long offset;
    /// Valid staged bytes.
    private int limit;
    /// Next staged byte.
    private int cursor;
    /// Previously encountered RGBA colors.
    private final int[] index = new int[64];
    /// Previous RGBA pixel.
    private int pixel = QOI.BLACK;
    /// Unconsumed copies in the active run.
    private int run;

    /// Starts a new payload.
    public QOIReader(MemorySegment chunks) {
        this.chunks = chunks;
    }

    /// Stops at row boundaries.
    public static void checkCancellation(DecodeOptions options) {
        if (options.cancellationToken().isCancelled()) {
            throw new ImageDecodeCancelledException("QOI decode cancelled");
        }
    }

    /// Reads one unsigned payload byte and never consumes the terminator.
    private int next() {
        if (cursor == limit) {
            limit = (int) Math.min(block.length, chunks.byteSize() - offset);
            if (limit == 0) {
                throw new CorruptImageException("Truncated QOI chunk");
            }
            MemorySegment.copy(chunks, JAVA_BYTE, offset, block, 0, limit);
            offset += limit;
            cursor = 0;
        }
        return block[cursor++] & 255;
    }

    /// Adds signed differences modulo 256 per channel.
    private int diff(int dr, int dg, int db) {
        return ((pixel >>> 24) + dr) << 24 | (((pixel >>> 16) + dg) & 255) << 16
                | (((pixel >>> 8) + db) & 255) << 8 | (pixel & 255);
    }

    /// Expands a chunk or advances an existing run.
    private int readPixel() {
        if (run > 0) {
            run--;
            return pixel;
        }
        int tag = next();
        if (tag >= 0xfe) {
            pixel = next() << 24 | next() << 16 | next() << 8 | (tag == 0xff ? next() : pixel & 255);
        } else {
            pixel = switch (tag >>> 6) {
                case 0 -> index[tag];
                case 1 -> diff((tag >> 4 & 3) - 2, (tag >> 2 & 3) - 2, (tag & 3) - 2);
                case 2 -> {
                    int dg = (tag & 63) - 32;
                    int delta = next();
                    yield diff(dg + (delta >> 4) - 8, dg, dg + (delta & 15) - 8);
                }
                default -> {
                    run = tag & 63;
                    yield pixel;
                }
            };
        }
        index[QOI.hash(pixel)] = pixel;
        return pixel;
    }

    /// Validates the entire stream while storing only the requested crop.
    public void decode(ImageHeader header, DecodeOptions options, IntRect crop, PixelBuffer output) {
        byte[] row = new byte[crop.width() * 4];
        int red = output.pixelFormat() == PixelFormat.RGBA8_UNORM ? 0 : 2;
        boolean opaque = header.alphaMode() == AlphaMode.OPAQUE;
        boolean premultiply = output.alphaMode() == AlphaMode.PREMULTIPLIED;
        var target = output.segment();
        for (int y = 0; y < header.height(); y++) {
            checkCancellation(options);
            boolean visible = y >= crop.y() && y < crop.bottom();
            int position = 0;
            for (int x = 0; x < header.width(); x++) {
                int rgba = readPixel();
                if (!visible || x < crop.x() || x >= crop.right()) {
                    continue;
                }
                int r = rgba >>> 24, g = rgba >>> 16 & 255, b = rgba >>> 8 & 255;
                int a = opaque ? 255 : rgba & 255;
                if (premultiply) {
                    r = QOI.premultiply(r, a);
                    g = QOI.premultiply(g, a);
                    b = QOI.premultiply(b, a);
                }
                row[position + red] = (byte) r;
                row[position + 1] = (byte) g;
                row[position + 2 - red] = (byte) b;
                row[position + 3] = (byte) a;
                position += 4;
            }
            if (visible) {
                MemorySegment.copy(row, 0, target, JAVA_BYTE, output.rowOffset(y - crop.y()), row.length);
            }
        }
        checkCancellation(options);
        if (run != 0 || cursor != limit || offset != chunks.byteSize()) {
            throw new CorruptImageException("Excess QOI pixel data");
        }
    }
}
