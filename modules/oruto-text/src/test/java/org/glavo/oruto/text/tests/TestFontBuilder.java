package org.glavo.oruto.text.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextStyle;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNullByDefault;

/// In-memory TrueType fixture with a 1000-unit em, 600-unit advances and rectangular ink.
@NotNullByDefault
final class TestFontBuilder {
    /// Number of addressable glyphs, including positional alternates.
    private static final int COUNT = 800;
    /// Sorted SFNT table payloads.
    private final Map<String, byte[]> tables = new TreeMap<>();

    /// Builds the default 20-unit style used by layout and rendering tests.
    static TextStyle style() {
        return TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), face())), 20f).build();
    }

    /// Face with full script coverage, vertical substitution and modern kerning.
    static FontFace face() {
        return new TestFontBuilder().build();
    }

    /// Packs 16-bit fields in font byte order.
    static byte[] words(int... values) {
        var bytes = ByteBuffer.allocate(2 * values.length);
        for (int value : values) bytes.putShort((short) value);
        return bytes.array();
    }

    /// Packs 32-bit fields in font byte order.
    static byte[] ints(int... values) {
        var bytes = ByteBuffer.allocate(4 * values.length);
        for (int value : values) bytes.putInt(value);
        return bytes.array();
    }

    /// Assembles parent-relative table payloads.
    static byte[] cat(byte[]... parts) {
        int size = 0;
        for (var part : parts) size += part.length;
        var bytes = ByteBuffer.allocate(size);
        for (var part : parts) bytes.put(part);
        return bytes.array();
    }

    /// Builds the fixture with all optional features enabled.
    TestFontBuilder() {
        tables.put("head", ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).put(words(0, 1000)).position(36)
                .put(words(0, 0, 200, 400, 0, 8, 2, 0, 0)).array());
        tables.put("maxp", cat(ints(0x10000), words(COUNT, 4, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0)));
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).putInt(12, 1).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(800, -200, 0, 600))
                .putShort(34, (short) 1).array());
        tables.put("vhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(500, -500, 0, 1000))
                .putShort(34, (short) 1).array());
        tables.put("hmtx", cat(words(600), new byte[COUNT * 2]));
        tables.put("vmtx", cat(words(1000), new byte[COUNT * 2]));
        var rectangle = cat(words(1, 0, 0, 200, 400, 3, 0), new byte[]{49, 51, 17, 35, -56, -56}, words(400));
        var points = ByteBuffer.allocate(COUNT * rectangle.length);
        var locations = ByteBuffer.allocate((COUNT + 1) * 2);
        for (int i = 0; i < COUNT; i++) {
            locations.putShort((short) (points.position() / 2));
            if (i != ' ') points.put(rectangle);
        }
        locations.putShort((short) (points.position() / 2));
        tables.put("loca", locations.array());
        tables.put("glyf", points.array());
        tables.put("cmap", characterMap());
        tables.put("kern", words(0, 1, 0, 20, 1, 1, 6, 0, 0, 'A', 'V', -150));
        tables.put("GDEF", words(1, 2, 14, 0, 0, 36, 46,
                2, 3, 1, 4, 3, 'X', 'X', 1, 160, 160, 2, 2, 1, 2, 2, 5,
                1, 1, 0, 8, 1, 1, 2));
        tables.put("GSUB", substitutions(true));
        tables.put("GPOS", positioning());
    }

    /// Adds common text and emoji presentations, optionally as color layers.
    TestFontBuilder presentation(boolean color) {
        var ranges = ints(0xa9, 0xa9, 170, 0x2026, 0x2026, 171, 0x2122, 0x2122, 172,
                0x2705, 0x2705, 173, 0x2764, 0x2764, 174, 0x1f600, 0x1f600, 175,
                0x1f680, 0x1f680, 176);
        var full = cat(words(12, 0), ints(16 + ranges.length, 0, ranges.length / 12), ranges);
        tables.put("cmap", cat(words(0, 2, 3, 1), ints(20), words(3, 10), ints(52), asciiMap(), full));
        if (color) {
            tables.put("COLR", cat(words(0, 7), ints(14, 56), words(1, 170, 0, 1, 171, 0, 1, 172, 0, 1,
                    173, 0, 1, 174, 0, 1, 175, 0, 1, 176, 0, 1, 180, 0)));
            tables.put("CPAL", cat(words(0, 1, 1, 1), ints(14), words(0), ints(0x123456ff)));
        }
        return this;
    }

    /// Replaces a space with an inherited-metrics composite whose own bearing differs.
    TestFontBuilder inheritedOrigin() {
        var locations = ByteBuffer.wrap(tables.get("loca"));
        int offset = Short.toUnsignedInt(locations.getShort(64)) * 2;
        byte[] outline = words(-1, 0, 0, 200, 400, 0x203, 'A', 0, 0);
        byte[] data = tables.get("glyf");
        System.arraycopy(data, offset, data, offset + outline.length, data.length - offset - outline.length);
        System.arraycopy(outline, 0, data, offset, outline.length);
        for (int i = 33; i <= COUNT; i++) locations.putShort(2 * i,
                (short) (locations.getShort(2 * i) + outline.length / 2));
        ByteBuffer.wrap(tables.get("hmtx")).putShort(66, (short) 75);
        return this;
    }

    /// Adds distinct post and OS/2 decoration metrics.
    TestFontBuilder decorations() {
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).put(8, words(-100, 50)).array());
        tables.put("OS/2", ByteBuffer.allocate(78).put(4, words(400, 5)).put(26, words(75, 300)).array());
        return this;
    }

    /// Removes modern positioning to test fallback kerning.
    TestFontBuilder legacy() {
        tables.remove("GPOS");
        return this;
    }

    /// Leaves a deliberately conflicting vrt2 mapping in place.
    TestFontBuilder withoutVert() {
        tables.put("GSUB", substitutions(false));
        return this;
    }

    /// Leaves only ASCII coverage and plain fixed advances.
    TestFontBuilder asciiOnly() {
        tables.put("cmap", cat(words(0, 1, 3, 1), ints(12), asciiMap()));
        tables.remove("GSUB");
        tables.remove("GPOS");
        tables.remove("kern");
        return this;
    }

    /// Format 4 maps printable ASCII to the same numeric glyph IDs.
    private static byte[] asciiMap() {
        return words(4, 32, 0, 4, 4, 1, 0, 126, 65535, 0, 32, 65535, 0, 1, 0, 0);
    }

    /// Adds format 12 ranges and a format 14 Mongolian FVS1 alternate.
    private static byte[] characterMap() {
        var ranges = ints(32, 126, 32, 0x0300, 0x0301, 1, 0x0323, 0x0323, 4, 0x05b0, 0x05b0, 3, 0x05d0, 0x05ea, 130,
                0x0620, 0x064a, 200, 0x064e, 0x064e, 4, 0x180e, 0x180e, 19, 0x1820, 0x1878, 260,
                0x202f, 0x202f, 32, 0x3001, 0x3002, 178, 0x30fc, 0x30fc, 170,
                0x4e2d, 0x4e2d, 180, 0x6587, 0x6587, 181, 0x65e5, 0x65e5, 182,
                0x672c, 0x672c, 183, 0x1f466, 0x1f469, 184, 0x1f600, 0x1f600, 175);
        var full = cat(words(12, 0), ints(16 + ranges.length, 0, ranges.length / 12), ranges);
        var uvs = cat(words(14), ints(30, 1), new byte[]{0, 24, 11}, ints(0, 21, 1),
                new byte[]{0, 24, 32}, words(360));
        return cat(words(0, 3, 0, 5), ints(60 + full.length), words(3, 1), ints(28),
                words(3, 10), ints(60), asciiMap(), full, uvs);
    }

    /// One subtable with explicit lookup flags.
    static byte[] lookup(int type, int flags, byte[] payload) {
        return cat(words(type, flags, 1, 8), payload);
    }

    /// Single-substitution delta over a sorted coverage.
    private static byte[] delta(int change, int... glyphs) {
        return lookup(1, 0, cat(words(1, 6, change, 1, glyphs.length), words(glyphs)));
    }

    /// DFLT features with independent joining forms, ligatures, sequence expansion and alternates.
    private static byte[] substitutions(boolean vert) {
        var features = new TreeMap<String, byte[]>();
        features.put("liga", lookup(4, 8, words(1, 18, 1, 8, 1, 4, 160, 2, 'i', 1, 1, 'f')));
        features.put("tnum", delta(161 - '1', '1'));
        features.put("salt", lookup(3, 0, words(1, 14, 1, 8, 2, 162, 163, 1, 1, 'X')));
        features.put("ss01", lookup(2, 0, words(1, 14, 1, 8, 2, 'A', 'B', 1, 1, 'X')));
        features.put("ss03", lookup(1, 2, words(1, 6, 1, 1, 1, 'X')));
        features.put("ss04", lookup(1, 4, words(1, 6, 1, 1, 1, 160)));
        features.put("ss05", lookup(1, 5 << 8, words(1, 6, 1, 1, 2, 1, 2)));
        features.put("ss06", words(1, 16, 1, 10, 0, 1, 6, 1, 1, 2, 1, 2));
        features.put("locl", delta(5, 182));
        if (vert) features.put("vert", delta(1, 170));
        features.put("vrt2", delta(2, 'A', 170, 171));
        String[] forms = {"isol", "init", "medi", "fina"};
        for (int i = 0; i < forms.length; i++) {
            features.put(forms[i], delta(100 * (i + 1), 130, 131, 207, 208, 260, 261, 262, 360));
        }
        return layout(features);
    }

    /// Pair adjustment, class kerning and two mark/base anchors.
    private static byte[] positioning() {
        var pair = words(1, 18, 4, 0, 1, 12, 1, 'V', -100, 1, 1, 'A');
        var matrix = words(2, 40, 4, 0, 24, 32, 2, 2, 0, 0, 0, -50,
                1, 'T', 1, 1, 1, 'o', 1, 1, 1, 1, 'T');
        var mark = words(1, 12, 20, 1, 28, 44, 1, 2, 2, 3, 1, 2, 'A', 130,
                2, 0, 10, 0, 10, 1, 20, 50, 2, 6, 6, 1, 120, 450);
        var features = new TreeMap<String, byte[]>();
        features.put("kern", cat(words(2, 8, 2, 10, 10 + pair.length), pair, matrix));
        features.put("mark", lookup(4, 0, mark));
        features.put("ss02", lookup(1, 0, words(1, 10, 3, 100, 50, 1, 1, 'X')));
        return layout(features);
    }

    /// Writes one lookup per feature, reserving locl for the Japanese language system.
    private static byte[] layout(Map<String, byte[]> features) {
        int n = features.size();
        int defaults = features.containsKey("locl") ? n - 1 : n;
        var scriptList = ByteBuffer.allocate(30 + 2 * (defaults + n)).putShort((short) 1)
                .putInt(TableTag.of("DFLT").value()).put(words(8, 10, 1))
                .putInt(TableTag.of("JAN ").value()).put(words(16 + 2 * defaults, 0, 65535, defaults));
        var featureList = ByteBuffer.allocate(2 + n * 12).putShort((short) n);
        int start = 2 + n * 2;
        int size = start;
        for (var bytes : features.values()) size += bytes.length;
        var lookupList = ByteBuffer.allocate(size).putShort((short) n);
        int i = 0;
        for (var feature : features.entrySet()) {
            if (!"locl".equals(feature.getKey())) scriptList.putShort((short) i);
            int featureStart = 2 + n * 6 + i * 6;
            featureList.putInt(TableTag.of(feature.getKey()).value()).putShort((short) featureStart)
                    .put(featureStart, words(0, 1, i));
            lookupList.putShort((short) start).put(start, feature.getValue());
            start += feature.getValue().length;
            i++;
        }
        scriptList.put(words(0, 65535, n));
        for (int index = 0; index < n; index++) scriptList.putShort((short) index);
        int offset = 10 + scriptList.capacity();
        return cat(words(1, 0, 10, offset, offset + featureList.capacity()),
                scriptList.array(), featureList.array(), lookupList.array());
    }

    /// Sums a four-byte-aligned table or the entire file.
    private static int checksum(ByteBuffer bytes, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i += 4) sum += bytes.getInt(i);
        return sum;
    }

    /// Parses a standalone SFNT with an aligned directory and checksum adjustment.
    FontFace build() {
        return FontFace.parse(MemorySegment.ofArray(buildBytes()));
    }

    /// Returns the complete fixture for comparison with an independent reader.
    byte[] buildBytes() {
        int n = tables.size(), power = Integer.highestOneBit(n);
        int offset = 12 + n * 16;
        int size = offset;
        for (var bytes : tables.values()) size += (bytes.length + 3) & ~3;
        var file = ByteBuffer.allocate(size).putInt(0x10000)
                .put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
        int head = 0;
        for (var table : tables.entrySet()) {
            if ("head".equals(table.getKey())) head = offset;
            var bytes = table.getValue();
            file.put(offset, bytes).putInt(TableTag.of(table.getKey()).value())
                    .putInt(checksum(file, offset, offset + bytes.length)).putInt(offset).putInt(bytes.length);
            offset += (bytes.length + 3) & ~3;
        }
        file.putInt(head + 8, 0xb1b0afba - checksum(file, 0, size));
        return file.array();
    }

    /// Contextual rule for a two-glyph input with optional chaining.
    static byte[] contextRule(int format, boolean chain) {
        if (format == 3) return chain ? words(3, 1, 22, 2, 28, 34, 1, 40, 1, 1, 1,
                1, 1, 'a', 1, 1, '-', 1, 1, '>', 1, 1, 'b')
                : words(3, 2, 1, 14, 20, 1, 1, 1, 1, '-', 1, 1, '>');
        boolean cls = format == 2;
        int header = 8 + (cls ? chain ? 6 : 2 : 0);
        int def = header + 6;
        var rule = chain ? words(1, cls ? 0 : 'a', 2, cls ? 1 : '>', 1, cls ? 0 : 'b', 1, 1, 1)
                : words(2, 1, cls ? 1 : '>', 1, 1);
        return cat(words(format, header),
                cls ? chain ? words(def, def, def) : words(def) : words(),
                words(1, def + (cls ? 8 : 0), 1, 1, '-'),
                cls ? words(1, '>', 1, 1) : words(),
                words(1, 4), rule);
    }

    /// Adds custom binary tables for positioning and contextual lookup tests.
    TestFontBuilder table(String tag, byte[] data) {
        tables.put(tag, data);
        return this;
    }

    /// Activates only the first lookup so nested dispatch is observable.
    TestFontBuilder contextual(String tag, byte[] active, byte[] nested) {
        var features = new TreeMap<String, byte[]>();
        features.put("calt", active);
        features.put("ss03", nested);
        return table(tag, layout(features));
    }

    /// Shapes a sample at 20 pixels per em.
    org.glavo.oruto.text.TextLayoutResult shape(String text) {
        var style = TextStyle.builder(FontFallbackChain.of(new FontEntry(new FontResourceId(1), build())), 20).build();
        return new org.glavo.oruto.text.TextLayoutEngine().layout(org.glavo.oruto.text.TextParagraph.of(text, style),
                new org.glavo.oruto.text.TextLayoutConstraints(1000, org.glavo.oruto.text.WritingMode.HORIZONTAL_TB,
                        org.glavo.oruto.text.TextDirection.LTR, org.glavo.oruto.text.TextAlign.START, 0, 64));
    }

    /// Selects the script system and gives nonspacing marks zero horizontal advance.
    TestFontBuilder scriptSystem(String tag, String alphabet, Map<String, byte[]> features) {
        script(alphabet, features);
        // The fixture has one script record immediately following the layout header and count.
        ByteBuffer.wrap(tables.get("GSUB")).putInt(12, TableTag.of(tag).value());
        var advances = ByteBuffer.allocate(COUNT * 4);
        for (int i = 0; i < COUNT; i++) advances.putInt(600 << 16);
        int id = 10;
        for (int cp : alphabet.codePoints().toArray()) {
            if (Character.getType(cp) == Character.NON_SPACING_MARK) advances.putInt(id * 4, 0);
            id++;
        }
        ByteBuffer.wrap(tables.get("hhea")).putShort(34, (short) COUNT);
        return table("hmtx", advances.array());
    }

    /// Maps each listed scalar to a consecutive test glyph starting at 10.
    TestFontBuilder script(String alphabet, Map<String, byte[]> features) {
        var map = new TreeMap<Integer, Integer>();
        int id = 10;
        for (int cp : alphabet.codePoints().toArray()) map.put(cp, id++);
        var groups = ByteBuffer.allocate(map.size() * 12);
        map.forEach((cp, glyph) -> groups.putInt(cp).putInt(cp).putInt(glyph));
        table("cmap", cat(words(0, 1, 3, 10), ints(12), words(12, 0),
                ints(16 + groups.capacity(), 0, map.size()), groups.array()));
        if (!features.isEmpty()) table("GSUB", layout(new TreeMap<>(features)));
        return this;
    }
}
