package org.glavo.oruto.font.tests;

import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.font.*;
import java.nio.ByteBuffer;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.font.tests.VariableFontAxisAndMetricsTest.*;

/// Compact outline operators, addressing, default variations and reuse.
@NotNullByDefault
class CffOutlineTest {
    /// Creates a one-element CFF or CFF2 INDEX.
    static byte[] index(boolean modern, byte[] code) {
        return cat(modern ? ints(1) : words(1), bytes(1, 1, 1+code.length), code);
    }

    /// Replaces TrueType with one compact program.
    static FontFace face(boolean modern, byte[] table) {
        var font = new TestFontBuilder();
        font.version = 0x4f54544f;
        font.tables.remove("glyf");
        font.tables.remove("loca");
        font.put(MAXP, cat(ints(0x5000), words(1)));
        font.put(HHEA, ByteBuffer.wrap(font.table(HHEA)).putShort(34, (short) 1).array());
        font.put(VHEA, ByteBuffer.wrap(font.table(VHEA)).putShort(34, (short) 1).array());
        return FontFace.parse(font.put(modern ? CFF2 : CFF, table).build());
    }

    /// Private DICT with both local and global subroutines, including a width and one mask.
    static FontFace classic(boolean recursive) {
        var global = index(false, bytes(149, 6, 11));
        var local = index(false, recursive ? bytes(32, 10, 11) : bytes(159, 7, 11));
        var prefix = cat(bytes(1,0,4,1), index(false, bytes(65)));
        int priv = prefix.length + 5 + 5 + 2 + global.length;
        int chars = priv + 2 + local.length;
        var top = index(false, bytes(chars+139,17,141,139+priv,18));
        var code = bytes(240,139,150,1,19,128,149,159,21,32,29,32,10,
                140,141,142,143,144,145,8,140,141,142,143,31,140,141,142,143,30,14);
        return face(false, cat(prefix, top, words(0), global, bytes(141,19), local, index(false, code)));
    }

    /// Validates each cubic control and screen-space reflection.
    @Test void curves() {
        var sink = new OutlineProbe();
        var f = classic(false);
        assertTrue(f.emitOutline(0, 1000, true, sink));
        assertEquals(3, sink.curves);
        assertEquals(1, sink.contours);
        assertArrayEquals(new float[] {10,-20,20,-20,20,-40,21,-42,24,-46,29,-52,
                30,-52,32,-55,32,-59,32,-60,34,-63,38,-63}, Arrays.copyOf(sink.coords, sink.used));
        assertThrows(CorruptFontException.class, () -> classic(true).emitOutline(0, 10, true, sink));
    }

    /// FDSelect formats use the same local subroutine and explicit BCD matrix.
    @Test void cid() {
        for (int format : new int[] {0,3,4}) {
            var selector = switch (format) {
                case 0 -> bytes(0,0);
                case 3 -> cat(bytes(3), words(1,0), bytes(0), words(1));
                default -> cat(bytes(4), ints(1,0), words(0), ints(1));
            };
            var head = cat(bytes(1,0,4,1), index(false, bytes(65)));
            var matrix = bytes(30,0x0a,0x00,0x2f,139,139,30,0x0a,0x00,0x2f,139,139,12,7);
            var ros = bytes(139,139,139,12,30);
            int select = head.length+5+matrix.length+ros.length+8+4;
            int fd = select + selector.length, priv = fd + 8;
            var local = index(false, bytes(149,6,11));
            int chars = priv+2+local.length;
            var top = index(false, cat(ros, matrix, bytes(139+chars,17,139+fd,12,36,139+select,12,37)));
            var font = face(false, cat(head, top, words(0,0), selector, index(false, bytes(141,139+priv,18)),
                    bytes(141,19), local, index(false, bytes(139,139,21,32,10,14))));
            var sink = new OutlineProbe();
            assertTrue(font.emitOutline(0, 1000, false, sink));
            assertEquals(20, sink.coords[2]);
        }
    }

    /// Empty moves and zero-length lines do not add contours to compact outlines.
    @Test void emptyContours() {
        byte[] first = bytes(149,159,21,139,139,5);
        var empty = face(true, cat(bytes(2,0,5,0,2,150,17), ints(0), index(true,first)));
        var sink = new OutlineProbe();
        assertFalse(empty.emitOutline(0,1000,false,sink));
        assertEquals(0,sink.used);
        byte[] code = cat(first, bytes(144,139,21,149,6), first);
        var font = face(true, cat(bytes(2,0,5,0,2,150,17), ints(0), index(true,code)));
        assertTrue(font.emitOutline(0,1000,false,sink));
        assertEquals(1,sink.contours);
        assertArrayEquals(new float[]{15,20,25,20}, Arrays.copyOf(sink.coords,sink.used));
    }

