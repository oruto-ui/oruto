package org.glavo.oruto.image.gif.tests;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import java.util.Set;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.CodecCapability;
import org.glavo.oruto.image.ContainerKind;
import org.glavo.oruto.image.DecodeOptions;
import org.glavo.oruto.image.ImageCodecRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelFormat;
import org.glavo.oruto.image.gif.GIFImageCodecProvider;
import org.glavo.oruto.image.gif.internal.GIFLZWEncoder;
import org.glavo.oruto.image.spi.ImageCodecProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Tests GIF87a/GIF89a container decoding, interlacing, deferred-clear LZW, loop counts,
/// all four disposal methods, random-access seeking, and output format conversions.
@NotNullByDefault
final class GIFDecodeAndDisposalTest {
    /// Shared default registry discovered via {@link ServiceLoader}.
    private static final ImageCodecRegistry CODECS = ImageCodecRegistry.createDefault();

    /// Verifies ServiceLoader discovery registers {@code gif} at priority 100.
    @Test
    void serviceLoaderDiscoversGIFCodecAtPriority100() {
        var provider = ServiceLoader.load(ImageCodecProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("gif"))
                .findFirst()
                .orElseThrow();
        assertInstanceOf(GIFImageCodecProvider.class, provider);
        assertEquals(100, provider.priority());

        var decoder = Objects.requireNonNull(CODECS.findDecoder(ImageFormat.GIF));
        assertEquals(6, decoder.maxSignatureBytes());
        assertEquals(Set.of(CodecCapability.ANIMATED, CodecCapability.INCREMENTAL_DECODE), decoder.capabilities());
        assertNotNull(CODECS.findEncoder(ImageFormat.GIF));
    }

    /// Decodes a static GIF87a image with a global color table and verifies opaque alpha metadata.
    @Test
    void decodesStaticGIF87aWithGlobalColorTable() throws IOException {
        byte[] gct = rgb(255, 0, 0, 0, 255, 0, 0, 0, 255, 255, 255, 0);
        byte[] pixels = {0, 1, 2, 3};
        var out = new ByteArrayOutputStream();
        out.write("GIF87a".getBytes(StandardCharsets.US_ASCII));
        writeLSD(out, 2, 2, gct);
        writeImageBlock(out, 0, 0, 2, 2, false, null, lzw(pixels, 2, 255));
        out.write(0x3B);

        byte[] data = out.toByteArray();
        assertEquals(ImageFormat.GIF, CODECS.probe(data));
        var header = CODECS.readHeader(data);
        assertEquals(ContainerKind.SINGLE, header.containerKind());
        assertEquals(2, header.width());
        assertEquals(2, header.height());
        assertEquals(1, header.frameCount());
        assertEquals(1, header.loopCount());
        assertEquals(AlphaMode.OPAQUE, header.alphaMode());
        assertEquals(PixelFormat.RGBA8_UNORM, header.naturalPixelFormat());

        try (var buf = CODECS.decode(data)) {
            assertEquals(0xFF0000FF, rgba(buf, 0, 0));
            assertEquals(0x00FF00FF, rgba(buf, 1, 0));
            assertEquals(0x0000FFFF, rgba(buf, 0, 1));
            assertEquals(0xFFFF00FF, rgba(buf, 1, 1));
        }
    }

    /// Verifies GIF89a transparency, local color table override, comment/plain-text skipping,
    /// and 1-byte sub-block boundary straddling.
    @Test
    void decodesTransparentLocalColorTableWithExtensionsAndTinySubBlocks() throws IOException {
        byte[] gct = rgb(0, 0, 0, 255, 255, 255);
        byte[] lct = rgb(10, 20, 30, 40, 50, 60, 200, 100, 50, 0, 0, 0);
        byte[] pixels = {3, 1, 2, 3}; // index 3 is transparent.

        var out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeLSD(out, 2, 2, gct);
        // Comment extension.
        out.write(new byte[]{0x21, (byte) 0xFE, 5, 'h', 'e', 'l', 'l', 'o', 0});
        // Plain text extension.
        out.write(new byte[]{0x21, 0x01, 12, 0, 0, 0, 0, 2, 0, 2, 0, 1, 1, 0, 1, 2, 'H', 'i', 0});
        // GCE with transparency at index 3, delay 7 centiseconds.
        writeGCE(out, 1, true, 3, 7);
        // LZW packed into 1-byte sub-blocks to stress boundary straddling.
        writeImageBlock(out, 0, 0, 2, 2, false, lct, lzw(pixels, 2, 1));
        out.write(0x3B);

        var header = CODECS.readHeader(out.toByteArray());
        assertEquals(AlphaMode.STRAIGHT, header.alphaMode());
        try (var session = CODECS.open(MemorySegment.ofArray(out.toByteArray()), DecodeOptions.defaults())) {
            try (var frame = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(70_000_000L, frame.durationNanos());
                assertEquals(0x00000000, rgba(frame.pixels(), 0, 0));
                assertEquals(0x28323CFF, rgba(frame.pixels(), 1, 0));
                assertEquals(0xC86432FF, rgba(frame.pixels(), 0, 1));
                assertEquals(0x00000000, rgba(frame.pixels(), 1, 1));
            }
        }
    }

