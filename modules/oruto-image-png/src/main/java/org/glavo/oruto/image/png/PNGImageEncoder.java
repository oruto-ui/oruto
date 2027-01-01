package org.glavo.oruto.image.png;

import org.glavo.oruto.image.png.internal.*;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.*;
import org.glavo.oruto.image.spi.ImageEncoder;
import java.io.*;
import java.lang.foreign.MemorySegment;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.image.png.internal.PNG.*;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;

/// Noninterlaced PNG encoder with per-row adaptive filtering.
@NotNullByDefault
public final class PNGImageEncoder implements ImageEncoder {
    /// Creates a stateless PNG encoder.
    public PNGImageEncoder() {}

    /// Identifies PNG.
    @Override
    public ImageFormat format() {
        return ImageFormat.PNG;
    }

    /// Chooses the smallest signed residual sum, breaking ties by filter number.
    private static byte[] filter(byte[] raw, byte[] previous, int bpp, byte[] best, byte[] candidate, boolean adapt) {
        best[0] = 0;
        System.arraycopy(raw, 0, best, 1, raw.length);
        if (!adapt) {
            return best;
        }
        long score = 0;
        for (byte value : raw) {
            score += Math.abs((int) value);
        }
        for (int type = 1; type <= 4 && score != 0; type++) {
            long sum = 0;
            candidate[0] = (byte) type;
            for (int i = 0; i < raw.length; i++) {
                int left = i < bpp ? 0 : raw[i - bpp] & 255;
                int corner = i < bpp ? 0 : previous[i - bpp] & 255;
                byte value = (byte) (raw[i] - predict(type, left, previous[i] & 255, corner));
                candidate[i + 1] = value;
                sum += Math.abs((int) value);
                if (sum >= score) {
                    break;
                }
            }
            if (sum < score) {
                score = sum;
                byte[] swap = candidate;
                candidate = best;
                best = swap;
            }
        }
        return best;
    }

    /// Streams a static image without closing the caller's output.
    @Override
    public void encode(PixelBuffer source, EncodeOptions options, OutputStream output) throws IOException {
        check(options.cancellationToken());
        boolean opaque = source.alphaMode() == AlphaMode.OPAQUE;
        var format = source.pixelFormat();
        if (format == PixelFormat.RGBA16_FLOAT || (format == PixelFormat.R8_UNORM && !opaque)
                || source.colorSpace() == ColorSpace.EXTENDED_LINEAR_SRGB) {
            throw new UnsupportedImageFormatException("Unsupported PNG pixel format, alpha mode, or color space");
        }
        int size = format == PixelFormat.RGBA16_UNORM ? 2 : 1;
        int type = format == PixelFormat.R8_UNORM ? 0 : opaque ? 2 : 6;
        int bpp = size * (type == 0 ? 1 : opaque ? 3 : 4);
        if (format.minStrideBytes(source.width()) > Integer.MAX_VALUE - 9) {
            throw new ImageLimitExceededException("PNG row exceeds array size");
        }
        var storage = source.segment();
        var out = new DataOutputStream(output);
        out.writeLong(SIGNATURE);
        byte[] header = new byte[13];
        var fields = MemorySegment.ofArray(header);
        fields.set(INT, 0, source.width());
        fields.set(INT, 4, source.height());
        header[8] = (byte) (size * 8);
        header[9] = (byte) type;
        var crc = new CRC32();
        PNGEncodeSupport.writeChunk(out, crc, IHDR, header, 13);
        if (options.preserveMetadata()) {
            PNGEncodeSupport.writeColorChunk(out, crc, source.colorSpace());
        }

        byte[] input = new byte[source.width() * format.bytesPerPixel()];
        byte[] raw = new byte[source.width() * bpp], previous = new byte[raw.length];
        byte[] first = new byte[raw.length + 1], second = new byte[first.length];
        byte[] compressed = new byte[32768];
        int used = 0;
        var deflater = new Deflater(options.compressionLevel());
        try {
            for (int y = 0; y < source.height(); y++) {
                check(options.cancellationToken());
                MemorySegment.copy(storage, JAVA_BYTE, source.rowOffset(y), input, 0, input.length);
                PNGEncodeSupport.packScanline(source, input, raw, size);
                deflater.setInput(filter(raw, previous, bpp, first, second, options.compressionLevel() != 0));
                boolean last = y == source.height() - 1;
                if (last) {
                    deflater.finish();
                }
                while (last ? !deflater.finished() : !deflater.needsInput()) {
                    used += deflater.deflate(compressed, used, compressed.length - used);
                    if (used == compressed.length) {
                        PNGEncodeSupport.writeChunk(out, crc, IDAT, compressed, used);
                        used = 0;
                        check(options.cancellationToken());
                    }
                }
                byte[] swap = raw;
                raw = previous;
                previous = swap;
            }
            if (used != 0) {
                PNGEncodeSupport.writeChunk(out, crc, IDAT, compressed, used);
            }
        } finally {
            deflater.end();
        }
        check(options.cancellationToken());
        PNGEncodeSupport.writeChunk(out, crc, IEND, new byte[0], 0);
    }
}
