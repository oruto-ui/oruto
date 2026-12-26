package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.font.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.*;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;

import static org.glavo.oruto.font.tests.WebFontDecoderTest.compareGlyph;

/// Checks identifier closure independently of retained character mappings.
@NotNullByDefault
final class FontSubsetterTest {
    static TestFontBuilder compact() {
        var font = new TestFontBuilder();
        font.version = 0x4f54544f;
        font.tables.remove("glyf");
        font.tables.remove("loca");
        var program = bytes(139,139,21,159,6,159,7,14);
        var chars = ByteBuffer.allocate(128).putShort((short)12).put((byte)1);
        for (int i = 0; i <= 12; i++) chars.put((byte)(1 + program.length * i));
        for (int i = 0; i < 12; i++) chars.put(program);
        return font.put(CFF, cat(bytes(1,0,4,1), words(1), bytes(1,1,2,65),
                words(1), bytes(1,1,3,160,17), words(0,0), Arrays.copyOf(chars.array(), chars.position())));
    }

    static FontFace validate(SubsetResult result) {
        var sfnt = MemorySegment.ofArray(result.sfntBytes());
        WebFontDecoderTest.verifyChecksums(sfnt);
        return FontFace.parse(sfnt);
    }

    @Test void closure() {
        var source = new TestFontBuilder().build();
        var original = FontFace.parse(source);
        var subset = FontSubsetter.subsetGlyphIds(original, List.of(10), Map.of(65, 10, 0x1f600, 3), SubsetOptions.DEFAULT);
        assertEquals(Map.of(0,0,1,1,2,2,3,3,10,4), subset.oldToNewGlyphId());
        assertTrue(subset.sfntBytes().length < source.byteSize());
        var face = validate(subset);
        assertEquals(4, face.glyphId(65));
        assertEquals(3, face.glyphId(0x1f600));
        assertEquals(-45, face.kerning(1, 2));
        compareGlyph(original, 10, face, 4);
        var sparse = validate(FontSubsetter.subsetGlyphIds(original, List.of(10), Map.of(65,10),
                new SubsetOptions(false, false, true, false)));
        assertEquals(10, sparse.glyphId(65));
        assertFalse(sparse.hasTable(KERN));
        assertFalse(sparse.hasTable(NAME));
    }

    @Test void cff() {
        var source = compact().build();
        var original = FontFace.parse(source);
        var subset = FontSubsetter.subsetCodepoints(original, List.of(65, 0x1f600), SubsetOptions.DEFAULT);
        var face = validate(subset);
        assertTrue(subset.sfntBytes().length < source.byteSize());
        compareGlyph(original, 3, face, 3);
        assertFalse(face.emitOutline(2, 1000, true, new OutlineProbe()));
    }

    @Test void licenseAndCycles() {
        var font = new TestFontBuilder();
        for (int flag : new int[]{2, 256, 512}) {
            ByteBuffer.wrap(font.table(OS2)).putShort(8, (short)flag);
            var face = FontFace.parse(font.build());
            assertThrows(UnsupportedFontException.class, () ->
                    FontSubsetter.subsetCodepoints(face, List.of(65), SubsetOptions.DEFAULT));
            if (flag == 2) validate(FontSubsetter.subsetCodepoints(face, List.of(65),
                    new SubsetOptions(true, true, false, true)));
        }
        var cycle = new TestFontBuilder().glyphs(false, rectangle(), composite(3, 1, 0, 0));
        assertThrows(CorruptFontException.class, () ->
                FontSubsetter.subsetCodepoints(FontFace.parse(cycle.build()), List.of(65), SubsetOptions.DEFAULT));
        var valid = FontFace.parse(new TestFontBuilder().build());
        assertThrows(IllegalArgumentException.class, () ->
                FontSubsetter.subsetGlyphIds(valid, List.of(999), Map.of(), SubsetOptions.DEFAULT));
        assertThrows(IllegalArgumentException.class, () ->
                FontSubsetter.subsetGlyphIds(valid, List.of(1), Map.of(0xd800, 1), SubsetOptions.DEFAULT));
    }
}