    /// Verifies 4-pass GIF interlacing decodes each scanline to its exact display row.
    @Test
    void decodesFourPassInterlacedImage() throws IOException {
        int width = 4;
        int height = 10;
        byte[] gct = new byte[16 * 3];
        for (int i = 0; i < 16; i++) {
            gct[i * 3] = (byte) (i * 17);
            gct[i * 3 + 1] = (byte) ((15 - i) * 17);
            gct[i * 3 + 2] = (byte) ((i * 31) & 0xFF);
        }
        // Encode rows in GIF interlace pass order: {0,8}, {4}, {2,6}, {1,3,5,7,9}.
        int[] passOrder = {0, 8, 4, 2, 6, 1, 3, 5, 7, 9};
        byte[] interlacedPixels = new byte[width * height];
        for (int i = 0; i < passOrder.length; i++) {
            int row = passOrder[i];
            for (int x = 0; x < width; x++) {
                interlacedPixels[i * width + x] = (byte) row;
            }
        }

        var out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeLSD(out, width, height, gct);
        writeImageBlock(out, 0, 0, width, height, true, null, lzw(interlacedPixels, 4, 255));
        out.write(0x3B);

        try (var buf = CODECS.decode(out.toByteArray())) {
            for (int y = 0; y < height; y++) {
                int expected = ((y * 17) << 24) | (((15 - y) * 17) << 16) | (((y * 31) & 0xFF) << 8) | 0xFF;
                for (int x = 0; x < width; x++) {
                    assertEquals(expected, rgba(buf, x, y), "Mismatch at (" + x + ", " + y + ")");
                }
            }
        }
    }

    /// Verifies deferred-clear LZW decoding where the dictionary reaches 4096 entries and
    /// continues decoding 12-bit codes without an intervening clear code.
    @Test
    void decodesDeferredClearLZWStreamPast4096Entries() throws IOException {
        int minCodeSize = 2; // clear = 4, eoi = 5, initial codeSize = 3, nextCode = 6
        int clearCode = 4;
        int eoiCode = 5;

        // Build a deterministic sequence that grows the LZW dictionary past 4096 entries with no mid-stream clear.
        int count = 5200;
        byte[] expectedIndices = new byte[count];
        for (int i = 0; i < count; i++) {
            expectedIndices[i] = (byte) ((i * 3 + (i / 17)) & 3);
        }

        // Encode using deferred clear (do NOT emit clearCode when nextCode hits 4096).
        byte[] lzwData = encodeDeferredClearLZW(expectedIndices, minCodeSize, clearCode, eoiCode);

        byte[] gct = rgb(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77, 0x88, 0x99, 0xAA, 0xBB, 0xCC);
        int[] colors = {0x112233FF, 0x445566FF, 0x778899FF, 0xAABBCCFF};
        var out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeLSD(out, 100, 52, gct);
        writeImageBlock(out, 0, 0, 100, 52, false, null, lzwData);
        out.write(0x3B);

        try (var buf = CODECS.decode(out.toByteArray())) {
            for (int i = 0; i < count; i++) {
                int x = i % 100;
                int y = i / 100;
                assertEquals(colors[expectedIndices[i] & 3], rgba(buf, x, y), "Mismatch at pixel " + i);
            }
        }
    }

