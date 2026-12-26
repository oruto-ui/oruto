package org.glavo.oruto.font.tests;

import org.glavo.oruto.font.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.TableTag.*;

/// Deterministic big-endian SFNT fixtures. Table payloads can be replaced for negative tests.
@NotNullByDefault
final class TestFontBuilder {
    /// Sorted table directory.
    final Map<String, byte[]> tables = new TreeMap<>();
    /// TrueType, true or OTTO signature.
    int version = 0x10000;

    /// Packs bytes in wire order.
    static byte[] bytes(int... values) {
        byte[] result = new byte[values.length];
        for (int i = 0; i < values.length; i++) result[i] = (byte) values[i];
        return result;
    }

    /// Packs signed and unsigned shorts.
    static byte[] words(int... values) {
        var b = ByteBuffer.allocate(2 * values.length);
        for (int v : values) b.putShort((short) v);
        return b.array();
    }

    /// Packs full-width offsets.
    static byte[] ints(int... values) {
        var b = ByteBuffer.allocate(4 * values.length);
        for (int v : values) b.putInt(v);
        return b.array();
    }

    /// Concatenates records.
    static byte[] cat(byte[]... chunks) {
        int n = 0;
        for (var chunk : chunks) n += chunk.length;
        var result = ByteBuffer.allocate(n);
        for (var chunk : chunks) result.put(chunk);
        return result.array();
    }

    /// Adds or replaces one table.
    TestFontBuilder put(TableTag tag, byte[] data) {
        tables.put(tag.toAscii(), data);
        return this;
    }

    /// Returns mutable bytes for targeted corruption.
    byte[] table(TableTag tag) {
        return tables.get(tag.toAscii());
    }

    /// Builds common metrics with compressed trailing bearings.
    private static byte[] header(int ascent, int descent) {
        return ByteBuffer.allocate(36).putInt(0x10000).put(words(ascent, descent, 20, 1000))
                .putShort(34, (short) 2).array();
    }

    /// Creates a default font with 12 glyphs.
    TestFontBuilder() {
        put(HHEA, header(800, -200));
        put(VHEA, header(500, -500));
        put(HEAD, ByteBuffer.allocate(54).putInt(0x10000).putInt(0x10000).putInt(0)
                .putInt(0x5f0f3cf5).put(words(0, 1000)).position(36)
                .put(words(-100, -200, 900, 800, 0, 8, 2, 0, 0)).array());
        put(OS2, ByteBuffer.allocate(96).put(words(4, 600, 600, 5, 4)).position(26)
                .put(words(40, 300)).position(62).put(words(513, 65, 65535, 800, -200, 20, 800, 200))
                .position(86).put(words(480, 680, 0, 32, 2)).array());
        put(POST, ByteBuffer.allocate(32).putInt(0x30000).position(8).put(words(-80, 50)).putInt(1).array());
        put(NAME, names());
        put(CMAP, characterMap());
        put(KERN, words(0, 1, 0, 26, 1, 2, 12, 1, 0, 1, 2, -45, 2, 3, 30));
        glyphs(false, new byte[0], rectangle(), composite(3, 1, 300, 100),
                simple(1, 0, 0, 1), simple(0, 0, 0, 1), simple(0, 0, 0, 0),
                composite(11, 1, 20, 30, 8192), composite(67, 1, 0, 0, 8192, 4096),
                composite(131, 1, 0, 0, 0, 16384, -16384, 0),
                composite(35, 1, 0, 0, 1, 1, 2, 0), composite(3, 2, 10, 20),
                composite(2, 1, 0xfb0a));
        put(GDEF, LayoutFixtures.gdef());
        put(GSUB, LayoutFixtures.gsub());
        put(GPOS, LayoutFixtures.gpos());
    }

    /// Four on-curve points with compact flags, short deltas and signed long deltas.
    static byte[] rectangle() {
        return cat(words(1, 0, 0, 200, 400, 3, 0), bytes(49, 51, 17, 35, 200, 200), words(400));
    }

    /// Four explicit points forming the same control box with arbitrary curve flags.
    static byte[] simple(int a, int b, int c, int d) {
        return cat(words(1, 0, 0, 200, 400, 3, 0), bytes(a, b, c, d),
                words(0, 200, 0, -200, 0, 0, 400, 0));
    }

    /// Encodes one or more component records.
    static byte[] composite(int... parts) {
        return cat(words(-1, -400, -200, 900, 800), words(parts));
    }

