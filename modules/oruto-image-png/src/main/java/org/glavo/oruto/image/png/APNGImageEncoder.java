package org.glavo.oruto.image.png;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.EncodeOptions;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.UnsupportedImageFormatException;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.glavo.oruto.image.png.internal.PNG.*;

/// Multi-frame APNG encoder emitting spec-compliant {@code acTL}, {@code fcTL}, {@code IDAT}, and {@code fdAT} streams.
@NotNullByDefault
public final class APNGImageEncoder {
    /// Static encoder helpers only.
    private APNGImageEncoder() {}

    /// Writes a PNG chunk with CRC32 over type and payload.
    private static void writeChunk(DataOutputStream out, CRC32 crc, int tag, byte[] data, int length)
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

    /// Packs and zlib-compresses one frame into straight big-endian RGBA or RGB scanlines.
    private static byte[] compressFrame(PixelBuffer source, int size, boolean opaque, int compressionLevel) {
        int bpp = size * (opaque ? 3 : 4);
        int width = source.width();
        int height = source.height();
        var fmt = source.pixelFormat();
        boolean blueFirst = fmt == PixelFormat.BGRA8_UNORM;
        int max = size == 1 ? 255 : 65535;
        byte[] input = new byte[width * fmt.bytesPerPixel()];
        byte[] raw = new byte[width * bpp];
        byte[] filtered = new byte[raw.length + 1];
        byte[] outBuf = new byte[16384];
        var storage = source.segment();
        var result = new ByteArrayOutputStream();
        var deflater = new Deflater(compressionLevel);
        try {
            for (int y = 0; y < height; y++) {
                MemorySegment.copy(storage, JAVA_BYTE, source.rowOffset(y), input, 0, input.length);
                int pos = 0;
                for (int i = 0; i < input.length; i += 4 * size) {
                    int a = sample(input, i + 3 * size, size);
                    for (int c = 0; c < 3; c++) {
                        int off = blueFirst ? 2 - c : c;
                        int v = sample(input, i + off * size, size);
                        if (source.alphaMode() == AlphaMode.PREMULTIPLIED) {
                            v = a == 0 ? 0 : (int) Math.min(max, ((long) v * max + a / 2) / a);
                        }
                        if (size == 2) raw[pos++] = (byte) (v >>> 8);
                        raw[pos++] = (byte) v;
                    }
                    if (!opaque) {
                        if (size == 2) raw[pos++] = (byte) (a >>> 8);
                        raw[pos++] = (byte) a;
                    }
                }
                filtered[0] = 0;
                System.arraycopy(raw, 0, filtered, 1, raw.length);
                deflater.setInput(filtered);
                boolean last = y == height - 1;
                if (last) deflater.finish();
                while (last ? !deflater.finished() : !deflater.needsInput()) {
                    int n = deflater.deflate(outBuf);
                    if (n > 0) result.write(outBuf, 0, n);
                }
            }
        } finally {
            deflater.end();
        }
        return result.toByteArray();
    }

    /// Reads one unsigned 8- or 16-bit channel from packed native-endian row bytes.
    private static int sample(byte[] row, int pos, int size) {
        return size == 1 ? row[pos] & 255 : (row[pos + HIGH] & 255) << 8 | (row[pos + 1 - HIGH] & 255);
    }