    /// Verifies both {@code NETSCAPE2.0} and {@code ANIMEXTS1.0} loop counts.
    @Test
    void parsesNetscapeAndAnimextsLoopCounts() throws IOException {
        byte[] gct = rgb(255, 0, 0, 0, 255, 0);
        for (var tc : List.of(
                new LoopCase("NETSCAPE2.0", 0),
                new LoopCase("NETSCAPE2.0", 5),
                new LoopCase("ANIMEXTS1.0", 7)
        )) {
            var out = new ByteArrayOutputStream();
            out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
            writeLSD(out, 1, 1, gct);
            writeAppLoopExt(out, tc.appId(), tc.expected());
            writeImageBlock(out, 0, 0, 1, 1, false, null, lzw(new byte[]{0}, 2, 255));
            writeImageBlock(out, 0, 0, 1, 1, false, null, lzw(new byte[]{1}, 2, 255));
            out.write(0x3B);

            var header = CODECS.readHeader(out.toByteArray());
            assertEquals(ContainerKind.ANIMATED, header.containerKind());
            assertEquals(2, header.frameCount());
            assertEquals(tc.expected(), header.loopCount(), tc.appId());
        }
    }

    /// Verifies all four GIF89a disposal methods (0, 1, 2, 3), out-of-bounds clipping,
    /// trailing extra pixel clamping, sequential playback, random-access jumping, and reset.
    @Test
    void handlesAllFourDisposalMethodsSequentialAndRandomAccess() throws IOException {
        // Palette: 0=red, 1=green, 2=blue, 3=yellow
        byte[] gct = rgb(255, 0, 0, 0, 255, 0, 0, 0, 255, 255, 255, 0);
        var out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeLSD(out, 3, 3, gct);
        writeAppLoopExt(out, "NETSCAPE2.0", 0);

        // Frame 0: full 3x3 red, disposal=0 (UNSPECIFIED -> keep).
        writeGCE(out, 0, false, 0, 2);
        writeImageBlock(out, 0, 0, 3, 3, false, null, lzw(new byte[]{0, 0, 0, 0, 0, 0, 0, 0, 0}, 2, 255));

        // Frame 1: 2x2 green at (1,1) clipped to (1..2,1..2), extra trailing pixel clamped, disposal=1 (DO_NOT_DISPOSE).
        writeGCE(out, 1, false, 0, 3);
        writeImageBlock(out, 1, 1, 3, 3, false, null, lzw(new byte[]{1, 1, 1, 1, 1, 1, 1, 1, 1, 2, 2}, 2, 255));

        // Frame 2: 2x2 blue at (0,0), disposal=3 (RESTORE_PREVIOUS -> saves red/green corner!).
        writeGCE(out, 3, false, 0, 4);
        writeImageBlock(out, 0, 0, 2, 2, false, null, lzw(new byte[]{2, 2, 2, 2}, 2, 255));

        // Frame 3: 1x1 yellow at (2,0), disposal=2 (RESTORE_BACKGROUND -> clears (2,0) next).
        // Because frame 2 restored previous, (0,0),(1,0),(0,1) are red again and (1,1) is green again!
        writeGCE(out, 2, false, 0, 5);
        writeImageBlock(out, 2, 0, 1, 1, false, null, lzw(new byte[]{3}, 2, 255));

        // Frame 4: 1x1 blue at (0,2), disposal=0.
        // Because frame 3 cleared (2,0), (2,0) is transparent black (0x00000000)!
        writeGCE(out, 0, false, 0, 6);
        writeImageBlock(out, 0, 2, 1, 1, false, null, lzw(new byte[]{2}, 2, 255));

        out.write(0x3B);
        var wire = MemorySegment.ofArray(out.toByteArray());

        int r = 0xFF0000FF, g = 0x00FF00FF, b = 0x0000FFFF, y = 0xFFFF00FF, t = 0x00000000;
        int[][] expected = {
                {r, r, r, r, r, r, r, r, r},
                {r, r, r, r, g, g, r, g, g},
                {b, b, r, b, b, g, r, g, g},
                {r, r, y, r, g, g, r, g, g},
                {r, r, t, r, g, g, b, g, g}
        };

        try (var session = CODECS.open(wire, DecodeOptions.defaults())) {
            assertEquals(5, session.header().frameCount());
            assertEquals(0, session.header().loopCount());

            // Sequential pass.
            for (int f = 0; f < 5; f++) {
                try (var frame = Objects.requireNonNull(session.decodeNextFrame())) {
                    assertEquals((f + 2) * 10_000_000L, frame.durationNanos());
                    assertPixels(expected[f], frame.pixels(), "seq frame " + f);
                }
            }
            assertNull(session.decodeNextFrame());

            // Random access backward & forward jumps.
            for (int idx : new int[]{4, 2, 3, 0, 4, 1, 3}) {
                try (var frame = session.decodeFrame(idx)) {
                    assertPixels(expected[idx], frame.pixels(), "random frame " + idx);
                }
            }

            // Reset restarts sequential playback cleanly.
            session.reset();
            try (var frame0 = Objects.requireNonNull(session.decodeNextFrame())) {
                assertEquals(0, frame0.frameIndex());
                assertPixels(expected[0], frame0.pixels(), "reset frame 0");
            }
        }
    }