    /// Replaces outlines and regenerates associated tables.
    TestFontBuilder glyphs(boolean wide, byte[]... glyphs) {
        int n = glyphs.length;
        var loca = ByteBuffer.allocate((n + 1) * (wide ? 4 : 2));
        int size = 0;
        for (var glyph : glyphs) size += (glyph.length + 1) & ~1;
        var glyf = ByteBuffer.allocate(size);
        for (int i = 0; i <= n; i++) {
            if (wide) loca.putInt(glyf.position());
            else loca.putShort((short) (glyf.position() / 2));
            if (i < n) {
                glyf.put(glyphs[i]);
                if (glyf.position() % 2 != 0) glyf.put((byte) 0);
            }
        }
        table(HEAD)[51] = (byte) (wide ? 1 : 0);
        put(MAXP, cat(ints(0x10000), words(n, 4, 1, 8, 2, 1, 0, 0, 0, 0, 0, 0, 2, 2)));
        put(HMTX, cat(words(500, 0, 600, 12, -7), new byte[2 * Math.max(0, n - 3)]));
        put(VMTX, cat(words(900, 0, 1000, 40, -3), new byte[2 * Math.max(0, n - 3)]));
        put(LOCA, loca.array());
        return put(GLYF, glyf.array());
    }

    /// Windows Unicode takes precedence over Unicode platform and non-English records.
    private static byte[] names() {
        String[] labels = {"Unicode", "Other", "Family", "Legacy", "Regular", "Full Name", "Family-Regular", "Book"};
        int[] ids = {16, 16, 16, 1, 2, 4, 6, 17};
        int base = 6 + labels.length * 12;
        var b = ByteBuffer.allocate(512).put(words(0, labels.length, base));
        int pos = 0;
        for (int i = 0; i < labels.length; i++) {
            var text = labels[i].getBytes(StandardCharsets.UTF_16BE);
            b.put(words(i == 0 ? 0 : 3, i == 0 ? 4 : 1, i < 2 ? 0x411 : 0x409, ids[i], text.length, pos));
            b.put(base + pos, text);
            pos += text.length;
        }
        return Arrays.copyOf(b.array(), base + pos);
    }

    /// Creates BMP delta and array segments, supplementary groups and a UVS directory.
    private static byte[] characterMap() {
        var bmp = words(4, 44, 0, 6, 4, 1, 2, 65, 67, 65535, 0, 65, 66, 65535, -64, 1, 1,
                0, 4, 0, 1, 0);
        var full = cat(words(12, 0), ints(40, 0, 2, 0x1f600, 0x1f600, 3, 0x20000, 0x20000, 4));
        var uvs = cat(words(14), ints(38, 1), bytes(0, 254, 15), ints(21, 29),
                ints(1), bytes(0, 0, 66, 0), ints(1), bytes(0, 0, 65), words(5));
        return cat(words(0, 3, 0, 5), ints(112), words(3, 1), ints(28), words(3, 10), ints(72), bmp, full, uvs);
    }

    /// Bytes occupied by a directory and its aligned payloads.
    private int size() {
        int size = 12 + tables.size() * 16;
        for (var table : tables.values()) size += (table.length + 3) & ~3;
        return size;
    }

    /// Sum of padded big-endian words.
    private static int checksum(ByteBuffer b, int start, int end) {
        int sum = 0;
        for (int p = start; p < end; p += 4) sum += b.getInt(p);
        return sum;
    }

    /// Emits absolute record offsets, including in collection faces.
    private void write(ByteBuffer b, boolean standalone) {
        int n = tables.size(), power = Integer.highestOneBit(n);
        int pos = b.position() + 12 + n * 16, head = 0;
        b.putInt(version).put(words(n, power * 16, Integer.numberOfTrailingZeros(power), (n - power) * 16));
        for (var entry : tables.entrySet()) {
            int tag = TableTag.of(entry.getKey()).value();
            byte[] payload = entry.getValue();
            if (tag == HEAD.value()) head = pos;
            b.put(pos, payload);
            b.putInt(tag).putInt(checksum(b, pos, pos + payload.length)).putInt(pos).putInt(payload.length);
            pos += (payload.length + 3) & ~3;
        }
        b.position(pos);
        if (standalone && head != 0) b.putInt(head + 8, 0xb1b0afba - checksum(b, 0, pos));
    }

    /// Returns fresh standalone storage.
    MemorySegment build() {
        var b = ByteBuffer.allocate(size());
        write(b, true);
        return MemorySegment.ofArray(b.array());
    }

    /// Assembles a TTC with a null optional signature for version 2.
    static MemorySegment collection(boolean v2, TestFontBuilder... faces) {
        int start = 12 + 4 * faces.length + (v2 ? 12 : 0);
        int size = start;
        for (var face : faces) size += face.size();
        var b = ByteBuffer.allocate(size).putInt(0x74746366).putInt(v2 ? 0x20000 : 0x10000)
                .putInt(faces.length).position(start);
        for (int i = 0; i < faces.length; i++) {
            b.putInt(12 + 4 * i, b.position());
            faces[i].write(b, false);
        }
        return MemorySegment.ofArray(b.array());
    }
}
