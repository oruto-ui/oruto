package org.glavo.oruto.image.png.tests;

import org.glavo.oruto.image.ImageCodecRegistry;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Independent wire fixtures with explicit chunk order and pass membership.
@NotNullByDefault
final class PNGFixtures {
    /// Built-ins without test service providers.
    static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    /// No instances.
    private PNGFixtures() {
    }

    /// Packs literal unsigned bytes and signed residuals.
    static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            result[i] = (byte) values[i];
        }
        return result;
    }

    /// Concatenates wire fragments.
    static byte[] join(byte[]... parts) {
        var out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    /// Compresses a complete fixture without the production writer.
    static byte[] zip(byte[] data) {
        var out = new ByteArrayOutputStream();
        byte[] block = new byte[4096];
        var compressor = new Deflater(6);
        try {
            compressor.setInput(data);
            compressor.finish();
            while (!compressor.finished()) {
                int n = compressor.deflate(block);
                out.write(block, 0, n);
            }
            return out.toByteArray();
        } finally {
            compressor.end();
        }
    }

    /// Adds the length and checksum for an arbitrary chunk.
    static byte[] chunk(String tag, byte[] data) {
        byte[] content = join(tag.getBytes(StandardCharsets.US_ASCII), data);
        var crc = new CRC32();
        crc.update(content);
        return ByteBuffer.allocate(12 + data.length).putInt(data.length).put(content).putInt((int) crc.getValue()).array();
    }

    /// Builds a PNG signature and IHDR.
    static byte[] start(int width, int height, int type, int depth, int interlace) {
        byte[] ihdr = ByteBuffer.allocate(13).putInt(width).putInt(height)
                .put((byte) depth).put((byte) type).putShort((short) 0).put((byte) interlace).array();
        return join(bytes(137, 80, 78, 71, 13, 10, 26, 10), chunk("IHDR", ihdr));
    }

    /// Ends a stream with a valid IEND.
    static byte[] end() {
        return chunk("IEND", bytes());
    }

    /// Wraps scanlines and optional metadata into one noninterlaced image.
    static byte[] image(int width, int height, int type, int depth, byte[] raw, byte[]... metadata) {
        return join(start(width, height, type, depth, 0), join(metadata), chunk("IDAT", zip(raw)), end());
    }

    /// Expected grayscale sample for each test coordinate.
    static int gray(int x, int y) {
        return (x * 23 + y * 71 + 19) & 255;
    }

    /// Writes pixel membership from the Adam7 tile, omitting rows without samples.
    static byte[] adam(int width, int height) {
        String @Unmodifiable [] tile = {"16462646", "77777777", "56565656", "77777777",
                "36463646", "77777777", "56565656", "77777777"};
        var raw = new ByteArrayOutputStream();
        for (char pass = '1'; pass <= '7'; pass++) {
            for (int y = 0; y < height; y++) {
                boolean first = true;
                for (int x = 0; x < width; x++) {
                    if (tile[y % 8].charAt(x % 8) == pass) {
                        if (first) {
                            raw.write(0);
                            first = false;
                        }
                        raw.write(gray(x, y));
                    }
                }
            }
        }
        return join(start(width, height, 0, 8, 1), chunk("IDAT", zip(raw.toByteArray())), end());
    }
}
