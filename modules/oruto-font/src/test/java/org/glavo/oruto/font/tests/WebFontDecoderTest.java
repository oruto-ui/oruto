package org.glavo.oruto.font.tests;

import static org.glavo.oruto.font.TableTag.*;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.font.*;
import org.glavo.oruto.font.internal.BrotliDecoder;
import org.glavo.oruto.font.internal.Woff1Decoder;
import org.glavo.oruto.font.internal.Woff2Decoder;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/// Brotli, WOFF1, and WOFF2 decoding, validation, and transformed glyph checks.
@NotNullByDefault
final class WebFontDecoderTest {
    static byte[] fixture(String path) throws IOException {
        try (var in = ClassLoader.getSystemResourceAsStream("org/glavo/oruto/font/tests/" + path)) {
            return Objects.requireNonNull(in).readAllBytes();
        }
    }

    static byte[] packWoff1(TestFontBuilder font) {
        return packWoff1(font, false);
    }

    private static byte[] packWoff1(TestFontBuilder font, boolean syncFlushBeforeFinish) {
        int count = font.tables.size();
        var output = ByteBuffer.allocate(65536).putInt(0x774f4646).putInt(font.version)
                .putShort(12, (short) count).putInt(16, (int) font.build().byteSize());
        int offset = 44 + count * 20;
        output.position(44);
        try (var zip = new Deflater(Deflater.DEFAULT_COMPRESSION)) {
            for (var entry : font.tables.entrySet()) {
                byte[] bytes = entry.getValue();
                var compressed = new byte[bytes.length + 64];
                zip.reset();
                zip.setInput(bytes);
                int n;
                if (syncFlushBeforeFinish && bytes.length >= 32) {
                    int part = zip.deflate(compressed, 0, compressed.length, Deflater.SYNC_FLUSH);
                    zip.finish();
                    n = part + zip.deflate(compressed, part, compressed.length - part, Deflater.NO_FLUSH);
                } else {
                    zip.finish();
                    n = zip.deflate(compressed);
                }
                int size = Math.min(n, bytes.length);
                output.putInt(TableTag.of(entry.getKey()).value()).putInt(offset).putInt(size)
                        .putInt(bytes.length).putInt(0);
                output.put(offset, size == n ? compressed : bytes, 0, size);
                offset += (size + 3) & ~3;
            }
        }
        return Arrays.copyOf(output.putInt(8, offset).array(), offset);
    }

    private static void checkBrotli(String encoded, String expected) {
        byte[] input = Base64.getDecoder().decode(encoded);
        var bytes = expected.getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(bytes, BrotliDecoder.decode(input, bytes.length));
        assertThrows(CorruptFontException.class, () -> BrotliDecoder.decode(input, bytes.length - 1));
        assertThrows(CorruptFontException.class, () -> BrotliDecoder.decode(input, bytes.length + 1));
        assertThrows(CorruptFontException.class, () ->
                BrotliDecoder.decode(Arrays.copyOf(input, input.length - 1), bytes.length));
    }

    static void compare(FontFace original, FontFace actual) {
        assertEquals(original.glyphCount(), actual.glyphCount());
        assertEquals(original.familyName(), actual.familyName());
        assertEquals(original.metrics(), actual.metrics());
        for (int cp : new int[]{65, 0x4e00, 0x1f600}) assertEquals(original.glyphId(cp), actual.glyphId(cp));
        for (int id = 0; id < actual.glyphCount(); id++) compareGlyph(original, id, actual, id);
    }

    static void compareGlyph(FontFace original, int old, FontFace actual, int id) {
        assertEquals(original.horizontalAdvance(old), actual.horizontalAdvance(id));
        assertEquals(original.leftSideBearing(old), actual.leftSideBearing(id));
        var a = new OutlineProbe();
        var b = new OutlineProbe();
        assertEquals(original.emitOutline(old, 1000, true, a), actual.emitOutline(id, 1000, true, b));
        assertEquals(a.used, b.used);
        assertArrayEquals(a.coords, b.coords);
    }

