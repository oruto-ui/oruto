package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.internal.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.util.*;
import static org.glavo.oruto.font.internal.Bytes.*;
import static org.glavo.oruto.font.TableTag.*;

/// Produces a static embedding font for already selected glyphs. CFF retains original glyph slots.
@NotNullByDefault
@SuppressWarnings("exports")
public final class FontSubsetter {
    private FontSubsetter() {}

    /// Retains the default cmap mapping for each requested Unicode scalar.
    public static SubsetResult subsetCodepoints(FontFace face, Collection<Integer> codepoints, SubsetOptions options) {
        var requested = new HashMap<Integer, Integer>();
        for (int cp : codepoints) {
            int glyph = face.glyphId(cp);
            if (glyph != 0) requested.put(cp, glyph);
        }
        return subsetGlyphIds(face, requested.values(), requested, options);
    }

    /// Includes cmap targets, .notdef and all reachable composite components.
    public static SubsetResult subsetGlyphIds(FontFace face, Collection<Integer> glyphIds,
            Map<Integer, Integer> codepointToGlyph, SubsetOptions options) {
        var license = face.embeddingLicense();
        if (!license.isSubsettingAllowed() || license.isBitmapOnly()
                || license.isRestrictedLicense() && !options.allowRestrictedLicenseForPreview())
            throw new UnsupportedFontException("Embedding restrictions prohibit this subset");
        boolean tt = face.hasTrueTypeOutlines();
        if (!tt && !face.hasTable(CFF) || !face.variations().isDefault())
            throw new UnsupportedFontException("Expected default TrueType or CFF outlines");
        int n = face.glyphCount();
        var keep = new int[n];
        var chosen = new TreeSet<Integer>();
        chosen.add(0);
        chosen.addAll(glyphIds);
        chosen.addAll(codepointToGlyph.values());
        for (int id : chosen) {
            if (id < 0 || id >= n) throw new IllegalArgumentException("Invalid glyph ID: " + id);
        }
        var tables = new LinkedHashMap<Integer, byte[]>();
        var head = copy(face, tables, HEAD);
        var hhea = copy(face, tables, HHEA);
        var maxp = copy(face, tables, MAXP);
        ByteBuffer glyf = ByteBuffer.allocate(0);
        int[] offsets = new int[0];
        if (tt) {
            glyf = buffer(face, GLYF);
            offsets = GlyphData.locations(buffer(face, LOCA), head.getShort(50), n, glyf.remaining());
            for (int id : chosen) GlyphData.include(glyf, offsets, keep, id, 0);
            for (String tag : List.of("cvt ", "fpgm", "prep", "gasp"))
                if (face.hasTable(TableTag.of(tag))) copy(face, tables, TableTag.of(tag));
        } else {
            for (int id : chosen) keep[index(id, n)] = 1;
            tables.put(CFF.value(), new Cff().subset(bytes(face, CFF), keep));
        }
        var map = new LinkedHashMap<Integer, Integer>();
        for (int i = 0; i < n; i++) if (keep[i] != 0)
            map.put(i, !tt || options.retainGlyphIds() ? i : map.size());
        int count = tt ? map.lastEntry().getValue() + 1 : n;
        if (tt) outlines(glyf, offsets, map, count, tables, head);
        maxp.putShort(4, (short)count);
        hhea.putShort(34, (short)count);
        var metrics = ByteBuffer.allocate(count * 4);
        var codes = new TreeMap<Integer, Integer>();
        map.forEach((old, id) -> metrics.putShort(4 * id, (short)face.horizontalAdvance(old))
                .putShort(4 * id + 2, (short)face.leftSideBearing(old)));
        tables.put(HMTX.value(), metrics.array());
        codepointToGlyph.forEach((cp, id) -> {
            if (!Character.isValidCodePoint(cp) || (cp >= 0xd800 && cp <= 0xdfff)) {
                throw new IllegalArgumentException("Invalid Unicode scalar value: " + cp);
            }
            codes.put(cp, map.get(id));
        });
        tables.put(CMAP.value(), cmap(codes));
        if (face.hasTable(OS2)) {
            var os = copy(face, tables, OS2);
            if (os.capacity() >= 68) {
                os.putShort(64, (short)(codes.isEmpty() ? 0 : Math.min(65535, codes.firstKey())));
                os.putShort(66, (short)(codes.isEmpty() ? 0 : Math.min(65535, codes.lastKey())));
            }
        }
        var post = ByteBuffer.allocate(32);
        if (face.hasTable(POST)) {
            var original = buffer(face, POST);
            post.put(original.limit(Math.min(32, original.remaining())));
        }
        tables.put(POST.value(), post.putInt(0, 0x30000).array());
        if (options.retainNameTable() && face.hasTable(NAME)) tables.put(NAME.value(), names(face));
        if (options.retainKerning() && face.hasTable(KERN)) kern(face, tables, map);
        var output = new Sfnt.Face(tt ? 0x10000 : 0x4f54544f, tables);
        return new SubsetResult(Sfnt.write(0, List.of(output)), map, count);
    }

