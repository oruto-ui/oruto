package org.glavo.oruto.tui;

import org.glavo.oruto.font.FontFace;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Built-in pure-Java monospaced SFNT font covering ASCII, Box Drawing, Block Elements, and Braille.
/// Guarantees exact {@code 0.5 em} ({@code 8px} at {@code 16px}) cell advances even on fontless hosts.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TuiFont {
    /// Registered family name.
    public static final String FAMILY_NAME = "Oruto TUI Mono";
    /// Units per em matching standard TrueType scale.
    private static final int UNITS_PER_EM = 1000;
    /// Half-em advance producing exact 8px cell width at 16px font size.
    private static final int ADVANCE_WIDTH = 500;

    /// Inclusive start codepoints for supported Unicode blocks.
    private static final int @Unmodifiable [] RANGE_STARTS = {0x0020, 0x2500, 0x2580, 0x25A0, 0x2800};
    /// Inclusive end codepoints matching {@link #RANGE_STARTS}.
    private static final int @Unmodifiable [] RANGE_ENDS = {0x007E, 0x257F, 0x259F, 0x25FF, 0x28FF};
    /// Starting glyph index (1-based; glyph 0 is `.notdef`) for each block.
    private static final int @Unmodifiable [] RANGE_GIDS = computeRangeGids();
    /// Total glyph count including `.notdef`.
    private static final int GLYPH_COUNT = RANGE_GIDS[RANGE_GIDS.length - 1]
            + (RANGE_ENDS[RANGE_ENDS.length - 1] - RANGE_STARTS[RANGE_STARTS.length - 1] + 1);
    /// Lazily retained default immutable face.
    private static volatile FontFace DEFAULT_FACE = createDefaultFace();

    /// Static utility only.
    private TuiFont() {}

    /// Returns the shared synthetic monospaced {@link FontFace}.
    public static FontFace defaultFace() {
        return DEFAULT_FACE;
    }

    /// O(1) reverse mapping from a glyph ID produced by {@link #defaultFace()} back to its Unicode scalar.
    /// Returns {@code -1} for `.notdef` or out-of-range glyph IDs.
    public static int codepointForGlyph(int glyphId) {
        if (glyphId <= 0 || glyphId >= GLYPH_COUNT) {
            return -1;
        }
        for (int i = RANGE_GIDS.length - 1; i >= 0; i--) {
            if (glyphId >= RANGE_GIDS[i]) {
                return RANGE_STARTS[i] + (glyphId - RANGE_GIDS[i]);
            }
        }
        return -1;
    }

    /// Precomputes contiguous glyph ID offsets for each covered Unicode block.
    private static int[] computeRangeGids() {
        int[] starts = new int[RANGE_STARTS.length];
        int next = 1;
        for (int i = 0; i < RANGE_STARTS.length; i++) {
            starts[i] = next;
            next += RANGE_ENDS[i] - RANGE_STARTS[i] + 1;
        }
        return starts;
    }

    /// Builds and parses the complete in-memory SFNT byte payload.
    private static FontFace createDefaultFace() {
        var tables = new TreeMap<Integer, byte[]>();
        tables.put(tag("OS/2"), buildOs2());
        tables.put(tag("cmap"), buildCmap());
        tables.put(tag("glyf"), new byte[4]);
        tables.put(tag("head"), buildHead());
        tables.put(tag("hhea"), buildHhea());
        tables.put(tag("hmtx"), buildHmtx());
        tables.put(tag("loca"), new byte[(GLYPH_COUNT + 1) * 2]);
        tables.put(tag("maxp"), buildMaxp());
        tables.put(tag("name"), buildName());
        tables.put(tag("post"), buildPost());
        byte[] sfnt = assembleSfnt(tables);
        return FontFace.parse(MemorySegment.ofArray(sfnt));
    }

    /// Builds the `head` table.
    private static byte[] buildHead() {
        ByteBuffer b = ByteBuffer.allocate(54);
        b.putInt(0x00010000); // majorVersion/minorVersion
        b.putInt(0x00010000); // fontRevision
        b.putInt(0);          // checksumAdjustment
        b.putInt(0x5F0F3CF5); // magicNumber
        b.putShort((short) 0); // flags
        b.putShort((short) UNITS_PER_EM);
        b.putLong(0L);        // created
        b.putLong(0L);        // modified
        b.putShort((short) 0);    // xMin
        b.putShort((short) -200); // yMin
        b.putShort((short) ADVANCE_WIDTH); // xMax
        b.putShort((short) 800);  // yMax
        b.putShort((short) 0);    // macStyle
        b.putShort((short) 8);    // lowestRecPPEM
        b.putShort((short) 2);    // fontDirectionHint
        b.putShort((short) 0);    // indexToLocFormat (short)
        b.putShort((short) 0);    // glyphDataFormat
        return b.array();
    }

    /// Builds the `hhea` table.
    private static byte[] buildHhea() {
        ByteBuffer b = ByteBuffer.allocate(36);
        b.putInt(0x00010000);
        b.putShort((short) 800);  // ascender
        b.putShort((short) -200); // descender
        b.putShort((short) 0);    // lineGap
        b.putShort((short) ADVANCE_WIDTH); // advanceWidthMax
        b.putShort((short) 0);    // minLeftSideBearing
        b.putShort((short) 0);    // minRightSideBearing
        b.putShort((short) ADVANCE_WIDTH); // xMaxExtent
        b.putShort((short) 1);    // caretSlopeRise
        b.putShort((short) 0);    // caretSlopeRun
        b.putShort((short) 0);    // caretOffset
        b.position(32);
        b.putShort((short) 0);    // metricDataFormat
        b.putShort((short) 1);    // numberOfHMetrics (uniform monospace)
        return b.array();
    }

    /// Builds the `maxp` table (version 1.0 for TrueType outlines).
    private static byte[] buildMaxp() {
        ByteBuffer b = ByteBuffer.allocate(32);
        b.putInt(0x00010000);
        b.putShort((short) GLYPH_COUNT);
        return b.array();
    }

    /// Builds the `hmtx` table assigning uniform half-em advance to every glyph.
    private static byte[] buildHmtx() {
        ByteBuffer b = ByteBuffer.allocate(2 * (1 + GLYPH_COUNT));
        b.putShort((short) ADVANCE_WIDTH);
        b.putShort((short) 0);
        return b.array();
    }

    /// Builds the `OS/2` version 2 table with typographic metrics.
    private static byte[] buildOs2() {
        ByteBuffer b = ByteBuffer.allocate(96);
        b.putShort((short) 2);   // version
        b.putShort((short) ADVANCE_WIDTH); // xAvgCharWidth
        b.putShort((short) 400); // usWeightClass
        b.putShort((short) 5);   // usWidthClass
        b.putShort((short) 0);   // fsType
        b.putShort(68, (short) 800);  // sTypoAscender
        b.putShort(70, (short) -200); // sTypoDescender
        b.putShort(72, (short) 0);    // sTypoLineGap
        b.putShort(62, (short) (64 | 128)); // REGULAR | USE_TYPO_METRICS
        b.putShort(74, (short) 800);  // usWinAscent
        b.putShort(76, (short) 200);  // usWinDescent
        b.putShort(86, (short) 500);  // sxHeight
        b.putShort(88, (short) 700);  // sCapHeight
        return b.array();
    }

    /// Builds a format 3.0 `post` table marking the font fixed-pitch.
    private static byte[] buildPost() {
        ByteBuffer b = ByteBuffer.allocate(32);
        b.putInt(0x00030000); // format 3.0
        b.putInt(12, 1);      // isFixedPitch = true
        return b.array();
    }

    /// Builds a format 4 Windows Unicode `cmap` mapping all supported terminal character blocks.
    private static byte[] buildCmap() {
        int segCount = RANGE_STARTS.length + 1; // + sentinel 0xFFFF
        int segCountX2 = segCount * 2;
        int subtableLen = 16 + segCount * 8;
        ByteBuffer b = ByteBuffer.allocate(12 + subtableLen);
        // cmap header
        b.putShort((short) 0); // version
        b.putShort((short) 1); // numTables
        b.putShort((short) 3); // platformID (Windows)
        b.putShort((short) 1); // encodingID (Unicode BMP)
        b.putInt(12);          // subtable offset
        // format 4 subtable
        b.putShort((short) 4); // format
        b.putShort((short) subtableLen);
        b.putShort((short) 0); // language
        b.putShort((short) segCountX2);
        int searchRange = Integer.highestOneBit(segCount) * 2;
        int entrySelector = Integer.numberOfTrailingZeros(Integer.highestOneBit(segCount));
        b.putShort((short) searchRange);
        b.putShort((short) entrySelector);
        b.putShort((short) (segCountX2 - searchRange));
        // endCode
        for (int end : RANGE_ENDS) b.putShort((short) end);
        b.putShort((short) 0xFFFF);
        b.putShort((short) 0); // reservedPad
        // startCode
        for (int start : RANGE_STARTS) b.putShort((short) start);
        b.putShort((short) 0xFFFF);
        // idDelta
        for (int i = 0; i < RANGE_STARTS.length; i++) {
            b.putShort((short) (RANGE_GIDS[i] - RANGE_STARTS[i]));
        }
        b.putShort((short) 1); // 0xFFFF + 1 == 0
        // idRangeOffset (all zero)
        for (int i = 0; i < segCount; i++) b.putShort((short) 0);
        return b.array();
    }

    /// Builds a minimal Windows Unicode `name` table.
    private static byte[] buildName() {
        int[] ids = {1, 2, 4, 6, 16, 17};
        String[] values = {FAMILY_NAME, "Regular", FAMILY_NAME, "OrutoTUIMono", FAMILY_NAME, "Regular"};
        var strings = new ByteArrayOutputStream();
        int[] offsets = new int[ids.length];
        int[] lengths = new int[ids.length];
        for (int i = 0; i < ids.length; i++) {
            byte[] utf16 = values[i].getBytes(StandardCharsets.UTF_16BE);
            offsets[i] = strings.size();
            lengths[i] = utf16.length;
            strings.writeBytes(utf16);
        }
        byte[] strBytes = strings.toByteArray();
        int storage = 6 + ids.length * 12;
        ByteBuffer b = ByteBuffer.allocate(storage + strBytes.length);
        b.putShort((short) 0);
        b.putShort((short) ids.length);
        b.putShort((short) storage);
        for (int i = 0; i < ids.length; i++) {
            b.putShort((short) 3);      // Windows
            b.putShort((short) 1);      // Unicode BMP
            b.putShort((short) 0x0409); // US English
            b.putShort((short) ids[i]);
            b.putShort((short) lengths[i]);
            b.putShort((short) offsets[i]);
        }
        b.put(strBytes);
        return b.array();
    }

    /// Packs sorted tables into a valid TrueType SFNT binary container.
    private static byte[] assembleSfnt(TreeMap<Integer, byte[]> tables) {
        int count = tables.size();
        int headerSize = 12 + count * 16;
        int total = headerSize;
        for (byte[] data : tables.values()) {
            total += (data.length + 3) & ~3;
        }
        ByteBuffer out = ByteBuffer.allocate(total);
        out.putInt(0x00010000);
        out.putShort((short) count);
        int entrySelector = Integer.numberOfTrailingZeros(Integer.highestOneBit(count));
        int searchRange = Integer.highestOneBit(count) * 16;
        out.putShort((short) searchRange);
        out.putShort((short) entrySelector);
        out.putShort((short) (count * 16 - searchRange));

        int offset = headerSize;
        for (var entry : tables.entrySet()) {
            byte[] data = entry.getValue();
            out.putInt(entry.getKey());
            out.putInt(0); // checksum (optional for in-memory parsing)
            out.putInt(offset);
            out.putInt(data.length);
            offset += (data.length + 3) & ~3;
        }
        for (byte[] data : tables.values()) {
            out.put(data);
            int pad = ((data.length + 3) & ~3) - data.length;
            for (int i = 0; i < pad; i++) out.put((byte) 0);
        }
        return out.array();
    }

    /// Encodes a four-character OpenType table tag in big-endian integer order.
    private static int tag(String s) {
        return (s.charAt(0) << 24) | (s.charAt(1) << 16) | (s.charAt(2) << 8) | s.charAt(3);
    }
}
