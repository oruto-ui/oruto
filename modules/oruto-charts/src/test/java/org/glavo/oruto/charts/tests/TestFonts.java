package org.glavo.oruto.charts.tests;

import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNullByDefault;

/// Minimal in-memory TrueType fixture shared by chart layout and PDF round-trip tests.
@NotNullByDefault
final class TestFonts {
    /// Number of addressable ASCII glyphs.
    private static final int COUNT = 128;
    /// Sorted SFNT tables.
    private final Map<String, byte[]> tables = new TreeMap<>();
    /// Parsed shared font face.
    private static final FontFace FACE = new TestFonts().build();

    /// Returns the parsed in-memory TrueType face.
    static FontFace face() {
        return FACE;
    }

    /// Returns a single-font fallback chain backed by {@link #FACE}.
    static FontFallbackChain chain() {
        return FontFallbackChain.of(new FontEntry(new FontResourceId(1), FACE));
    }

    /// Packs big-endian 16-bit words.
    private static byte[] words(int... values) {
        var bytes = ByteBuffer.allocate(2 * values.length);
        for (int value : values) bytes.putShort((short) value);
        return bytes.array();
    }

    /// Packs big-endian 32-bit ints.
    private static byte[] ints(int... values) {
        var bytes = ByteBuffer.allocate(4 * values.length);
        for (int value : values) bytes.putInt(value);
        return bytes.array();
    }

    /// Concatenates byte arrays.
    private static byte[] cat(byte[]... parts) {
        int size = 0;
        for (var part : parts) size += part.length;
        var bytes = ByteBuffer.allocate(size);
        for (var part : parts) bytes.put(part);
        return bytes.array();
    }

    /// Populates minimal SFNT tables for printable ASCII glyphs.
    TestFonts() {
        tables.put("head", ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).put(words(0, 1000)).position(36)
                .put(words(0, 0, 500, 700, 0, 8, 2, 0, 0)).array());
        tables.put("maxp", cat(ints(0x10000), words(COUNT, 4, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0)));
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).putInt(12, 1).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(800, -200, 0, 600))
                .putShort(34, (short) 1).array());
        tables.put("vhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(500, -500, 0, 1000))
                .putShort(34, (short) 1).array());
        tables.put("hmtx", cat(words(600), new byte[COUNT * 2]));
        tables.put("vmtx", cat(words(1000), new byte[COUNT * 2]));
        var rectangle = cat(words(1, 0, 0, 500, 700, 3, 0), new byte[]{49, 33, 17, 33}, words(500, -500, 700));
        var points = ByteBuffer.allocate(COUNT * rectangle.length);
        var locations = ByteBuffer.allocate((COUNT + 1) * 2);
        for (int i = 0; i < COUNT; i++) {
            locations.putShort((short) (points.position() / 2));
            if (i != ' ') points.put(rectangle);
        }
        locations.putShort((short) (points.position() / 2));
        tables.put("loca", locations.array());
        tables.put("glyf", points.array());
        tables.put("cmap", cat(words(0, 1, 3, 1), ints(12), asciiMap()));
    }

    /// Format 4 identity map for printable ASCII.
    private static byte[] asciiMap() {
        return words(4, 32, 0, 4, 4, 1, 0, 126, 65535, 0, 32, 65535, 0, 1, 0, 0);
    }

    /// Computes SFNT table checksum.
    private static int checksum(ByteBuffer bytes, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i += 4) sum += bytes.getInt(i);
        return sum;
    }

    /// Parses the assembled in-memory TrueType face.
    FontFace build() {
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
        return FontFace.parse(MemorySegment.ofArray(file.array()));
    }
}
