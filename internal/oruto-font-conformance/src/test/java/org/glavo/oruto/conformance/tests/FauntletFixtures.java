package org.glavo.oruto.conformance.tests;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.font.VariationAxis;
import org.jetbrains.annotations.NotNullByDefault;

/// Deterministic in-memory SFNT and TTC fixtures covering all upstream fauntlet font archetypes.
@NotNullByDefault
final class FauntletFixtures {
    /// Utility class.
    private FauntletFixtures() {}

    /// Packs raw unsigned byte values.
    private static byte[] bytes(int... values) {
        byte[] out = new byte[values.length];
        for (int i = 0; i < values.length; i++) out[i] = (byte) values[i];
        return out;
    }

    /// Packs big-endian 16-bit values.
    private static byte[] words(int... values) {
        var b = ByteBuffer.allocate(values.length * 2);
        for (int v : values) b.putShort((short) v);
        return b.array();
    }

    /// Packs big-endian 32-bit values.
    private static byte[] ints(int... values) {
        var b = ByteBuffer.allocate(values.length * 4);
        for (int v : values) b.putInt(v);
        return b.array();
    }

    /// Concatenates byte segments in order.
    private static byte[] cat(byte[]... parts) {
        int total = 0;
        for (var part : parts) total += part.length;
        var out = ByteBuffer.allocate(total);
        for (var part : parts) out.put(part);
        return out.array();
    }

    /// Encodes a signed 16-bit operand in CFF DICT or Type 2 CharString format.
    private static byte[] cffShort(int value) {
        return bytes(28, (value >> 8) & 0xff, value & 0xff);
    }

    /// Builds a 1-byte-offset CFF1 or CFF2 INDEX.
    private static byte[] cffIndex(boolean modern, byte[]... items) {
        if (items.length == 0) return modern ? ints(0) : words(0);
        int total = 0;
        for (var item : items) total += item.length;
        int offSize = total + 1 <= 0xff ? 1 : total + 1 <= 0xffff ? 2 : 4;
        var head = modern ? ints(items.length) : words(items.length);
        var offsets = ByteBuffer.allocate((items.length + 1) * offSize);
        int cursor = 1;
        for (int i = 0; i <= items.length; i++) {
            putOffset(offsets, offSize, cursor);
            if (i < items.length) cursor += items[i].length;
        }
        var parts = new byte[items.length + 3][];
        parts[0] = head;
        parts[1] = bytes(offSize);
        parts[2] = offsets.array();
        System.arraycopy(items, 0, parts, 3, items.length);
        return cat(parts);
    }

    /// Writes an unsigned big-endian INDEX offset.
    private static void putOffset(ByteBuffer buffer, int width, int value) {
        for (int i = width - 1; i >= 0; i--) buffer.put((byte) ((value >>> (8 * i)) & 0xff));
    }

