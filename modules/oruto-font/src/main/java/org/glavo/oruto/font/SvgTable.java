package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import java.io.*;
import java.lang.foreign.*;
import java.util.zip.GZIPInputStream;
import org.glavo.oruto.font.color.SvgGlyphDocument;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Validated, sorted SVG document ranges with lazy bounded decompression.
@NotNullByDefault
final class SvgTable {
    /// Maximum encoded or decoded document size.
    private static final int LIMIT = 16 * 1024 * 1024;
    /// Borrowed document list, including its relative payloads.
    private final MemorySegment list;
    /// Number of non-overlapping glyph ranges.
    private final int count;
    /// The last document is commonly shared by consecutive glyphs.
    private volatile @Nullable SvgGlyphDocument recent;

    /// Validates all directory offsets before admitting lookups.
    SvgTable(MemorySegment data, int glyphs) {
        long p = u32(data, 2);
        require(u16(data, 0) == 0 && u32(data, 6) == 0 && p >= 10);
        list = slice(data, p, data.byteSize() - p);
        count = u16(list, 0);
        int header = 2 + 12 * count, previous = -1;
        range(list, 0, header);
        for (int i = 2; i < header; i += 12) {
            int first = u16(list, i), last = u16(list, i + 2);
            long start = u32(list, i + 4), size = u32(list, i + 8);
            require(first > previous && first <= last && last < glyphs && start >= header && size > 0 && size <= LIMIT);
            range(list, start, size);
            previous = last;
        }
    }

    /// Locates the record containing a glyph or returns -1.
    private int record(int glyph) {
        int lo = 0, hi = count;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1, p = 2 + mid * 12;
            if (glyph < u16(list, p)) hi = mid;
            else if (glyph > u16(list, p + 2)) lo = mid + 1;
            else return p;
        }
        return -1;
    }

    /// Checks membership without touching document contents.
    boolean hasGlyph(int glyph) { return record(glyph) >= 0; }

    /// Inflates at most one byte beyond the limit to distinguish an exact fit.
    @Nullable SvgGlyphDocument find(int glyph) {
        @Nullable var last = recent;
        if (last != null && glyph >= last.startGlyphId() && glyph <= last.endGlyphId()) return last;
        int p = record(glyph);
        if (p < 0) return null;
        byte[] bytes = slice(list, u32(list, p + 4), u32(list, p + 8)).toArray(ValueLayout.JAVA_BYTE);
        if (bytes.length >= 2 && bytes[0] == 31 && bytes[1] == (byte) 139) {
            try (var gzip = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                bytes = gzip.readNBytes(LIMIT + 1);
                require(bytes.length <= LIMIT);
            } catch (IOException ex) {
                throw new CorruptFontException("Invalid compressed SVG glyph document");
            }
        }
        return recent = new SvgGlyphDocument(u16(list, p), u16(list, p + 2), bytes);
    }
}
