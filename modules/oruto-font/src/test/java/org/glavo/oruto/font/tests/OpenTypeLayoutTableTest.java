package org.glavo.oruto.font.tests;

import org.glavo.oruto.font.*;
import org.glavo.oruto.font.table.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;

/// Tests table-relative addressing, required features, extensions and design-unit adjustments.
@NotNullByDefault
class OpenTypeLayoutTableTest {
    /// Independent view for each test.
    private final FontFace face = FontFace.parse(new TestFontBuilder().build());

    /// GDEF class ranges, filtering coverage and signed anchors.
    @Test
    void definitions() {
        var def = Objects.requireNonNull(face.gdef());
        for (int i = 0; i <= 4; i++) assertEquals(i, def.glyphClass(i));
        assertEquals(0, def.glyphClass(5));
        assertEquals(5, def.markAttachmentClass(3));
        assertEquals(0, def.markAttachmentClass(2));
        assertTrue(def.hasMarkGlyphSets());
        assertTrue(def.isInMarkGlyphSet(0, 3));
        assertFalse(def.isInMarkGlyphSet(0, 1));
        assertFalse(def.isInMarkGlyphSet(1, 3));
        var anchor = OpenTypeLayout.anchor(MemorySegment.ofArray(words(1, -30, -20)), 0);
        assertEquals(-30, (int)(anchor >> 32));
        assertEquals(-20, (int)anchor);
        var coverage = MemorySegment.ofArray(words(2, 2, 1, 3, 0, 8, 11, 3));
        assertEquals(5, OpenTypeLayout.coverageIndex(coverage, 0, 10));
        assertEquals(-1, OpenTypeLayout.coverageIndex(coverage, 0, 7));
    }

    /// Resolves language overrides, default script and active feature lookups.
    @Test
    void directories() {
        var sub = Objects.requireNonNull(face.gsub());
        var dir = sub.layout();
        int script = dir.scriptOffset(TableTag.of("latn"));
        assertNotEquals(0, script);
        assertEquals(dir.scriptOffset(TableTag.of("DFLT")), script);
        int lang = dir.languageOffset(script, null);
        assertEquals(lang, dir.languageOffset(script, TableTag.of("ENG ")));
        assertEquals(-1, dir.requiredFeatureIndex(lang));
        assertEquals(1, dir.featureCount(lang));
        assertEquals(0, dir.featureIndex(lang, 0));
        assertEquals(0, dir.requiredFeatureIndex(dir.languageOffset(script, TableTag.of("TRK "))));
        assertEquals(0, dir.featureIndex(TableTag.of("liga")));
        assertEquals(-1, dir.featureIndex(TableTag.of("kern")));
        assertEquals(TableTag.of("liga").value(), dir.featureTag(0));
        int[] indices = new int[5];
        assertEquals(5, dir.collectLookups(0, indices, 0));
        assertArrayEquals(new int[]{0, 1, 2, 3, 4}, indices);
        assertEquals(5, sub.lookupCount());
        assertEquals(1, sub.lookupType(0));
        assertEquals(16, sub.lookupFlag(0));
        assertEquals(0, sub.markFilteringSet(0));
        assertEquals(-1, sub.markFilteringSet(1));
        assertEquals(1, sub.subtableCount(0));
    }

    /// Both single formats and all sequence/set variants.
    @Test
    void substitution() {
        var sub = Objects.requireNonNull(face.gsub());
        int delta = sub.subtableOffset(0, 0);
        assertEquals(1, sub.lookupSingleSubst(delta, 2));
        assertEquals(-1, sub.lookupSingleSubst(delta, 1));
        assertEquals(4, sub.lookupSingleSubst(sub.subtableOffset(1, 0), 1));
        int multiple = sub.subtableOffset(2, 0), alternate = sub.subtableOffset(3, 0);
        assertEquals(2, sub.multipleCount(multiple, 5));
        assertEquals(1, sub.multipleGlyph(multiple, 5, 0));
        assertEquals(2, sub.multipleGlyph(multiple, 5, 1));
        assertEquals(0, sub.multipleCount(multiple, 1));
        assertEquals(2, sub.alternateCount(alternate, 3));
        assertEquals(5, sub.alternateGlyph(alternate, 3, 1));
        int ligatures = sub.subtableOffset(4, 0);
        assertEquals(0, sub.ligatureCount(ligatures, 2));
        assertEquals(1, sub.ligatureCount(ligatures, 1));
        int fi = sub.ligatureOffset(ligatures, 1, 0);
        assertEquals(1, sub.componentCount(fi));
        assertEquals(2, sub.componentGlyph(fi, 0));
        assertNotEquals(3, sub.componentGlyph(fi, 0));
        assertEquals(5, sub.ligatureGlyph(fi));
    }

