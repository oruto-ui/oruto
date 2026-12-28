package org.glavo.oruto.text.tests;

import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.unicode.BidiClass;
import org.glavo.oruto.text.unicode.EastAsianWidth;
import org.glavo.oruto.text.unicode.GraphemeBreakClass;
import org.glavo.oruto.text.unicode.IndicConjunctBreak;
import org.glavo.oruto.text.unicode.JoiningType;
import org.glavo.oruto.text.unicode.LineBreakClass;
import org.glavo.oruto.text.unicode.VerticalOrientation;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.text.unicode.UnicodeProperties.*;
import static org.junit.jupiter.api.Assertions.*;

/// Black-box checks for the packed UCD tables and script tag interning.
@NotNullByDefault
class UnicodeTrieTest {
    /// Script tags include OpenType aliases and context-free kana extensions.
    @Test
    void scriptsAndOrientation() {
        assertEquals(TableTag.of("latn"), openTypeScriptTag(0x00e9));
        assertEquals(TableTag.of("grek"), openTypeScriptTag(0x03bb));
        assertEquals(TableTag.of("cyrl"), openTypeScriptTag(0x0416));
        assertEquals(TableTag.of("hani"), openTypeScriptTag(0x20000));
        assertEquals(TableTag.of("kana"), openTypeScriptTag(0x3042));
        assertSame(openTypeScriptTag(0x3042), openTypeScriptTag(0x30fc));
        assertEquals(TableTag.of("hang"), openTypeScriptTag(0xac00));
        assertEquals(TableTag.of("DFLT"), openTypeScriptTag(0x10ffff));
        assertEquals(VerticalOrientation.TR, verticalOrientation(0x30fc));
        assertEquals(VerticalOrientation.TU, verticalOrientation(0x3002));
        assertEquals(VerticalOrientation.U, verticalOrientation(0x4e01));
        assertEquals(VerticalOrientation.R, verticalOrientation('a'));
        assertEquals(EastAsianWidth.NA, eastAsianWidth('A'));
        assertEquals(EastAsianWidth.F, eastAsianWidth(0xff21));
        assertEquals(EastAsianWidth.W, eastAsianWidth(0x4e00));
        assertEquals(LineBreakClass.ID, lineBreakClass(0x4e00));
        assertEquals(LineBreakClass.CJ, lineBreakClass(0x30fc));
        assertEquals(GraphemeBreakClass.LVT, graphemeBreakClass(0xac01));
    }

    /// Brackets are a strict subset of mirrored characters.
    @Test
    void bidiAndJoining() {
        assertEquals(BidiClass.L, bidiClass('a'));
        assertEquals(BidiClass.R, bidiClass(0x05d0));
        assertEquals(BidiClass.AL, bidiClass(0x0628));
        assertEquals(TableTag.of("hebr"), openTypeScriptTag(0x05d0));
        assertEquals(TableTag.of("arab"), openTypeScriptTag(0x0628));
        assertEquals(JoiningType.R, joiningType(0x0627));
        assertEquals(JoiningType.D, joiningType(0x0628));
        assertEquals(JoiningType.T, joiningType(0x064e));
        assertEquals(JoiningType.C, joiningType(0x200d));
        assertTrue(isOpeningBracket('('));
        assertFalse(isOpeningBracket(')'));
        assertEquals(')', bidiPairedBracket('('));
        assertEquals('[', bidiMirror(']'));
        assertEquals(0, bidiPairedBracket(0xab));
        assertEquals(0xbb, bidiMirror(0xab));
        assertTrue(isInitialQuote(0xab));
        assertTrue(isFinalQuote(0xbb));
        assertEquals('A', bidiMirror('A'));
        assertTrue(isUnassigned(0x0590));
        assertEquals(BidiClass.R, bidiClass(0x0590));
    }

