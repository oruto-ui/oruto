package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.util.zip.GZIPOutputStream;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;

/// Shared document ranges, lazy decoding and malformed directory handling.
@NotNullByDefault
final class SvgTableTest {
    /// Builds a two-range SVG list.
    private static FontFace font(int second, byte[] xml) {
        var table = cat(words(0), ints(10, 0), words(2, 1, 3), ints(26, xml.length),
                words(second, 7), ints(26, xml.length), xml);
        return FontFace.parse(new TestFontBuilder().put(TableTag.SVG, table).build());
    }

    /// Encodes a document for the gzip path.
    private static byte[] gzip(byte[] bytes) throws IOException {
        var result = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(result)) { out.write(bytes); }
        return result.toByteArray();
    }

    /// Both encodings expose the same immutable UTF-8 bytes.
    @Test void ranges() throws IOException {
        byte[] xml = "<svg/>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (byte[] data : new byte[][]{xml, gzip(xml)}) {
            var face = font(5, data);
            assertTrue(face.hasSvgOutlines());
            assertFalse(face.hasSvgGlyph(4));
            assertNull(face.findSvgGlyph(8));
            var doc = java.util.Objects.requireNonNull(face.findSvgGlyph(2));
            assertSame(doc, face.findSvgGlyph(3));
            assertEquals(1, doc.startGlyphId());
            assertArrayEquals(xml, doc.xmlUtf8());
            assertTrue(face.hasSvgGlyph(7));
            assertThrows(IndexOutOfBoundsException.class, () -> face.hasSvgGlyph(12));
        }
    }

    /// Invalid ranges and oversized or corrupt payloads fail before XML parsing.
    @Test void invalid() throws IOException {
        assertThrows(CorruptFontException.class, () -> font(3, bytes(1)).hasSvgGlyph(1));
        assertThrows(CorruptFontException.class, () -> font(4, bytes(31, 139)).findSvgGlyph(1));
        var face = font(5, gzip(new byte[16 * 1024 * 1024 + 1]));
        assertThrows(CorruptFontException.class, () -> face.findSvgGlyph(1));
    }
}