    /// Computes padded big-endian SFNT checksum.
    private static int checksum(ByteBuffer b, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i += 4) sum += b.getInt(i);
        return sum;
    }

    /// Serializes a sorted SFNT table directory.
    private static byte[] sfnt(int version, Map<String, byte[]> tables) {
        int n = tables.size();
        int power = Integer.highestOneBit(n);
        int offset = 12 + n * 16;
        int size = offset;
        for (var payload : tables.values()) size += (payload.length + 3) & ~3;
        var b = ByteBuffer.allocate(size).putInt(version)
                .put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
        int head = 0;
        for (var entry : tables.entrySet()) {
            if ("head".equals(entry.getKey())) head = offset;
            var payload = entry.getValue();
            b.put(offset, payload)
                    .putInt(TableTag.of(entry.getKey()).value())
                    .putInt(checksum(b, offset, offset + payload.length))
                    .putInt(offset)
                    .putInt(payload.length);
            offset += (payload.length + 3) & ~3;
        }
        if (head != 0) b.putInt(head + 8, 0xb1b0afba - checksum(b, 0, size));
        return b.array();
    }

    /// Wraps multiple SFNT table maps into a TTC v1.0 collection.
    private static byte[] ttc(int[] versions, java.util.List<Map<String, byte[]>> faces) {
        int header = 12 + 4 * faces.size();
        int total = header;
        for (var tables : faces) {
            total += 12 + tables.size() * 16;
            for (var payload : tables.values()) total += (payload.length + 3) & ~3;
        }
        var b = ByteBuffer.allocate(total).putInt(0x74746366).putInt(0x10000).putInt(faces.size()).position(header);
        for (int i = 0; i < faces.size(); i++) {
            int dir = b.position();
            b.putInt(12 + 4 * i, dir);
            var tables = faces.get(i);
            int n = tables.size();
            int power = Integer.highestOneBit(n);
            int offset = dir + 12 + n * 16;
            b.putInt(versions[i]).put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
            for (var entry : tables.entrySet()) {
                var payload = entry.getValue();
                b.put(offset, payload)
                        .putInt(TableTag.of(entry.getKey()).value())
                        .putInt(checksum(b, offset, offset + payload.length))
                        .putInt(offset)
                        .putInt(payload.length);
                offset += (payload.length + 3) & ~3;
            }
            b.position(offset);
        }
        return b.array();
    }

    /// Builds a minimal format 12 cmap mapping consecutive ASCII characters starting at {@code 'A'} to glyph 1.
    private static byte[] asciiCmap(int count) {
        var groups = ByteBuffer.allocate(count * 12);
        for (int i = 0; i < count; i++) groups.putInt('A' + i).putInt('A' + i).putInt(i + 1);
        return cat(words(0, 1, 3, 10), ints(12), words(12, 0), ints(16 + count * 12, 0, count), groups.array());
    }

    /// Builds a minimal {@code head} table.
    private static byte[] head(int unitsPerEm, int flags, int xMin, int yMin, int xMax, int yMax, int indexToLoc) {
        return ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0).putInt(0x5f0f3cf5)
                .put(words(flags, unitsPerEm)).position(36)
                .put(words(xMin, yMin, xMax, yMax, 0, 8, 2, indexToLoc, 0)).array();
    }

    /// Builds a minimal {@code hhea} table.
    private static byte[] hhea(int ascent, int descent, int lineGap, int hMetrics) {
        return ByteBuffer.allocate(36).putInt(0x10000).put(words(ascent, descent, lineGap, 600))
                .putShort(34, (short) hMetrics).array();
    }

    /// Builds a simple TrueType contour with consecutive off-curve points producing fractional midpoints.
    private static byte[] curveGlyph(byte[] instructions) {
        // Points: (0,0) on, (101,201) off, (200,400) off, (301,0) on.
        // Midpoint between points 1 and 2 is (150.5, 300.5) in unscaled design units.
        return cat(words(1, 0, 0, 301, 400, 3, instructions.length), instructions,
                bytes(1, 0, 0, 1), words(0, 101, 99, 101, 0, 201, 199, -400));
    }

    /// Builds a simple TrueType rectangle with optional hinting bytecode.
    private static byte[] rectGlyph(byte[] instructions) {
        return cat(words(1, 0, 0, 200, 400, 3, instructions.length), instructions,
                bytes(1, 1, 1, 1), words(0, 200, 0, -200, 0, 0, 400, 0));
    }

    /// Builds a single-component composite glyph record.
    private static byte[] compositeGlyph(int flags, int glyphId, int dx, int dy) {
        return cat(words(-1, 0, 0, 400, 600), words(flags, glyphId, dx, dy));
    }

    /// Packs TrueType glyphs into {@code loca} and {@code glyf} tables (short offsets).
    private static byte[][] packGlyphs(byte[]... glyphs) {
        int size = 0;
        for (var g : glyphs) size += (g.length + 1) & ~1;
        var loca = ByteBuffer.allocate((glyphs.length + 1) * 2);
        var glyf = ByteBuffer.allocate(size);
        for (int i = 0; i <= glyphs.length; i++) {
            loca.putShort((short) (glyf.position() / 2));
            if (i < glyphs.length) {
                glyf.put(glyphs[i]);
                if ((glyf.position() & 1) != 0) glyf.put((byte) 0);
            }
        }
        return new byte[][]{loca.array(), glyf.array()};
    }

    /// Creates a CFF1 hinted font with BlueValues, OtherBlues, StdHW, hintmask, subroutines, and a stemless glyph.
    static byte[] hintedCff1() {
        var nameIndex = cffIndex(false, bytes('F', 'a', 'u', 'n', 't', 'C', 'F', 'F'));
        var stringIndex = cffIndex(false);
        var globalSubrs = cffIndex(false, cat(cffShort(50), bytes(6, 11)));
        var localSubrs = cffIndex(false, cat(cffShort(50), bytes(7, 11)));
        var charset = bytes(0, 0, 1, 0, 2);
        var privateDict = cat(
                cffShort(-10), cffShort(20), cffShort(490), cffShort(10), bytes(6),
                cffShort(-200), cffShort(10), bytes(7),
                cffShort(50), bytes(10),
                cffShort(10), bytes(19)); // Subrs offset from Private DICT start, patched below
        var hintedChar = cat(
                cffShort(500),
                cffShort(0), cffShort(50), cffShort(400), cffShort(50), bytes(1),
                cffShort(0), cffShort(50), bytes(3),
                bytes(19, 0xc0),
                cffShort(10), cffShort(10), bytes(21),
                cffShort(100), cffShort(0), bytes(21),
                cffShort(0), cffShort(0), bytes(5),
                cffShort(100), cffShort(0), bytes(5),
                bytes(32, 29),
                bytes(32, 10),
                cffShort(20), cffShort(40), cffShort(60), cffShort(40), cffShort(80), cffShort(0), bytes(8),
                bytes(19, 0x40),
                cffShort(-100), cffShort(-90), bytes(5),
                bytes(14));
        var stemlessChar = cat(
                cffShort(600),
                cffShort(20), cffShort(0), bytes(21),
                cffShort(100), cffShort(50), cffShort(100), cffShort(250), cffShort(0), cffShort(300), bytes(8),
                cffShort(-100), cffShort(-300), bytes(5),
                bytes(14));
        var charStrings = cffIndex(false, bytes(14), hintedChar, stemlessChar);
        var priv = cat(
                cffShort(-10), cffShort(20), cffShort(490), cffShort(10), bytes(6),
                cffShort(-200), cffShort(10), bytes(7),
                cffShort(50), bytes(10));
        int subrsOffset = priv.length + 4;
        privateDict = cat(priv, cffShort(subrsOffset), bytes(19));
        // Compute exact offsets using a two-pass Top DICT with fixed 3-byte short operands.
        int prefixLen = 4 + nameIndex.length;
        int topDictBodyLen = 4 * 3 + 3;
        int topDictIndexLen = 2 + 1 + 1 + 1 + topDictBodyLen;
        int charsetOff = prefixLen + topDictIndexLen + stringIndex.length + globalSubrs.length;
        int charStringsOff = charsetOff + charset.length;
        int privateOff = charStringsOff + charStrings.length;
        var topDict = cat(
                cffShort(charsetOff), bytes(15),
                cffShort(charStringsOff), bytes(17),
                cffShort(privateDict.length), cffShort(privateOff), bytes(18));
        var topIndex = cffIndex(false, topDict);
        var cff = cat(bytes(1, 0, 4, 1), nameIndex, topIndex, stringIndex, globalSubrs,
                charset, charStrings, privateDict, localSubrs);
        var tables = new TreeMap<String, byte[]>();
        tables.put("CFF ", cff);
        tables.put("cmap", asciiCmap(2));
        tables.put("head", head(1000, 0, 0, -200, 600, 600, 0));
        tables.put("hhea", hhea(800, -200, 0, 3));
        tables.put("hmtx", words(500, 0, 500, 0, 600, 20));
        tables.put("maxp", cat(ints(0x5000), words(3)));
        return sfnt(0x4f54544f, tables);
    }

    /// Creates a 2-axis variable CFF2 font with FDArray, ItemVariationStore, blended Private DICT, and blended CharString.
    static byte[] variableCff2() {
        var fvar = cat(words(1, 0, 16, 2, 2, 20, 0, 12),
                ints(VariationAxis.WGHT.value(), 100 << 16, 400 << 16, 800 << 16), words(0, 256),
                ints(VariationAxis.WDTH.value(), 75 << 16, 100 << 16, 125 << 16), words(0, 257));
        // 2-axis ItemVariationStore: region 0 peaks at wght=+1, region 1 peaks at wdth=+1.
        var store = cat(words(1), ints(12), words(1), ints(40),
                words(2, 2, 0, 16384, 16384, 0, 0, 0, 0, 0, 0, 0, 16384, 16384,
                        2, 2, 2, 0, 1, 0, 0, 100, 40));
        var hvar = cat(ints(0x10000, 20, 0, 0, 0), store);
        var cffStore = cat(words(store.length), store);
        var globalSubrs = cffIndex(true);
        // Private DICT blends StdHW by both axes (base 50 + 100*wght + 40*wdth using row 1).
        var privateDict = cat(
                cffShort(-10), cffShort(20), cffShort(490), cffShort(10), bytes(6),
                cffShort(50), cffShort(20), cffShort(10), bytes(140, 23, 10));
        // CharString blends horizontal stem width and x offset with blend (op 16).
        var glyph1 = cat(
                cffShort(0), cffShort(50), cffShort(20), cffShort(10), bytes(140, 16, 1),
                cffShort(0), cffShort(100), cffShort(40), cffShort(20), bytes(140, 16, 21),
                cffShort(200), cffShort(150), cffShort(120), cffShort(200), cffShort(0), cffShort(300), bytes(8),
                cffShort(-200), cffShort(-300), bytes(5));
        var charStrings = cffIndex(true, bytes(), glyph1);
        // Two-pass fixed-width CFF2 Top DICT and FDArray.
        var fdPlaceholder = cat(cffShort(privateDict.length), cffShort(0), bytes(18));
        var fdIndexPlaceholder = cffIndex(true, fdPlaceholder);
        var topPlaceholder = cat(cffShort(0), bytes(24), cffShort(0), bytes(17), cffShort(0), bytes(12, 36));
        int vstoreOff = 5 + topPlaceholder.length + globalSubrs.length;
        int charStringsOff = vstoreOff + cffStore.length;
        int fdArrayOff = charStringsOff + charStrings.length;
        int privateOff = fdArrayOff + fdIndexPlaceholder.length;
        var fdDict = cat(cffShort(privateDict.length), cffShort(privateOff), bytes(18));
        var fdArray = cffIndex(true, fdDict);
        var topDict = cat(cffShort(vstoreOff), bytes(24),
                cffShort(charStringsOff), bytes(17),
                cffShort(fdArrayOff), bytes(12, 36));
        var cff2 = cat(bytes(2, 0, 5), words(topDict.length), topDict, globalSubrs, cffStore, charStrings, fdArray, privateDict);
        var tables = new TreeMap<String, byte[]>();
        tables.put("CFF2", cff2);
        tables.put("cmap", asciiCmap(1));
        tables.put("fvar", fvar);
        tables.put("head", head(1000, 0, 0, -200, 600, 600, 0));
        tables.put("hhea", hhea(800, -200, 0, 2));
        tables.put("hmtx", words(500, 0, 600, 0));
        tables.put("HVAR", hvar);
        tables.put("maxp", cat(ints(0x5000), words(2)));
        return sfnt(0x4f54544f, tables);
    }

    /// Builds table map for an instructed TrueType font with optional integer ppem forcing.
    private static Map<String, byte[]> hintedTrueTypeTables(boolean forcePpemToInt) {
        var fpgm = bytes(0xb0, 0, 0x2c, 0xb0, 0, 0x2e, 0x2d);
        var prep = bytes(0xb1, 0, 0, 0x42);
        var cvt = words(0, 500);
        // Glyph 1: curve with fractional unscaled midpoints and simple instructions calling fpgm[0].
        var g1 = curveGlyph(bytes(0x00, 0xb0, 0, 0x2b, 0x30));
        // Glyph 2: rectangle snapping bottom/top edges with MDAP/MDRP/IUP.
        var g2 = rectGlyph(bytes(0x00, 0xb0, 0, 0x2e, 0xb0, 2, 0x2f, 0x30));
        // Glyph 3: composite with ARGS_ARE_XY_VALUES | ROUND_XY_TO_GRID | USE_MY_METRICS.
        var g3 = compositeGlyph(0x0207, 2, 100, 120);
        var packed = packGlyphs(bytes(), g1, g2, g3);
        var tables = new TreeMap<String, byte[]>();
        tables.put("cmap", asciiCmap(3));
        tables.put("cvt ", cvt);
        tables.put("fpgm", fpgm);
        tables.put("glyf", packed[1]);
        tables.put("head", head(1000, forcePpemToInt ? 8 : 0, 0, 0, 400, 600, 0));
        tables.put("hhea", hhea(800, -200, 0, 4));
        tables.put("hmtx", words(500, 0, 600, 10, 550, 0, 550, 100));
        tables.put("loca", packed[0]);
        tables.put("maxp", cat(ints(0x10000), words(4, 8, 2, 8, 2, 2, 16, 8, 8, 4, 256, 256, 2, 2)));
        tables.put("prep", prep);
        return tables;
    }

    /// Creates an instructed TrueType font exercising {@code fpgm}, {@code prep}, {@code cvt }, curves, and composites.
    static byte[] hintedTrueType(boolean forcePpemToInt) {
        return sfnt(0x10000, hintedTrueTypeTables(forcePpemToInt));
    }

    /// Builds table map for a 2-axis variable TrueType font with {@code gvar}, {@code HVAR}, {@code cvar}, and {@code GETVARIATION}.
    private static Map<String, byte[]> variableTrueTypeTables() {
        var fvar = cat(words(1, 0, 16, 2, 2, 20, 0, 12),
                ints(VariationAxis.WDTH.value(), 75 << 16, 100 << 16, 125 << 16), words(0, 256),
                ints(VariationAxis.WGHT.value(), 100 << 16, 400 << 16, 800 << 16), words(0, 257));
        // Glyph 1 tuple 0 (wght=+1): move point 1 by +60 and phantom[1] by +100.
        // Glyph 1 tuple 1 (wdth=+1): move point 1 by +30 and phantom[1] by +50.
        var g1Var = cat(
                words(2, 12,
                        6, 0x2000, 0, 16384,
                        6, 0x2000, 16384, 0),
                bytes(1, 1, 3, 1, 60, 100, 0x81),
                bytes(1, 1, 3, 1, 30, 50, 0x81));
        int[] offsets = {0, 0, g1Var.length};
        var gvar = cat(words(1, 0, 2, 0), ints(20 + offsets.length * 4), words(2, 1), ints(20 + offsets.length * 4),
                ints(offsets), g1Var);
        // HVAR intentionally reports +101 on wght=+1 for glyph 1 (1 unit off gvar's +100) to test tolerance.
        var store = cat(words(1), ints(12), words(1), ints(40),
                words(2, 2, 0, 0, 0, 0, 16384, 16384, 0, 16384, 16384, 0, 0, 0,
                        2, 2, 2, 0, 1, 0, 0, 101, 50));
        var hvar = cat(ints(0x10000, 20, 0, 0, 0), store);
        var cvar = cat(words(1, 0, 1, 12, 2, 0x8000, 0, 16384), bytes(0, 80));
        var prep = bytes(0x91, 0x21, 0x21);
        var g1 = rectGlyph(bytes(0x00, 0xb1, 0, 0, 0x3e, 0x30));
        var packed = packGlyphs(bytes(), g1);
        var tables = new TreeMap<String, byte[]>();
        tables.put("cmap", asciiCmap(1));
        tables.put("cvar", cvar);
        tables.put("cvt ", words(100));
        tables.put("fvar", fvar);
        tables.put("glyf", packed[1]);
        tables.put("gvar", gvar);
        tables.put("head", head(1000, 0, 0, 0, 200, 400, 0));
        tables.put("hhea", hhea(800, -200, 0, 2));
        tables.put("hmtx", words(500, 0, 600, 0));
        tables.put("HVAR", hvar);
        tables.put("loca", packed[0]);
        tables.put("maxp", cat(ints(0x10000), words(2, 4, 1, 4, 1, 2, 16, 4, 4, 2, 256, 256, 1, 1)));
        tables.put("prep", prep);
        return tables;
    }

    /// Creates a 2-axis variable TrueType font exercising {@code gvar}, {@code HVAR}, {@code cvar}, and {@code GETVARIATION}.
    static byte[] variableTrueType() {
        return sfnt(0x10000, variableTrueTypeTables());
    }

    /// Creates a 2-face TTC combining static hinted and 2-axis variable TrueType faces.
    static byte[] multiFaceCollection() {
        return ttc(new int[]{0x10000, 0x10000}, java.util.List.of(hintedTrueTypeTables(false), variableTrueTypeTables()));
    }

    /// Creates a minimal non-scalable bitmap-only SFNT (EBLC/EBDT v2.0, no outlines) for {@code FT_IS_SCALABLE} checks.
    static byte[] bitmapOnly() {
        var ebdt = cat(ints(0x00020000), bytes(0xff));
        var indexSubTableHeader = cat(words(1, 5), ints(4));
        var indexSubTable = cat(indexSubTableHeader, ints(0, 1));
        var indexSubArray = cat(words(0, 0), ints(8), indexSubTable);
        var sbitLineMetrics = bytes(8, 0, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        var strike = cat(
                ints(48), // indexSubTableArrayOffset
                ints(indexSubArray.length),
                ints(1), // numberOfIndexSubTables
                ints(0), // colorRef
                sbitLineMetrics, sbitLineMetrics,
                words(0, 0), // startGlyphIndex, endGlyphIndex
                bytes(8, 8, 1, 1)); // ppemX, ppemY, bitDepth, flags
        var eblc = cat(ints(0x00020000, 1), strike, indexSubArray);
        var tables = new TreeMap<String, byte[]>();
        tables.put("cmap", asciiCmap(1));
        tables.put("EBDT", ebdt);
        tables.put("EBLC", eblc);
        tables.put("head", head(1000, 0, 0, 0, 500, 500, 0));
        tables.put("hhea", hhea(800, -200, 0, 2));
        tables.put("hmtx", words(500, 0, 500, 0));
        tables.put("maxp", cat(ints(0x5000), words(2)));
        return sfnt(0x10000, tables);
    }
}
