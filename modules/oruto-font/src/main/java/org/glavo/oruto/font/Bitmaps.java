package org.glavo.oruto.font;

import static org.glavo.oruto.font.internal.Bytes.*;
import org.glavo.oruto.font.color.*;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Strike lookup using borrowed offsets and payload slices.
@NotNullByDefault
final class Bitmaps {
    /// No instances.
    private Bitmaps() { }

    /// Reports whether any CBDT or sbix strike contains the requested glyph without allocating a GlyphBitmap.
    static boolean hasGlyph(FontFace face, int id) {
        @Nullable MemorySegment loc = face.cblc, data = face.cbdt;
        if (loc != null && data != null) {
            long count = u32(loc, 4);
            range(loc, 8, 48 * count);
            for (long i = 0; i < count; i++) {
                long p = 8 + 48 * i;
                if (id < u16(loc, p + 40) || id > u16(loc, p + 42)) continue;
                if (hasCbdt(loc, data, p, id)) return true;
            }
        }
        @Nullable MemorySegment sbix = face.sbix;
        if (sbix != null) {
            long count = u32(sbix, 4);
            range(sbix, 8, count * 4);
            for (long i = 0; i < count; i++) {
                long p = u32(sbix, 8 + 4 * i);
                if (u16(sbix, p) > 0 && hasApple(sbix, p, id, face.glyphCount())) return true;
            }
        }
        return false;
    }

    /// Prefer the smallest sufficiently large strike, otherwise the largest available.
    static @Nullable GlyphBitmap find(FontFace face, int id, float size) {
        @Nullable GlyphBitmap best = null;
        @Nullable MemorySegment loc = face.cblc, data = face.cbdt;
        if (loc != null && data != null) {
            long count = u32(loc, 4);
            range(loc, 8, 48 * count);
            for (long i = 0; i < count; i++) {
                long p = 8 + 48*i;
                int ppem = u8(loc, p+45);
                if (id < u16(loc, p+40) || id > u16(loc, p+42) || !better(best, ppem, size)) continue;
                @Nullable GlyphBitmap candidate = cbdt(loc, data, p, id, ppem);
                if (candidate != null) best = candidate;
            }
        }
        @Nullable MemorySegment sbix = face.sbix;
        if (sbix != null) {
            long count = u32(sbix, 4);
            range(sbix, 8, count * 4);
            for (long i = 0; i < count; i++) {
                long p = u32(sbix, 8 + 4*i);
                int ppem = u16(sbix, p);
                require(ppem > 0);
                if (best != null) {
                    float distance = Math.abs(size-ppem), previous = Math.abs(size-best.ppem());
                    if (distance > previous || distance == previous && ppem <= best.ppem()) continue;
                }
                @Nullable GlyphBitmap candidate = apple(sbix, p, id, ppem, face.glyphCount());
                if (candidate != null) best = candidate;
            }
        }
        return best;
    }

    /// Orders strikes without treating a missing glyph as a match.
    private static boolean better(@Nullable GlyphBitmap best, int ppem, float size) {
        require(ppem > 0);
        if (best == null) return true;
        return best.ppem() < size ? ppem > best.ppem() : ppem >= size && ppem < best.ppem();
    }

    /// Checks whether a CBDT strike has a valid bitmap payload for the glyph without allocating.
    private static boolean hasCbdt(MemorySegment t, MemorySegment data, long strike, int id) {
        long base = u32(t, strike), n = u32(t, strike + 8);
        range(t, base, n * 8);
        for (long i = 0; i < n; i++) {
            long entry = base + 8 * i;
            int first = u16(t, entry);
            if (id < first || id > u16(t, entry + 2)) continue;
            long p = base + u32(t, entry + 4);
            int index = u16(t, p), format = u16(t, p + 2), k = id - first;
            long start, end;
            if (index == 1) {
                start = u32(t, p + 8 + 4 * k);
                end = u32(t, p + 12 + 4 * k);
            } else if (index == 2) {
                long length = u32(t, p + 8);
                start = k * length;
                end = start + length;
            } else if (index == 3) {
                start = u16(t, p + 8 + 2 * k);
                end = u16(t, p + 10 + 2 * k);
            } else continue;
            if (start == end || format < 17 || format > 19) continue;
            long offset = format == 17 ? 5 : format == 18 ? 8 : 0;
            long recordStart = u32(t, p + 4) + start;
            range(data, recordStart, end - start);
            range(data, recordStart + offset + 4, u32(data, recordStart + offset));
            return true;
        }
        return false;
    }

