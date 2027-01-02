package org.glavo.oruto.image.ico;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.ImageLimitExceededException;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.bmp.BMPDIBCodec;
import org.glavo.oruto.image.spi.ImageEncoder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Multi-resolution encoder packing one or more icon or cursor entries into a single ICO or CUR stream.
@NotNullByDefault
public final class MultiImageICOEncoder {
    /// Non-instantiable utility class.
    private MultiImageICOEncoder() {}

    /// Encodes {@code entries} as a multi-resolution ICO stream using default options without closing {@code output}.
    public static void encode(List<ICOEntrySpec> entries, OutputStream output) throws IOException {
        encodeICO(entries, EncodeOptions.defaults(), output);
    }

    /// Encodes {@code entries} as a multi-resolution ICO stream without closing {@code output}.
    public static void encodeICO(List<ICOEntrySpec> entries, EncodeOptions options, OutputStream output)
            throws IOException {
        encodeContainer(entries, ICOContainer.TYPE_ICO, options, output);
    }

    /// Encodes {@code entries} as a multi-resolution CUR stream preserving hotspots without closing {@code output}.
    public static void encodeCUR(List<ICOEntrySpec> entries, EncodeOptions options, OutputStream output)
            throws IOException {
        encodeContainer(entries, ICOContainer.TYPE_CUR, options, output);
    }

    /// Writes {@code ICONDIR}, {@code ICONDIRENTRY} records, and encoded DIB or PNG entry payloads.
    private static void encodeContainer(List<ICOEntrySpec> entries, int type, EncodeOptions options,
                                        OutputStream output) throws IOException {
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(output, "output");
        int count = entries.size();
        if (count == 0 || count > ICOContainer.MAX_ENTRIES) {
            throw new IllegalArgumentException(
                    "ICO/CUR entry count must be in [1, 256], got " + count);
        }
        options.cancellationToken().throwIfCancelled();

        byte[][] payloads = new byte[count][];
        @Nullable ImageEncoder pngEncoder = null;
        boolean searchedPNG = false;
        long totalOffset = ICOContainer.HEADER_SIZE + (long) count * ICOContainer.ENTRY_SIZE;

        for (int i = 0; i < count; i++) {
            options.cancellationToken().throwIfCancelled();
            ICOEntrySpec entry = Objects.requireNonNull(entries.get(i), "entry");
            PixelBuffer pixels = entry.pixels();
            boolean wantPNG = entry.preferPNG()
                    || pixels.width() >= ICOContainer.MAX_DIMENSION
                    || pixels.height() >= ICOContainer.MAX_DIMENSION;

            var baos = new ByteArrayOutputStream();
            if (wantPNG) {
                if (!searchedPNG) {
                    pngEncoder = ICOContainer.findPNGEncoder();
                    searchedPNG = true;
                }
                if (pngEncoder != null) {
                    pngEncoder.encode(pixels, options, baos);
                } else {
                    BMPDIBCodec.encodeDIB(pixels, true, baos);
                }
            } else {
                BMPDIBCodec.encodeDIB(pixels, true, baos);
            }

            byte[] payload = baos.toByteArray();
            if (payload.length == 0 || totalOffset > 0xFFFFFFFFL - payload.length) {
                throw new ImageLimitExceededException("ICO/CUR container exceeds 32-bit offset limit");
            }
            payloads[i] = payload;
            totalOffset += payload.length;
        }

        boolean isCUR = type == ICOContainer.TYPE_CUR;
        byte[] directory = new byte[ICOContainer.HEADER_SIZE + count * ICOContainer.ENTRY_SIZE];
        writeShortLE(directory, 0, 0);
        writeShortLE(directory, 2, type);
        writeShortLE(directory, 4, count);

        long currentOffset = directory.length;
        for (int i = 0; i < count; i++) {
            ICOEntrySpec entry = entries.get(i);
            PixelBuffer pixels = entry.pixels();
            byte[] payload = payloads[i];
            int entryOff = ICOContainer.HEADER_SIZE + i * ICOContainer.ENTRY_SIZE;
            directory[entryOff] = (byte) (pixels.width() == ICOContainer.MAX_DIMENSION ? 0 : pixels.width());
            directory[entryOff + 1] = (byte) (pixels.height() == ICOContainer.MAX_DIMENSION ? 0 : pixels.height());
            directory[entryOff + 2] = 0;
            directory[entryOff + 3] = 0;
            if (isCUR) {
                int hotspotX = Math.max(0, entry.hotspotX());
                int hotspotY = Math.max(0, entry.hotspotY());
                writeShortLE(directory, entryOff + 4, hotspotX);
                writeShortLE(directory, entryOff + 6, hotspotY);
            } else {
                writeShortLE(directory, entryOff + 4, 1);
                writeShortLE(directory, entryOff + 6, 32);
            }
            writeIntLE(directory, entryOff + 8, payload.length);
            writeIntLE(directory, entryOff + 12, (int) currentOffset);
            currentOffset += payload.length;
        }

        options.cancellationToken().throwIfCancelled();
        output.write(directory);
        for (byte[] payload : payloads) {
            options.cancellationToken().throwIfCancelled();
            output.write(payload);
        }
    }

    /// Writes an unsigned 16-bit integer in little-endian order.
    private static void writeShortLE(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
    }

    /// Writes a 32-bit integer in little-endian order.
    private static void writeIntLE(byte[] target, int offset, int value) {
        target[offset] = (byte) value;
        target[offset + 1] = (byte) (value >>> 8);
        target[offset + 2] = (byte) (value >>> 16);
        target[offset + 3] = (byte) (value >>> 24);
    }
}