    /// Variation selectors are transparent but both suffix separators interrupt joining.
    @Test
    void mongolian() {
        assertEquals(TableTag.of("mong"), openTypeScriptTag(0x1820));
        assertEquals(JoiningType.D, joiningType(0x1820));
        assertEquals(JoiningType.C, joiningType(0x180a));
        for (int cp : new int[]{0x180b, 0x180c, 0x180d, 0x180f}) {
            assertEquals(JoiningType.T, joiningType(cp));
            assertEquals(BidiClass.NSM, bidiClass(cp));
            assertEquals(GraphemeBreakClass.EXTEND, graphemeBreakClass(cp));
            assertTrue(isDefaultIgnorable(cp));
        }
        for (int cp : new int[]{0x180e, 0x202f}) {
            assertEquals(JoiningType.U, joiningType(cp));
            assertEquals(LineBreakClass.GL, lineBreakClass(cp));
        }
        assertEquals(BidiClass.BN, bidiClass(0x180e));
        assertEquals(BidiClass.CS, bidiClass(0x202f));
        assertEquals(GraphemeBreakClass.CONTROL, graphemeBreakClass(0x180e));
    }

    /// Emoji, combining marks and conjuncts use independent fields.
    @Test
    void clusterProperties() {
        assertTrue(isExtendedPictographic(0x1f603));
        assertFalse(isExtendedPictographic(0x1f1e6));
        assertEquals(GraphemeBreakClass.REGIONAL_INDICATOR, graphemeBreakClass(0x1f1ff));
        assertEquals(GraphemeBreakClass.ZWJ, graphemeBreakClass(0x200d));
        assertEquals(GraphemeBreakClass.EXTEND, graphemeBreakClass(0x1f3ff));
        assertEquals(GraphemeBreakClass.EXTEND, graphemeBreakClass(0xfe0f));
        assertEquals(IndicConjunctBreak.LINKER, indicConjunctBreak(0x09cd));
        assertTrue(isCombiningMark(0x0301));
    }

    /// Monospace terminal widths agree on controls, marks, symbols, CJK wide, fullwidth, and emoji presentation.
    @Test
    void terminalCellWidths() {
        assertEquals(0, terminalCellWidth(0));
        assertEquals(0, terminalCellWidth(0x1B));
        assertEquals(0, terminalCellWidth(0x7F));
        assertEquals(0, terminalCellWidth(0x85));
        assertEquals(0, terminalCellWidth(0x0301));
        assertEquals(0, terminalCellWidth(0x20DD));
        assertEquals(0, terminalCellWidth(0x200B));
        assertEquals(1, terminalCellWidth(' '));
        assertEquals(1, terminalCellWidth('A'));
        assertEquals(1, terminalCellWidth('~'));
        assertEquals(1, terminalCellWidth(0x2500));
        assertEquals(1, terminalCellWidth(0x2588));
        assertEquals(1, terminalCellWidth(0x2801));
        assertEquals(2, terminalCellWidth(0x4E2D));
        assertEquals(2, terminalCellWidth(0xAC00));
        assertEquals(2, terminalCellWidth(0xFF21));
        assertEquals(2, terminalCellWidth(0x1F600));
    }

    /// Keep each lookup observable, including cached enum and tag references.
    private static int query(int cp) {
        int sum = bidiClass(cp).ordinal() + lineBreakClass(cp).ordinal() + graphemeBreakClass(cp).ordinal()
                + indicConjunctBreak(cp).ordinal() + eastAsianWidth(cp).ordinal()
                + verticalOrientation(cp).ordinal() + joiningType(cp).ordinal()
                + bidiPairedBracket(cp) + bidiMirror(cp) + openTypeScriptTag(cp).value();
        return sum + (isExtendedPictographic(cp) ? 1 : 0) + (isDefaultIgnorable(cp) ? 2 : 0);
    }

    /// Measure a full traversal separately from warmup and assertions.
    @Test
    void allCodePointsAllocateNothing() {
        var bean = ManagementFactory.getPlatformMXBean(ThreadMXBean.class);
        assertTrue(bean.isThreadAllocatedMemorySupported());
        if (!bean.isThreadAllocatedMemoryEnabled()) bean.setThreadAllocatedMemoryEnabled(true);
        assertTrue(bean.getCurrentThreadAllocatedBytes() >= 0);
        long expected = checksum();
        long start = bean.getCurrentThreadAllocatedBytes();
        long measured = checksum();
        long bytes = bean.getCurrentThreadAllocatedBytes() - start;
        assertEquals(0L, bytes);
        assertNotEquals(0L, expected);
        assertEquals(expected, measured);
    }

    /// Traverse all 17 planes in code point order.
    private static long checksum() {
        long sum = 0;
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) sum += query(cp);
        return sum;
    }
}