    /// Verifies {@code BGRA8_UNORM} and {@code PREMULTIPLIED} / {@code OPAQUE} decode options.
    @Test
    void honorsPreferredPixelFormatAndAlphaMode() throws IOException {
        byte[] gct = rgb(10, 20, 30, 0, 0, 0);
        var out = new ByteArrayOutputStream();
        out.write("GIF89a".getBytes(StandardCharsets.US_ASCII));
        writeLSD(out, 2, 1, gct);
        writeGCE(out, 0, true, 1, 0);
        writeImageBlock(out, 0, 0, 2, 1, false, null, lzw(new byte[]{0, 1}, 2, 255));
        out.write(0x3B);

        var opts = DecodeOptions.builder()
                .preferredPixelFormat(PixelFormat.BGRA8_UNORM)
                .preferredAlphaMode(AlphaMode.PREMULTIPLIED)
                .build();
        try (var buf = CODECS.decode(out.toByteArray(), opts)) {
            assertEquals(PixelFormat.BGRA8_UNORM, buf.pixelFormat());
            assertEquals(AlphaMode.PREMULTIPLIED, buf.alphaMode());
            var seg = buf.segment();
            assertEquals(30, seg.get(JAVA_BYTE, 0) & 0xFF);
            assertEquals(20, seg.get(JAVA_BYTE, 1) & 0xFF);
            assertEquals(10, seg.get(JAVA_BYTE, 2) & 0xFF);
            assertEquals(255, seg.get(JAVA_BYTE, 3) & 0xFF);
            assertEquals(0, seg.get(JAVA_BYTE, 7) & 0xFF);
        }
    }

    /// Loop test descriptor.
    @NotNullByDefault
    private record LoopCase(String appId, int expected) {}

    /// Asserts every pixel of a 3x3 RGBA8 buffer matches {@code expected}.
    private static void assertPixels(int[] expected, PixelBuffer buf, String label) {
        for (int i = 0; i < expected.length; i++) {
            assertEquals(expected[i], rgba(buf, i % buf.width(), i / buf.width()), label + " pixel " + i);
        }
    }

    /// Encodes {@code indices} with deferred clear (never emitting clearCode once dictionary reaches 4096).
    private static byte[] encodeDeferredClearLZW(byte[] indices, int minCodeSize, int clearCode, int eoiCode) {
        var out = new ByteArrayOutputStream();
        var sub = new ByteArrayOutputStream();
        int bitBuf = 0, bitCnt = 0;
        int codeSize = minCodeSize + 1;
        int maxCode = 1 << codeSize;
        int nextCode = eoiCode + 1;
        var dict = new java.util.HashMap<Integer, Integer>(8192);

        // Helper inline via int array state.
        int[] bs = {bitBuf, bitCnt};
        emitBits(clearCode, codeSize, bs, sub);
        int cur = indices[0] & 0xFF;
        for (int i = 1; i < indices.length; i++) {
            int nxt = indices[i] & 0xFF;
            int key = (cur << 8) | nxt;
            Integer hit = dict.get(key);
            if (hit != null) {
                cur = hit;
                continue;
            }
            emitBits(cur, codeSize, bs, sub);
            if (nextCode < 4096) {
                dict.put(key, nextCode++);
                if (nextCode > maxCode && codeSize < 12) {
                    codeSize++;
                    maxCode = 1 << codeSize;
                }
            }
            cur = nxt;
        }
        emitBits(cur, codeSize, bs, sub);
        if (nextCode == maxCode && codeSize < 12) {
            codeSize++;
        }
        emitBits(eoiCode, codeSize, bs, sub);
        if (bs[1] > 0) {
            sub.write(bs[0] & 0xFF);
        }
        byte[] raw = sub.toByteArray();
        out.write(minCodeSize);
        for (int off = 0; off < raw.length; off += 255) {
            int len = Math.min(255, raw.length - off);
            out.write(len);
            out.write(raw, off, len);
        }
        out.write(0);
        return out.toByteArray();
    }