    /// Resolves variable or fixed lengths and inline or shared metrics.
    private static @Nullable GlyphBitmap cbdt(MemorySegment t, MemorySegment data, long strike, int id, int ppem) {
        long base = u32(t, strike), n = u32(t, strike+8);
        range(t, base, n * 8);
        for (long i = 0; i < n; i++) {
            long entry = base + 8*i;
            int first = u16(t, entry);
            if (id < first || id > u16(t, entry+2)) continue;
            long p = base + u32(t, entry+4);
            int index = u16(t, p), format = u16(t, p+2), k = id - first;
            long start, end;
            if (index == 1) {
                start = u32(t, p+8+4*k);
                end = u32(t, p+12+4*k);
            } else if (index == 2) {
                long length = u32(t, p+8);
                start = k * length;
                end = start + length;
            } else if (index == 3) {
                start = u16(t, p+8+2*k);
                end = u16(t, p+10+2*k);
            } else continue;
            if (start == end || format < 17 || format > 19) continue;
            var record = slice(data, u32(t, p+4) + start, end-start);
            require(format != 19 || index == 2);
            var metrics = format == 19 ? slice(t, p+12, 8) : record;
            int offset = format == 17 ? 5 : format == 18 ? 8 : 0;
            return new GlyphBitmap(id, ppem, u8(metrics, 1), u8(metrics, 0), (byte) u8(metrics, 2),
                    (byte) u8(metrics, 3), GlyphBitmapFormat.PNG,
                    slice(record, offset+4, u32(record, offset)));
        }
        return null;
    }

    /// Checks whether an sbix strike contains a PNG record (or one-hop dupe to one) without allocating.
    private static boolean hasApple(MemorySegment t, long p, int id, int count) {
        int glyph = id;
        for (int depth = 0; depth <= 1; depth++) {
            long start = u32(t, p + 4 + glyph * 4), end = u32(t, p + 8 + glyph * 4);
            if (start == end) return false;
            long record = p + start;
            range(t, record, end - start);
            int type = word(t, record + 4);
            if (type == 0x64757065) {
                glyph = index(u16(t, record + 8), count);
                require(glyph != id && depth == 0);
            } else {
                return type == 0x706e6720;
            }
        }
        return false;
    }

    /// Resolves at most one duplicate reference, retaining the original placement.
    private static @Nullable GlyphBitmap apple(MemorySegment t, long p, int id, int ppem, int count) {
        int x = 0, y = 0, glyph = id;
        for (int depth = 0; depth <= 1; depth++) {
            long start = u32(t, p+4+glyph*4), end = u32(t, p+8+glyph*4);
            if (start == end) return null;
            var record = slice(t, p+start, end-start);
            if (depth == 0) {
                x = s16(record, 0);
                y = s16(record, 2);
            }
            int type = word(record, 4);
            if (type == 0x64757065) {
                glyph = index(u16(record, 8), count);
                require(glyph != id && depth == 0);
            } else if (type == 0x706e6720) {
                var png = record.asSlice(8);
                int w = word(png, 16), h = word(png, 20);
                require(w > 0 && h > 0);
                return new GlyphBitmap(id, ppem, w, h, x, y, GlyphBitmapFormat.PNG, png);
            } else return null;
        }
        return null;
    }
}