    /// Alternating, constrained and flex curves share one operand workspace.
    @Test void compactCurves() {
        for (int op : new int[] {26,27,30,31,34,35,36,37}) {
            int operands = switch (op) {
                case 34 -> 7;
                case 35 -> 13;
                case 36 -> 9;
                case 37 -> 11;
                default -> 9;
            };
            byte[] deltas = new byte[operands];
            Arrays.fill(deltas, (byte) 140);
            byte[] code = cat(bytes(139,139,21), deltas, op < 34 ? bytes(op) : bytes(12,op));
            var sink = new OutlineProbe();
            var font = face(true, cat(bytes(2,0,5,0,2,150,17),ints(0),index(true,code)));
            assertTrue(font.emitOutline(0,1000,false,sink));
            assertEquals(2,sink.curves);
            assertEquals(1,sink.contours);
        }
    }

    /// A single region delta does not alter the default instance.
    @Test void cff2() {
        var store = cat(words(18,1), ints(0), words(1), ints(12), words(0,0,1,0));
        var code = bytes(139,15,149,159,140,16,139,21,149,6);
        var sink = new OutlineProbe();
        var font = face(true, cat(bytes(2,0,5,0,4,139+13+store.length,17,152,24),
                ints(0), store, index(true, code)));
        assertTrue(font.emitOutline(0, 1000, false, sink));
        assertArrayEquals(new float[] {10,0,20,0}, Arrays.copyOf(sink.coords, sink.used));
    }

    /// Truncation and stack errors never escape as raw bounds exceptions.
    @Test void corrupt() {
        for (var code : new byte[][] {bytes(28), bytes(10), bytes(139,21), bytes(139,139,21,140,8), new byte[514]}) {
            if (code.length > 500) Arrays.fill(code, (byte) 139);
            var font = face(true, cat(bytes(2,0,5,0,2,150,17), ints(0), index(true, code)));
            assertThrows(CorruptFontException.class, () -> font.emitOutline(0, 12, false, new OutlineProbe()));
        }
    }

    /// Top DICT omits FontMatrix (default 0.001) and FD DICT supplies 0.5 scale -> effective 0.0005.
    @Test void cidDefaultTopMatrixComposesWithFdMatrix() {
        var head = cat(bytes(1, 0, 4, 1), index(false, bytes(65)));
        var ros = bytes(139, 139, 139, 12, 30);
        var fdMatrix = bytes(30, 0x0a, 0x5f, 139, 139, 30, 0x0a, 0x5f, 139, 139, 12, 7);
        var selector = bytes(0, 0);
        int select = head.length + 5 + ros.length + 8 + 4;
        int fd = select + selector.length;
        var fdDict = cat(fdMatrix, bytes(139, 139, 18));
        var fdIndex = index(false, fdDict);
        int chars = fd + fdIndex.length;
        var top = index(false, cat(ros, bytes(139 + chars, 17, 139 + fd, 12, 36, 139 + select, 12, 37)));
        var font = face(false, cat(head, top, words(0, 0), selector, fdIndex,
                index(false, bytes(139, 139, 21, 159, 6, 14))));
        var sink = new OutlineProbe();
        assertTrue(font.emitOutline(0, 1000, false, sink));
        // 1000 * 0.001 (default top) * 0.5 (FD) * 20 = 10
        assertEquals(10f, sink.coords[2], 0.001f);
    }

    /// Blends both coordinates of an initial CFF2 moveto across weight coordinates.
    @Test void cff2Blend() {
        var builder = variable();
        builder.version = 0x4f54544f;
        builder.tables.remove("glyf");
        builder.tables.remove("loca");
        byte[] store = cat(words(store().length), store());
        var code = bytes(149, 159, 179, 119, 141, 16, 21, 149, 6);
        var table = cat(bytes(2, 0, 5, 0, 4, 139 + 13 + store.length, 17, 152, 24), ints(0), store,
                ints(1), bytes(1, 1, 1 + code.length), code);
        var face = FontFace.parse(builder.put(CFF2, table).build());
        for (int w : new int[]{400, 550, 700, 800}) {
            var sink = new OutlineProbe();
            face.withVariations(VariationSetting.weight(w)).emitOutline(0, 1000, false, sink);
            assertEquals(10 + (w - 400) / 10f, sink.coords[0]);
            assertEquals(20 - (w - 400) / 20f, sink.coords[1]);
        }
    }
}
