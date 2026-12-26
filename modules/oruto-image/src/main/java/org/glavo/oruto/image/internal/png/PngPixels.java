package org.glavo.oruto.image.internal.png;

import org.glavo.oruto.image.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.image.internal.png.Png.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Row-local sample expansion and conversion with no per-pixel segment access.
@NotNullByDefault
final class PngPixels {
    /// Encoded pixel model.
    private final PngMetadata info;
    /// Requested crop and representation.
    private final PngOutput output;
    /// Packed output row, reused across passes.
    private final byte[] row;
    /// Bytes per output pixel.
    private final int bytes;
    /// Source transparency keys, negative when absent.
    private final int redKey, greenKey, blueKey;

    /// Prepares output storage for exactly one cropped row.
    PngPixels(PngMetadata info, PngOutput output) {
        this.info = info;
        this.output = output;
        bytes = output.format().bytesPerPixel();
        row = new byte[bytes * output.crop().width()];
        boolean key = info.transparency.length != 0 && info.type != 3;
        redKey = key ? info.key(0) : -1;
        greenKey = key && info.type == 2 ? info.key(2) : -1;
        blueKey = key && info.type == 2 ? info.key(4) : -1;
    }

    /// Reads a packed sample after the leading filter byte.
    private int sample(byte[] raw, int index) {
        if (info.depth == 8) {
            return raw[index + 1] & 255;
        }
        if (info.depth == 16) {
            return (raw[2 * index + 1] & 255) << 8 | (raw[2 * index + 2] & 255);
        }
        int perByte = 8 / info.depth;
        int shift = 8 - info.depth * (index % perByte + 1);
        return (raw[index / perByte + 1] >>> shift) & ((1 << info.depth) - 1);
    }

    /// Writes an unsigned short in the native buffer order.
    private void put16(int pos, int value) {
        row[pos + HIGH] = (byte) (value >>> 8);
        row[pos + 1 - HIGH] = (byte) value;
    }

    /// Rounds a normalized 16-bit sample to eight bits.
    private static int narrow(int value) {
        return (value * 255 + 32768) / 65535;
    }

    /// Converts original samples after transparency comparison and before premultiplication.
    private void write(int pos, int r, int g, int b, int a) {
        if (bytes == 8) {
            if (info.depth != 16) {
                r *= 257;
                g *= 257;
                b *= 257;
                a *= 257;
            }
            if (output.alpha() == AlphaMode.PREMULTIPLIED) {
                r = (int) ((r * (long) a + 32767) / 65535);
                g = (int) ((g * (long) a + 32767) / 65535);
                b = (int) ((b * (long) a + 32767) / 65535);
            }
            put16(pos, r);
            put16(pos + 2, g);
            put16(pos + 4, b);
            put16(pos + 6, a);
            return;
        }
        if (info.depth == 16) {
            r = narrow(r);
            g = narrow(g);
            b = narrow(b);
            a = narrow(a);
        }
        if (bytes == 1) {
            row[pos] = (byte) r;
            return;
        }
        if (output.alpha() == AlphaMode.PREMULTIPLIED) {
            r = (r * a + 127) / 255;
            g = (g * a + 127) / 255;
            b = (b * a + 127) / 255;
        }
        int red = output.format() == PixelFormat.BGRA8_UNORM ? 2 : 0;
        row[pos + red] = (byte) r;
        row[pos + 1] = (byte) g;
        row[pos + 2 - red] = (byte) b;
        row[pos + 3] = (byte) a;
    }

    /// Expands one sample group, validating palette indices even outside the crop.
    private void unpack(byte[] raw, int i, int pos) {
        int max = info.depth == 16 ? 65535 : 255;
        switch (info.type) {
            case 0 -> {
                int value = sample(raw, i);
                int gray = info.depth < 8 ? value * 255 / ((1 << info.depth) - 1) : value;
                write(pos, gray, gray, gray, value == redKey ? 0 : max);
            }
            case 2, 6 -> {
                int start = i * (info.type == 2 ? 3 : 4);
                int r = sample(raw, start), g = sample(raw, start + 1), b = sample(raw, start + 2);
                int alpha = info.type == 6 ? sample(raw, start + 3)
                        : r == redKey && g == greenKey && b == blueKey ? 0 : max;
                write(pos, r, g, b, alpha);
            }
            case 3 -> {
                int index = sample(raw, i);
                int p = index * 3;
                require(p < info.palette.length, "PNG palette index out of range");
                if (pos >= 0) {
                    int alpha = index < info.transparency.length ? info.transparency[index] & 255 : 255;
                    write(pos, info.palette[p] & 255, info.palette[p + 1] & 255, info.palette[p + 2] & 255, alpha);
                }
            }
            case 4 -> {
                int gray = sample(raw, i * 2);
                write(pos, gray, gray, gray, sample(raw, i * 2 + 1));
            }
        }
    }

    /// Paints clipped Adam7 blocks. Earlier passes are constant over each new block's height.
    void paint(byte[] raw, PngPass pass, int y, PixelBuffer target) {
        var crop = output.crop();
        int top = Math.max(crop.y(), y);
        int bottom = y + Math.min(pass.blockHeight(), info.height - y);
        bottom = Math.min(bottom, crop.bottom());
        boolean visible = top < bottom;
        var storage = target.segment();
        if (visible && pass.dx() > pass.blockWidth()) {
            MemorySegment.copy(storage, JAVA_BYTE, target.rowOffset(top - crop.y()), row, 0, row.length);
        }
        int count = pass.width(info.width);
        for (int i = 0; i < count; i++) {
            int x = pass.x() + i * pass.dx();
            int left = Math.max(x, crop.x());
            int right = Math.min(x + Math.min(pass.blockWidth(), info.width - x), crop.right());
            if (!visible || left >= right) {
                if (info.type == 3) {
                    unpack(raw, i, -1);
                }
                continue;
            }
            int pos = (left - crop.x()) * bytes;
            unpack(raw, i, pos);
            for (int j = 1; j < right - left; j++) {
                System.arraycopy(row, pos, row, pos + j * bytes, bytes);
            }
        }
        for (int line = top; line < bottom; line++) {
            MemorySegment.copy(row, 0, storage, JAVA_BYTE, target.rowOffset(line - crop.y()), row.length);
        }
    }
}