    /// Encodes a validated frame sequence into an APNG stream without closing {@code output}.
    ///
    /// Frame 0 defines the canvas size and must reside at {@code (0, 0)}. {@code loopCount == 0} means infinite replay.
    public static void encodeAnimation(List<APNGFrame> frames, int loopCount, EncodeOptions options,
                                       OutputStream output) throws IOException {
        Objects.requireNonNull(frames);
        Objects.requireNonNull(options);
        Objects.requireNonNull(output);
        if (frames.isEmpty()) throw new IllegalArgumentException("APNG requires at least one frame");
        if (loopCount < 0) throw new IllegalArgumentException("loopCount must be non-negative");
        check(options.cancellationToken());

        var first = frames.getFirst();
        if (first.xOffset() != 0 || first.yOffset() != 0) {
            throw new IllegalArgumentException("APNG frame 0 must be at offset (0, 0)");
        }
        int canvasWidth = first.pixels().width();
        int canvasHeight = first.pixels().height();
        var fmt = first.pixels().pixelFormat();
        if (fmt == PixelFormat.RGBA16_FLOAT || fmt == PixelFormat.R8_UNORM) {
            throw new UnsupportedImageFormatException("Unsupported APNG pixel format: " + fmt);
        }
        var space = first.pixels().colorSpace();
        if (space == ColorSpace.EXTENDED_LINEAR_SRGB) {
            throw new UnsupportedImageFormatException("Unsupported APNG color space: " + space);
        }
        boolean opaque = first.pixels().alphaMode() == AlphaMode.OPAQUE;
        int size = fmt == PixelFormat.RGBA16_UNORM ? 2 : 1;
        int colorType = opaque ? 2 : 6;

        for (int i = 0; i < frames.size(); i++) {
            var f = frames.get(i);
            var p = f.pixels();
            if (p.pixelFormat() == PixelFormat.RGBA16_FLOAT || p.pixelFormat() == PixelFormat.R8_UNORM) {
                throw new UnsupportedImageFormatException("Unsupported APNG frame pixel format: " + p.pixelFormat());
            }
            if ((p.pixelFormat() == PixelFormat.RGBA16_UNORM ? 2 : 1) != size) {
                throw new IllegalArgumentException("All APNG frames must share bit depth");
            }
            if ((p.alphaMode() == AlphaMode.OPAQUE) != opaque) {
                throw new IllegalArgumentException("All APNG frames must share alpha presence");
            }
            if ((long) f.xOffset() + p.width() > canvasWidth || (long) f.yOffset() + p.height() > canvasHeight) {
                throw new IllegalArgumentException("APNG frame " + i + " exceeds canvas bounds");
            }
        }

        var out = new DataOutputStream(output);
        var crc = new CRC32();
        out.writeLong(SIGNATURE);

        byte[] ihdr = new byte[13];
        ByteBuffer.wrap(ihdr).putInt(canvasWidth).putInt(canvasHeight)
                .put((byte) (size * 8)).put((byte) colorType).put((byte) 0).put((byte) 0).put((byte) 0);
        writeChunk(out, crc, IHDR, ihdr, ihdr.length);

        if (options.preserveMetadata()) {
            if (space == ColorSpace.SRGB) {
                writeChunk(out, crc, SRGB, new byte[1], 1);
            } else {
                var c = space.cicp();
                writeChunk(out, crc, CICP, new byte[]{(byte) c.colorPrimaries(), (byte) c.transferCharacteristics(),
                        (byte) c.matrixCoefficients(), (byte) (c.fullRange() ? 1 : 0)}, 4);
            }
        }

        byte[] actl = ByteBuffer.allocate(8).putInt(frames.size()).putInt(loopCount).array();
        writeChunk(out, crc, ACTL, actl, actl.length);

        int seq = 0;
        for (int i = 0; i < frames.size(); i++) {
            check(options.cancellationToken());
            var frame = frames.get(i);
            var p = frame.pixels();
            byte[] fctl = ByteBuffer.allocate(26)
                    .putInt(seq++)
                    .putInt(p.width())
                    .putInt(p.height())
                    .putInt(frame.xOffset())
                    .putInt(frame.yOffset())
                    .putShort((short) frame.delayNum())
                    .putShort((short) frame.delayDen())
                    .put((byte) frame.disposeOp())
                    .put((byte) frame.blendOp())
                    .array();
            writeChunk(out, crc, FCTL, fctl, fctl.length);

            byte[] compressed = compressFrame(p, size, opaque, options.compressionLevel());
            if (i == 0) {
                writeChunk(out, crc, IDAT, compressed, compressed.length);
            } else {
                byte[] fdat = new byte[4 + compressed.length];
                ByteBuffer.wrap(fdat).putInt(seq++).put(compressed);
                writeChunk(out, crc, FDAT, fdat, fdat.length);
            }
        }

        check(options.cancellationToken());
        writeChunk(out, crc, IEND, new byte[0], 0);
    }
}
