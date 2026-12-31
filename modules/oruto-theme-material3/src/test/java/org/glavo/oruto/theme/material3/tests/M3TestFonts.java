package org.glavo.oruto.theme.material3.tests;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeMap;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.jetbrains.annotations.NotNullByDefault;

/// Deterministic in-memory TrueType font chain shared by Material 3 component tests.
@NotNullByDefault
final class M3TestFonts {
    /// Cached single-face fallback chain covering ASCII code points.
    private static final FontFallbackChain CHAIN = buildTestFonts();

    /// Utility container only.
    private M3TestFonts() {}

    /// Returns the shared deterministic ASCII font fallback chain.
    static FontFallbackChain chain() {
        return CHAIN;
    }

    /// Synthesizes a minimal ASCII TrueType font fixture in memory.
    private static FontFallbackChain buildTestFonts() {
        int count = 128;
        Map<String, byte[]> tables = new TreeMap<>();
        tables.put("head", ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).put(words(0, 1000)).position(36)
                .put(words(0, 0, 500, 700, 0, 8, 2, 0, 0)).array());
        tables.put("maxp", cat(ints(0x10000), words(count, 4, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0)));
        tables.put("post", ByteBuffer.allocate(32).putInt(0x30000).putInt(12, 1).array());
        tables.put("hhea", ByteBuffer.allocate(36).putInt(0x10000).put(words(800, -200, 0, 600))
                .putShort(34, (short) 1).array());
        tables.put("hmtx", cat(words(600), new byte[count * 2]));
        byte[] rect = cat(words(1, 0, 0, 500, 700, 3, 0), new byte[]{49, 33, 17, 33}, words(500, -500, 700));
        ByteBuffer points = ByteBuffer.allocate(count * rect.length);
        ByteBuffer locations = ByteBuffer.allocate((count + 1) * 2);
        for (int i = 0; i < count; i++) {
            locations.putShort((short) (points.position() / 2));
            if (i != ' ') points.put(rect);
        }
        locations.putShort((short) (points.position() / 2));
        tables.put("loca", locations.array());
        tables.put("glyf", points.array());
        tables.put("cmap", cat(words(0, 1, 3, 1), ints(12),
                words(4, 32, 0, 4, 4, 1, 0, 126, 65535, 0, 32, 65535, 0, 1, 0, 0)));
        int n = tables.size();
        int power = Integer.highestOneBit(n);
        int offset = 12 + n * 16;
        int size = offset;
        for (byte[] bytes : tables.values()) size += (bytes.length + 3) & ~3;
        ByteBuffer file = ByteBuffer.allocate(size).putInt(0x10000)
                .put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
        int head = 0;
        for (var entry : tables.entrySet()) {
            if ("head".equals(entry.getKey())) head = offset;
            byte[] bytes = entry.getValue();
            file.put(offset, bytes).putInt(TableTag.of(entry.getKey()).value())
                    .putInt(checksum(file, offset, offset + bytes.length)).putInt(offset).putInt(bytes.length);
            offset += (bytes.length + 3) & ~3;
        }
        file.putInt(head + 8, 0xb1b0afba - checksum(file, 0, size));
        FontFace face = FontFace.parse(MemorySegment.ofArray(file.array()));
        return FontFallbackChain.of(new FontEntry(new FontResourceId(1), face));
    }

    /// Packs big-endian 16-bit words.
    private static byte[] words(int... values) {
        ByteBuffer b = ByteBuffer.allocate(2 * values.length);
        for (int v : values) b.putShort((short) v);
        return b.array();
    }

    /// Packs big-endian 32-bit integers.
    private static byte[] ints(int... values) {
        ByteBuffer b = ByteBuffer.allocate(4 * values.length);
        for (int v : values) b.putInt(v);
        return b.array();
    }

    /// Concatenates byte arrays in order.
    private static byte[] cat(byte[]... parts) {
        int len = 0;
        for (byte[] p : parts) len += p.length;
        byte[] out = new byte[len];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    /// Computes a big-endian OpenType table checksum.
    private static int checksum(ByteBuffer buf, int start, int end) {
        int sum = 0;
        for (int i = start; i < end; i += 4) {
            int word = 0;
            for (int j = 0; j < 4; j++) {
                word = (word << 8) | (i + j < end ? Byte.toUnsignedInt(buf.get(i + j)) : 0);
            }
            sum += word;
        }
        return sum;
    }
}
