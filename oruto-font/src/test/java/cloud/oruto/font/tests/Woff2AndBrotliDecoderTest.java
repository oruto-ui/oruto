package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.font.*;
import cloud.oruto.font.internal.Woff2Decoder;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.*;
import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;

/// FontTools-encoded geometric outlines, transformed metrics and shared collection tables.
@NotNullByDefault
final class Woff2AndBrotliDecoderTest {
    static byte[] fixture(String path) throws java.io.IOException {
        try (var in = ClassLoader.getSystemResourceAsStream("cloud/oruto/font/tests/" + path)) {
            return Objects.requireNonNull(in).readAllBytes();
        }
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
            for (int j = 0; j < length; j += 4)
                if (j != 8 || data.getInt(entry) != HEAD.value()) actual += data.getInt(offset + j);
            assertEquals(data.getInt(entry + 4), actual);
        }
    }

    @Test void transformedAndShared() throws Exception {
        var reference = FontFace.parse(MemorySegment.ofArray(fixture("slice.ttf")));
        for (String name : List.of("slice.woff2", "stored.woff2")) {
            var encoded = MemorySegment.ofArray(fixture(name));
            verifyChecksums(Woff2Decoder.decode(encoded));
            compare(reference, FontFace.parse(encoded));
        }
        var fonts = FontCollection.parse(MemorySegment.ofArray(fixture("collection.woff2")));
        assertEquals(2, fonts.faceCount());
        for (int i = 0; i < 2; i++) compare(reference, fonts.face(i));
    }

    @Test void corrupt() throws Exception {
        var valid = fixture("slice.woff2");
        for (int offset : new int[]{8, 16, 20, 28, 40, 49}) {
            var bad = ByteBuffer.wrap(valid.clone()).putInt(offset, Integer.MAX_VALUE);
            assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(bad.array())));
        }
        var truncated = ByteBuffer.wrap(valid.clone());
        truncated.putInt(20, truncated.getInt(20) - 1);
        assertThrows(CorruptFontException.class, () -> FontFace.parse(MemorySegment.ofArray(truncated.array())));
    }

    @Test void scanDecodedDirectory(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Files.write(dir.resolve("test.WOFF2"), fixture("slice.woff2"));
        java.nio.file.Files.write(dir.resolve("test.WOFF"), Woff1DecoderTest.pack(new TestFontBuilder()));
        var entries = FontDirectoryScanner.scan(dir);
        assertEquals(2, entries.size());
        assertTrue(entries.stream().anyMatch(e -> e.familyName().equals("Slice Test")));
    }

    /// Glyphs 1 through 128 each start with a different triplet flag, followed by two short edges.
    /// The long-loca input includes the overlap bitmap. FontTools supplied the reference outlines.
    @Test void everyCoordinateTriplet() throws Exception {
        var reference = FontFace.parse(MemorySegment.ofArray(fixture("triplets.ttf")));
        var input = MemorySegment.ofArray(fixture("triplets.woff2"));
        var decoded = FontFace.parse(input);
        assertEquals(129, decoded.glyphCount());
        for (int id = 1; id <= 128; id++) compareGlyph(reference, id, decoded, id);
        verifyChecksums(Woff2Decoder.decode(input));
    }
}