    private static MemorySegment data(FontFace face, TableTag tag) {
        var data = Objects.requireNonNull(face.tableData(tag));
        require(data.byteSize() <= Sfnt.LIMIT);
        return data;
    }

    private static ByteBuffer buffer(FontFace face, TableTag tag) { return data(face, tag).asByteBuffer(); }
    private static byte[] bytes(FontFace face, TableTag tag) { return data(face, tag).toArray(ValueLayout.JAVA_BYTE); }

    private static ByteBuffer copy(FontFace face, Map<Integer, byte[]> tables, TableTag tag) {
        byte[] table = bytes(face, tag);
        tables.put(tag.value(), table);
        return ByteBuffer.wrap(table);
    }

    /// Rewrites component references in the output copy, leaving the source mapping untouched.
    private static void outlines(ByteBuffer source, int[] offsets, Map<Integer, Integer> map, int count,
                                 Map<Integer, byte[]> tables, ByteBuffer head) {
        int[] positions = new int[count + 1];
        int size = 0;
        for (var item : map.entrySet()) {
            int id = item.getKey(), length = offsets[id + 1] - offsets[id];
            positions[item.getValue() + 1] = (length + 1) & ~1;
            size += (length + 1) & ~1;
        }
        for (int i = 1; i <= count; i++) positions[i] += positions[i - 1];
        var output = ByteBuffer.allocate(size);
        map.forEach((old, id) -> {
            int length = offsets[old + 1] - offsets[old];
            var glyph = output.slice(positions[id], length);
            glyph.put(source.slice(offsets[old], length)).flip();
            GlyphData.visit(glyph, map::get, true);
        });
        boolean wide = size > 131070;
        var loca = ByteBuffer.allocate(positions.length * (wide ? 4 : 2));
        for (int pos : positions) {
            if (wide) loca.putInt(pos);
            else loca.putShort((short)(pos / 2));
        }
        head.putShort(50, (short)(wide ? 1 : 0));
        tables.put(GLYF.value(), output.array());
        tables.put(LOCA.value(), loca.array());
    }

    private static void search(ByteBuffer b, int count, int step) {
        int p = Integer.highestOneBit(count);
        b.putShort((short)(p * step)).putShort((short)Integer.numberOfTrailingZeros(p))
                .putShort((short)((count - p) * step));
    }