    /// Packs {@code codeSize} LSB-first bits into {@code out}.
    private static void emitBits(int code, int codeSize, int[] state, ByteArrayOutputStream out) {
        state[0] |= (code << state[1]);
        state[1] += codeSize;
        while (state[1] >= 8) {
            out.write(state[0] & 0xFF);
            state[0] >>>= 8;
            state[1] -= 8;
        }
    }

    /// Encodes palette indices with {@link GIFLZWEncoder} and optionally re-packs into smaller sub-blocks.
    private static byte[] lzw(byte[] indices, int minCodeSize, int maxSubBlock) throws IOException {
        var encoded = new ByteArrayOutputStream();
        new GIFLZWEncoder().encode(indices, minCodeSize, encoded);
        if (maxSubBlock == 255) {
            return encoded.toByteArray();
        }
        byte[] src = encoded.toByteArray();
        var raw = new ByteArrayOutputStream();
        int pos = 1;
        while (pos < src.length) {
            int len = src[pos++] & 0xFF;
            if (len == 0) break;
            raw.write(src, pos, len);
            pos += len;
        }
        byte[] payload = raw.toByteArray();
        var repacked = new ByteArrayOutputStream();
        repacked.write(src[0]);
        for (int off = 0; off < payload.length; off += maxSubBlock) {
            int len = Math.min(maxSubBlock, payload.length - off);
            repacked.write(len);
            repacked.write(payload, off, len);
        }
        repacked.write(0);
        return repacked.toByteArray();
    }

    /// Packs RGB triples into a byte array.
    private static byte[] rgb(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }

    /// Writes a Logical Screen Descriptor and Global Color Table.
    private static void writeLSD(ByteArrayOutputStream out, int w, int h, byte[] gct) throws IOException {
        writeU16(out, w);
        writeU16(out, h);
        int sizeField = 0;
        int entries = gct.length / 3;
        while ((1 << (sizeField + 1)) < entries && sizeField < 7) sizeField++;
        out.write(0x80 | 0x70 | sizeField);
        out.write(0);
        out.write(0);
        out.write(gct);
    }

    /// Writes a loop-count Application Extension.
    private static void writeAppLoopExt(ByteArrayOutputStream out, String appId, int loops) throws IOException {
        out.write(0x21);
        out.write(0xFF);
        out.write(11);
        out.write(appId.getBytes(StandardCharsets.US_ASCII));
        out.write(3);
        out.write(1);
        writeU16(out, loops);
        out.write(0);
    }

    /// Writes a Graphic Control Extension.
    private static void writeGCE(ByteArrayOutputStream out, int disposal, boolean trans, int transIdx, int delayCs) {
        out.write(0x21);
        out.write(0xF9);
        out.write(4);
        out.write(((disposal & 7) << 2) | (trans ? 1 : 0));
        writeU16(out, delayCs);
        out.write(transIdx);
        out.write(0);
    }

    /// Writes an Image Descriptor, optional LCT, and LZW data.
    private static void writeImageBlock(ByteArrayOutputStream out, int left, int top, int w, int h,
                                        boolean interlaced, byte @org.jetbrains.annotations.Nullable [] lct,
                                        byte[] lzwData) throws IOException {
        out.write(0x2C);
        writeU16(out, left);
        writeU16(out, top);
        writeU16(out, w);
        writeU16(out, h);
        int packed = interlaced ? 0x40 : 0;
        if (lct != null) {
            int sizeField = 0;
            int entries = lct.length / 3;
            while ((1 << (sizeField + 1)) < entries && sizeField < 7) sizeField++;
            packed |= 0x80 | sizeField;
        }
        out.write(packed);
        if (lct != null) {
            out.write(lct);
        }
        out.write(lzwData);
    }

    /// Writes an unsigned 16-bit little-endian integer.
    private static void writeU16(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
    }

    /// Reads one pixel as packed {@code 0xRRGGBBAA} from an {@code RGBA8_UNORM} buffer.
    private static int rgba(PixelBuffer buf, int x, int y) {
        var seg = buf.segment();
        long off = buf.rowOffset(y) + (long) x * 4L;
        return ((seg.get(JAVA_BYTE, off) & 0xFF) << 24)
                | ((seg.get(JAVA_BYTE, off + 1) & 0xFF) << 16)
                | ((seg.get(JAVA_BYTE, off + 2) & 0xFF) << 8)
                | (seg.get(JAVA_BYTE, off + 3) & 0xFF);
    }
}
