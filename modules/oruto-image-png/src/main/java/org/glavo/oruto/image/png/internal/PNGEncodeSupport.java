package org.glavo.oruto.image.png.internal;

import java.io.DataOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.image.png.internal.PNG.*;

/// Shared chunk-framing, color-metadata, and scanline unpremultiplication helpers for PNG and APNG encoding.
@NotNullByDefault
public final class PNGEncodeSupport {
    /// Static encoding utilities only.
    private PNGEncodeSupport() {}

    /// Writes one PNG chunk with a CRC32 checksum covering the 4-byte type tag and payload bytes.
    public static void writeChunk(DataOutputStream out, CRC32 crc, int tag, byte[] data, int length)
            throws IOException {
        out.writeInt(length);
        out.writeInt(tag);
        out.write(data, 0, length);
        crc.reset();
        crc.update(tag >>> 24);
        crc.update(tag >>> 16);
        crc.update(tag >>> 8);
        crc.update(tag);
        crc.update(data, 0, length);
        out.writeInt((int) crc.getValue());
    }

    /// Emits {@code sRGB} or {@code cICP} metadata supported by integer PNG streams.
    public static void writeColorChunk(DataOutputStream out, CRC32 crc, ColorSpace space) throws IOException {
        if (space == ColorSpace.SRGB) {
            writeChunk(out, crc, SRGB, new byte[1], 1);
        } else if (space != ColorSpace.EXTENDED_LINEAR_SRGB) {
            var c = space.cicp();
            writeChunk(out, crc, CICP, new byte[]{
                    (byte) c.colorPrimaries(),
                    (byte) c.transferCharacteristics(),
                    (byte) c.matrixCoefficients(),
                    (byte) (c.fullRange() ? 1 : 0)
            }, 4);
        }
    }

    /// Reads an unsigned 8- or 16-bit channel from packed native-endian row bytes.
    private static int channel(byte[] row, int pos, int size) {
        return size == 1 ? row[pos] & 255 : (row[pos + HIGH] & 255) << 8 | (row[pos + 1 - HIGH] & 255);
    }

    /// Restores straight RGB, discards unused alpha, and packs big-endian samples into {@code raw}.
    public static void packScanline(PixelBuffer source, byte[] input, byte[] raw, int size) {
        if (source.pixelFormat() == PixelFormat.R8_UNORM) {
            System.arraycopy(input, 0, raw, 0, raw.length);
            return;
        }
        boolean blueFirst = source.pixelFormat() == PixelFormat.BGRA8_UNORM;
        boolean opaque = source.alphaMode() == AlphaMode.OPAQUE;
        boolean premultiplied = source.alphaMode() == AlphaMode.PREMULTIPLIED;
        int max = size == 1 ? 255 : 65535;
        int pos = 0;
        for (int i = 0; i < input.length; i += 4 * size) {
            int a = channel(input, i + 3 * size, size);
            for (int component = 0; component < 3; component++) {
                int offset = blueFirst ? 2 - component : component;
                int c = channel(input, i + offset * size, size);
                if (premultiplied) {
                    c = a == 0 ? 0 : (int) Math.min(max, ((long) c * max + a / 2) / a);
                }
                if (size == 2) raw[pos++] = (byte) (c >>> 8);
                raw[pos++] = (byte) c;
            }
            if (!opaque) {
                if (size == 2) raw[pos++] = (byte) (a >>> 8);
                raw[pos++] = (byte) a;
            }
        }
    }
}