    static void verifyChecksums(MemorySegment sfnt) {
        var data = sfnt.asByteBuffer();
        int sum = 0;
        while (data.hasRemaining()) sum += data.getInt();
        assertEquals(0xb1b0afba, sum);
        for (int i = 0; i < Short.toUnsignedInt(data.getShort(4)); i++) {
            int entry = 12 + 16 * i, offset = data.getInt(entry + 8), length = data.getInt(entry + 12);
            int actual = 0;
            for (int j = 0; j < length; j += 4) {
                if (j != 8 || data.getInt(entry) != HEAD.value()) actual += data.getInt(offset + j);
            }
            assertEquals(data.getInt(entry + 4), actual);
        }
    }

    @Test
    void brotliVectorsAndTransforms() throws Exception {
        checkBrotli("GwoA+CUAApioIA==", "information");
        checkBrotli("GwoA+CUAApgQJQ==", "Information");
        checkBrotli("GxMA+CUAApioab0B", " the information of ");
        checkBrotli("GwwA+CUAIphIIQ==", "international");
        checkBrotli("Gw4A+KXY8kqSYCKFCQ==", "internationally");
        checkBrotli("GwoA+CUAApgYIQ==", "development");
        checkBrotli("Gw4A+CUAQpiIIw==", "development of ");
        checkBrotli("GxcAaCQAcpBCgqkUa4G+GA==", "https://www.example.com/");
        checkBrotli("GxMA+KXS9GqSYIqBFE4=", "internationalization");
        checkBrotli("GxIA+KXS9EqSYIqBFE4=", "internationalizatio");
        checkBrotli("GwwA+CUAIphg5QE=", "International");
        checkBrotli("GxIA+CUAQpjwiBoB", " the International ");
        checkBrotli("GxkAaCQAapBhgnME", "the beginning of the world");
        checkBrotli("GwoA+CUAApiwIA==", "application");
        checkBrotli("Gw8A+CUASpBgaoRkYgA=", "application/json");
        checkBrotli("CwSAcmF3IGJ5dGVzAw==", "raw bytes");
        checkBrotli("Iew8ACDgkCM9UOIRpEELNuDAIY408QnotrbvlPvMdrgEpCg2oD8bAAjUAHEkAUACIA4LQEABAA==",
                "International application development. ".repeat(220));
        var data = ByteBuffer.wrap(fixture("transforms.bin"));
        for (int transform = 0; transform < 121; transform++) {
            byte[] encoded = new byte[Byte.toUnsignedInt(data.get())];
            byte[] expected = new byte[Byte.toUnsignedInt(data.get())];
            data.get(encoded).get(expected);
            assertArrayEquals(expected, BrotliDecoder.decode(encoded, expected.length), "Transform " + transform);
        }
        assertFalse(data.hasRemaining());
        assertArrayEquals(new byte[0], BrotliDecoder.decode(new byte[]{0x2c, 0, 65, 3}, 0));
    }