    /// Format 4 delta segments and optional full Unicode format 12 groups.
    private static byte[] cmap(TreeMap<Integer, Integer> codes) {
        var runs = new ArrayList<int[]>();
        for (var item : codes.entrySet()) {
            int cp = item.getKey(), gid = item.getValue();
            if (!runs.isEmpty()) {
                var last = runs.getLast();
                if (cp == last[1] + 1 && gid == last[2] + cp - last[0] && cp != 65535) {
                    last[1]++;
                    continue;
                }
            }
            runs.add(new int[]{cp, cp, gid});
        }
        int bmp = 0;
        while (bmp < runs.size() && runs.get(bmp)[1] < 65535) bmp++;
        if (bmp > 8188) bmp = 0;
        boolean full = bmp < runs.size();
        int n = bmp + 1, length = 16 + n * 8, start = full ? 20 : 12;
        var b = ByteBuffer.allocate(start + length + (full ? 16 + 12 * runs.size() : 0));
        b.putInt(full ? 2 : 1).putInt(0x30001).putInt(start);
        if (full) b.putInt(0x3000a).putInt(start + length);
        b.putShort((short)4).putShort((short)length).putShort((short)0).putShort((short)(n * 2));
        search(b, n, 2);
        for (int i = 0; i < n; i++) {
            int[] r = i == bmp ? new int[]{65535, 65535, 0} : runs.get(i);
            int pos = start + 14 + i * 2;
            b.putShort(pos, (short)r[1]).putShort(pos + 2 + 2 * n, (short)r[0])
                    .putShort(pos + 2 + 4 * n, (short)(r[2] - r[0]));
        }
        if (full) {
            b.position(start + length).putInt(12 << 16).putInt(16 + 12 * runs.size()).putInt(0).putInt(runs.size());
            for (var r : runs) b.putInt(r[0]).putInt(r[1]).putInt(r[2]);
        }
        return b.array();
    }

    /// Keeps essential multilingual names and license records.
    private static byte[] names(FontFace face) {
        var data = data(face, NAME);
        int count = u16(data, 2), base = u16(data, 4);
        var records = new ArrayList<Integer>();
        var strings = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < count; i++) {
            int p = 6 + 12 * i, id = u16(data, p + 6);
            if (id <= 6 || id == 13 || id == 14 || id == 16 || id == 17) {
                if (u16(data, p + 4) >= 0x8000) continue;
                records.add(p);
            }
        }
        int start = 6 + records.size() * 12;
        require(start <= 65535);
        var output = ByteBuffer.allocate(start).putShort((short)0)
                .putShort((short)records.size()).putShort((short)start);
        for (int p : records) {
            int length = u16(data, p + 8);
            if (strings.size() + length > 65535) return bytes(face, NAME);
            output.put(data.asSlice(p, 10).asByteBuffer()).putShort((short)strings.size());
            strings.writeBytes(slice(data, base + u16(data, p + 10), length).toArray(ValueLayout.JAVA_BYTE));
        }
        return ByteBuffer.allocate(start + strings.size()).put(output.array()).put(strings.toByteArray()).array();
    }

    /// Retains horizontal format-zero pairs in sorted remapped order.
    private static void kern(FontFace face, Map<Integer, byte[]> tables, Map<Integer, Integer> map) {
        var data = data(face, KERN);
        if (u16(data, 0) != 0) return;
        var out = ByteBuffer.allocate((int)data.byteSize()).position(4);
        int p = 4, count = 0;
        for (int i = 0; i < u16(data, 2); i++) {
            int length = u16(data, p + 2), flags = u16(data, p + 4);
            require(length >= 6);
            range(data, p, length);
            if ((flags & 0xfff7) == 1) {
                int pairs = u16(data, p + 6), start = out.position();
                require(14 + pairs * 6 <= length);
                out.position(start + 14);
                for (int j = 0; j < pairs; j++) {
                    int at = p + 14 + j * 6;
                    var left = map.get(u16(data, at));
                    var right = map.get(u16(data, at + 2));
                    if (left != null && right != null)
                        out.putShort(left.shortValue()).putShort(right.shortValue()).putShort((short)s16(data, at + 4));
                }
                int size = out.position() - start;
                out.position(start);
                if (size > 14) {
                    int kept = (size - 14) / 6;
                    out.putShort((short)0).putShort((short)size).putShort((short)flags).putShort((short)kept);
                    search(out, kept, 6);
                    out.position(start + size);
                    count++;
                }
            }
            p += length;
        }
        if (count != 0) tables.put(KERN.value(), Arrays.copyOf(out.putShort(2, (short)count).array(), out.position()));
    }
}