    /// Verifies all four ValueRecord fields, two-sided pairs and mark/base anchors.
    @Test
    void positioning() {
        var pos = Objects.requireNonNull(face.gpos());
        assertEquals(5, pos.lookupCount());
        assertEquals(0, pos.layout().featureIndex(TableTag.of("kern")));
        assertEquals(2, pos.lookupType(2));
        assertEquals(16, pos.lookupFlag(2));
        assertEquals(0, pos.markFilteringSet(2));
        var a = new GlyphPositionAdjustment();
        var b = new GlyphPositionAdjustment();
        assertTrue(pos.lookupSinglePos(pos.subtableOffset(0, 0), 1, a));
        assertEquals(-1, a.xPlacement());
        assertEquals(2, a.yPlacement());
        assertEquals(-3, a.xAdvance());
        assertEquals(4, a.yAdvance());
        assertTrue(pos.lookupSinglePos(pos.subtableOffset(1, 0), 2, a));
        assertEquals(3, a.xAdvance());
        a.clear();
        int pair = pos.subtableOffset(2, 0);
        assertFalse(pos.lookupPairPos(pair, 1, 4, a, b));
        assertTrue(pos.lookupPairPos(pair, 1, 2, a, b));
        assertEquals(-60, a.xAdvance());
        assertEquals(5, b.xPlacement());
        a.clear();
        b.clear();
        int matrix = pos.subtableOffset(3, 0);
        assertTrue(pos.lookupPairPos(matrix, 1, 2, a, b));
        assertEquals(-80, a.xAdvance());
        assertEquals(7, b.yAdvance());
        assertFalse(pos.lookupPairPos(matrix, 2, 1, a, b));
        int[] values = new int[4];
        assertTrue(pos.lookupMarkBasePos(pos.subtableOffset(4, 0), 1, 3, (x, y, u, v) -> {
            values[0] = x;
            values[1] = y;
            values[2] = u;
            values[3] = v;
        }));
        assertArrayEquals(new int[]{100, 700, -20, 30}, values);
    }

    /// Device offsets cannot point beyond the table even when only design units are requested.
    @Test
    void deviceOffsets() {
        var bytes = LayoutFixtures.gpos();
        var pos = new GposTable(MemorySegment.ofArray(bytes));
        int pair = pos.subtableOffset(2, 0);
        var buffer = ByteBuffer.wrap(bytes);
        buffer.putShort(pair + 6, (short) 16);
        buffer.putShort(pair + 18, (short) -1);
        var a = new GlyphPositionAdjustment();
        var b = new GlyphPositionAdjustment();
        assertThrows(CorruptFontException.class, () -> pos.lookupPairPos(pair, 1, 2, a, b));
        assertEquals(0, a.xAdvance());
        buffer.putShort(pair + 18, (short) 0);
        assertTrue(pos.lookupPairPos(pair, 1, 2, a, b));
        assertEquals(-60, a.xAdvance());
    }

    /// Truncated arrays and invalid relative offsets cannot escape the table.
    @Test
    void bounds() {
        var raw = LayoutFixtures.gsub();
        var sub = new GsubTable(MemorySegment.ofArray(raw));
        int p = sub.subtableOffset(0, 0);
        ByteBuffer.wrap(raw).putInt(p - 4, -1);
        assertThrows(CorruptFontException.class, () -> sub.subtableOffset(0, 0));
        assertThrows(CorruptFontException.class, () -> sub.lookupSingleSubst(Integer.MAX_VALUE, 1));
        assertThrows(CorruptFontException.class, () -> OpenTypeLayout.coverageIndex(MemorySegment.ofArray(words(1, 5)), 0, 1));
        assertThrows(CorruptFontException.class, () -> OpenTypeLayout.glyphClass(MemorySegment.ofArray(words(2, 5)), 0, 1));
        var bytes = LayoutFixtures.gpos();
        var pos = new GposTable(MemorySegment.ofArray(bytes));
        int m = pos.subtableOffset(3, 0);
        ByteBuffer.wrap(bytes).putInt(m + 12, -1);
        assertThrows(CorruptFontException.class, () -> pos.lookupPairPos(m, 1, 2,
                new GlyphPositionAdjustment(), new GlyphPositionAdjustment()));
    }
}