    @Test
    void woff1RoundTripExactFillAndMalformed() {
        for (var font : List.of(new TestFontBuilder(), FontSubsetterTest.compact())) {
            var encoded = MemorySegment.ofArray(packWoff1(font));
            verifyChecksums(Woff1Decoder.decode(encoded));
            compare(FontFace.parse(font.build()), FontFace.parse(encoded));
        }
        // Build a WOFF1 whose compressed stream ends with a SYNC_FLUSH empty stored block before the final marker.
        var big = new TestFontBuilder();
        var pad = new byte[512];
        big.put(TableTag.of("TEST"), pad);
        var flushed = MemorySegment.ofArray(packWoff1(big, true));
        verifyChecksums(Woff1Decoder.decode(flushed));
        compare(FontFace.parse(big.build()), FontFace.parse(flushed));

        var good = packWoff1(new TestFontBuilder());
        for (int field : new int[]{8, 12, 16, 24, 36, 48, 52, 56}) {
            var bad = ByteBuffer.wrap(good.clone()).putInt(field, Integer.MAX_VALUE);
            assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(bad.array())));
        }
        good[ByteBuffer.wrap(good).getInt(48)] ^= 1;
        assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(good)));
    }

    @Test
    void woff2TransformedSharedAndCorrupt() throws Exception {
        var reference = FontFace.parse(MemorySegment.ofArray(fixture("slice.ttf")));
        for (String name : List.of("slice.woff2", "stored.woff2")) {
            var encoded = MemorySegment.ofArray(fixture(name));
            verifyChecksums(Woff2Decoder.decode(encoded));
            compare(reference, FontFace.parse(encoded));
        }
        var fonts = FontCollection.parse(MemorySegment.ofArray(fixture("collection.woff2")));
        assertEquals(2, fonts.faceCount());
        for (int i = 0; i < 2; i++) compare(reference, fonts.face(i));

        var valid = fixture("slice.woff2");
        for (int offset : new int[]{8, 16, 20, 28, 40, 49}) {
            var bad = ByteBuffer.wrap(valid.clone()).putInt(offset, Integer.MAX_VALUE);
            assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(bad.array())));
        }
        var truncated = ByteBuffer.wrap(valid.clone());
        truncated.putInt(20, truncated.getInt(20) - 1);
        assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(truncated.array())));
    }

    @Test
    void scanDecodedDirectory(@TempDir Path dir) throws Exception {
        Files.write(dir.resolve("test.WOFF2"), fixture("slice.woff2"));
        Files.write(dir.resolve("test.WOFF"), packWoff1(new TestFontBuilder()));
        var entries = FontDirectoryScanner.scan(dir);
        assertEquals(2, entries.size());
        assertTrue(entries.stream().anyMatch(e -> e.familyName().equals("Slice Test")));
    }

    @Test
    void everyCoordinateTriplet() throws Exception {
        var reference = FontFace.parse(MemorySegment.ofArray(fixture("triplets.ttf")));
        var input = MemorySegment.ofArray(fixture("triplets.woff2"));
        var decoded = FontFace.parse(input);
        assertEquals(129, decoded.glyphCount());
        for (int id = 1; id <= 128; id++) compareGlyph(reference, id, decoded, id);
        verifyChecksums(Woff2Decoder.decode(input));
    }

    @Test
    void woff2RejectsShortDeltaOverflow() throws Exception {
        // Flip the first glyph of triplets.woff2 to dx = 40000 from x = -20000 -> x = +20000 using uncompressed
        // glyf stream? Easier: construct a minimal raw-Brotli WOFF2 with one 2-point simple glyph whose dx = 40000.
        // Build transformed glyf stream: header(36) + nContours(2) + nPoints(2) + flags(2) + coords(8) + bboxBits(4).
        byte[] contours = TestFontBuilder.words(1);
        byte[] nPoints = new byte[]{2};
        // Flag 125 = dx = +uint16, dy = 0 (wait: flag 125 has bit0=1 positive x, 4 bytes coords: dx, dy).
        // First point: x = -20000, y = 0 (flag 124: -uint16, 20000, 0). Second point: dx = +40000 (flag 125: +uint16, 40000, 0).
        byte[] flags = new byte[]{124, 125};
        byte[] coords = new byte[]{
                (byte) 0x4e, 0x20, 0, 0,
                (byte) 0x9c, 0x40, 0, 0,
                0 // hint size = 0
        };
        byte[] boxes = new byte[4]; // 1 glyph -> 4 bytes explicit bitmap
        byte[] glyfStream = ByteBuffer.allocate(36 + contours.length + nPoints.length + flags.length + coords.length + boxes.length)
                .putInt(0).putShort((short) 1).putShort((short) 0)
                .putInt(contours.length).putInt(nPoints.length).putInt(flags.length)
                .putInt(coords.length).putInt(0).putInt(boxes.length).putInt(0)
                .put(contours).put(nPoints).put(flags).put(coords).put(boxes).array();
        byte[] head = ByteBuffer.allocate(54).putInt(0x10000).putShort(18, (short) 1000).putShort(50, (short) 0).array();
        byte[] maxp = TestFontBuilder.cat(TestFontBuilder.ints(0x10000), TestFontBuilder.words(1));
        byte[] hhea = ByteBuffer.allocate(36).putInt(0x10000).putShort(34, (short) 1).array();
        byte[] hmtx = TestFontBuilder.words(500, 0);
        // Wrap payload in a single uncompressed Brotli meta-block.
        byte[] payload = TestFontBuilder.cat(head, maxp, hhea, hmtx, glyfStream);
        byte[] brotli = uncompressedBrotli(payload);
        var dir = new java.io.ByteArrayOutputStream();
        // Known table indices: head=1, maxp=4, hhea=2, hmtx=3, glyf=10, loca=11
        dir.write(1); writeBase128(dir, head.length);
        dir.write(4); writeBase128(dir, maxp.length);
        dir.write(2); writeBase128(dir, hhea.length);
        dir.write(3); writeBase128(dir, hmtx.length);
        dir.write(10); writeBase128(dir, 20); writeBase128(dir, glyfStream.length);
        dir.write(11); writeBase128(dir, 4); writeBase128(dir, 0);
        byte[] dirBytes = dir.toByteArray();
        int totalLength = 48 + dirBytes.length + brotli.length;
        int origSize = 12 + 6 * 16 + SfntPad(head.length) + SfntPad(maxp.length) + SfntPad(hhea.length)
                + SfntPad(hmtx.length) + 20 + 4;
        byte[] woff2 = ByteBuffer.allocate(totalLength)
                .putInt(0x774f4632).putInt(0x10000).putInt(totalLength)
                .putShort((short) 6).putShort((short) 0)
                .putInt(origSize).putInt(brotli.length)
                .putShort((short) 1).putShort((short) 0)
                .putInt(0).putInt(0).putInt(0).putInt(0).putInt(0)
                .put(dirBytes).put(brotli).array();
        assertThrows(CorruptFontException.class, () -> Woff2Decoder.decode(MemorySegment.ofArray(woff2)));
    }

    private static int SfntPad(int n) {
        return (n + 3) & ~3;
    }

    private static void writeBase128(java.io.ByteArrayOutputStream out, int value) {
        if (value >= 128) {
            byte[] buf = new byte[5];
            int idx = 4;
            buf[idx--] = (byte) (value & 127);
            value >>>= 7;
            while (value > 0) {
                buf[idx--] = (byte) ((value & 127) | 128);
                value >>>= 7;
            }
            out.write(buf, idx + 1, 4 - idx);
        } else {
            out.write(value);
        }
    }

    private static byte[] uncompressedBrotli(byte[] payload) {
        // WBITS=16 (bits: 0001 -> nibble 0), ISLAST=0, MNIBBLES=4 (00), MLEN-1 (16 bits), ISUNCOMPRESSED=1, pad, raw, ISLAST=1, ISLASTEMPTY=1
        int mlenMinus1 = payload.length - 1;
        long bits = 0;
        int count = 0;
        var out = new java.io.ByteArrayOutputStream();
        // WBITS=16: single bit 0
        bits |= 0L << count; count += 1;
        // ISLAST=0
        bits |= 0L << count; count += 1;
        // MNIBBLES=4 (00)
        bits |= 0L << count; count += 2;
        // MLEN-1 (16 bits)
        bits |= (mlenMinus1 & 0xFFFFL) << count; count += 16;
        // ISUNCOMPRESSED=1
        bits |= 1L << count; count += 1;
        // Align to byte boundary
        while (count >= 8) {
            out.write((int) (bits & 0xff));
            bits >>>= 8;
            count -= 8;
        }
        if (count > 0) out.write((int) (bits & 0xff));
        out.writeBytes(payload);
        // Final empty last block: ISLAST=1, ISLASTEMPTY=1 -> 0b11
        out.write(0x03);
        return out.toByteArray();
    }
}
