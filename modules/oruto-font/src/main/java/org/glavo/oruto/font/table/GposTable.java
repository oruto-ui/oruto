package org.glavo.oruto.font.table;

import org.glavo.oruto.font.FontFace;
import org.jetbrains.annotations.Nullable;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.font.internal.Bytes.*;
import static org.glavo.oruto.font.table.OpenTypeLayout.*;

/// Read-only GPOS queries over caller-owned, stable storage.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GposTable {
    /// Optional coordinates for VariationIndex device records.
    private final @Nullable FontFace face;

    /// Reads the variation contribution of a device offset.
    private int device(int parent, long field) {
        int d = u16(data, field);
        if (d == 0 || face == null) return 0;
        int p = offset(data, parent, d);
        return u16(data, p + 4L) == 0x8000 ? face.gdefVariationDelta(u16(data, p), u16(data, p + 2L)) : 0;
    }

    /// Reads an anchor including any variable placement.
    private long position(int p) {
        long a = anchor(data, p);
        if (u16(data, p) != 3) return a;
        return (long) ((int) (a >> 32) + device(p, p + 6L)) << 32
                | Integer.toUnsignedLong((int) a + device(p, p + 8L));
    }

    /// Connects the current exit to the following entry.
    public boolean cursive(int p, int first, int second, MarkBaseSink sink) {
        require(u16(data, p) == 1);
        int coverage = ref(data, p, p + 2L);
        int a = coverageIndex(data, coverage, first), b = coverageIndex(data, coverage, second);
        if (a < 0 || b < 0) return false;
        int count = u16(data, p + 4L);
        int exit = u16(data, p + 8L + 4L * index(a, count));
        int entry = u16(data, p + 6L + 4L * index(b, count));
        if (exit == 0 || entry == 0) return false;
        long x = position(offset(data, p, exit)), y = position(offset(data, p, entry));
        sink.accept((int) (x >> 32), (int) x, (int) (y >> 32), (int) y);
        return true;
    }

    /// Table-relative address space.
    private final MemorySegment data;
    /// Shared layout directories.
    private final OpenTypeLayout layout;

    /// Borrows a complete GPOS table.
    public GposTable(MemorySegment table) {
        this(table, null);
    }

    /// Opens positioning data at the given variation instance.
    public GposTable(MemorySegment table, @Nullable FontFace face) {
        this.face = face;
        data = table.asReadOnly();
        layout = new OpenTypeLayout(data, 9);
    }

    /// Script, language, feature and lookup access.
    public OpenTypeLayout layout() {
        return layout;
    }

    /// Number of lookups.
    public int lookupCount() {
        return layout.lookupCount();
    }

    /// Effective lookup type after extension resolution.
    public int lookupType(int lookup) {
        return layout.lookupType(lookup);
    }

    /// Lookup flags.
    public int lookupFlag(int lookup) {
        return layout.lookupFlag(lookup);
    }

    /// Filtering set index or -1.
    public int markFilteringSet(int lookup) {
        return layout.markFilteringSet(lookup);
    }

    /// Number of subtables.
    public int subtableCount(int lookup) {
        return layout.subtableCount(lookup);
    }

    /// Table-relative offset after extension resolution.
    public int subtableOffset(int lookup, int ordinal) {
        return layout.subtableOffset(lookup, ordinal);
    }

    /// Receives an attachment pair in design units.
    @NotNullByDefault
    @FunctionalInterface
    public interface MarkBaseSink {
        /// Supplies base and mark coordinates before hinting.
        void accept(int baseX, int baseY, int markX, int markY);
    }

    /// Includes optional device offset fields in record strides.
    private static int width(int format) {
        require(format <= 255);
        return 2 * Integer.bitCount(format);
    }

    /// Device records are relative to the immediate parent, including PairSet for explicit pairs.
    private void validateValue(int parent, long p, int format) {
        int length = width(format);
        range(data, p, length);
        for (int i = 2 * Integer.bitCount(format & 15); i < length; i += 2) {
            int delta = u16(data, p + i);
            if (delta != 0) range(data, offset(data, parent, delta), 6);
        }
    }

    /// Accumulates signed design values, including VariationIndex adjustments.
    private void value(int parent, long p, int format, GlyphPositionAdjustment out) {
        int x = 0, y = 0, dx = 0, dy = 0;
        if ((format & 1) != 0) {
            x = s16(data, p);
            p += 2;
        }
        if ((format & 2) != 0) {
            y = s16(data, p);
            p += 2;
        }
        if ((format & 4) != 0) {
            dx = s16(data, p);
            p += 2;
        }
        if ((format & 8) != 0) { dy = s16(data, p); p += 2; }
        if ((format & 16) != 0) { x += device(parent, p); p += 2; }
        if ((format & 32) != 0) { y += device(parent, p); p += 2; }
        if ((format & 64) != 0) { dx += device(parent, p); p += 2; }
        if ((format & 128) != 0) dy += device(parent, p);
        out.add(x, y, dx, dy);
    }

    /// Adds SinglePos adjustments on a hit. Misses leave the accumulator unchanged.
    public boolean lookupSinglePos(int subtableOffset, int glyphId, GlyphPositionAdjustment out) {
        int p = subtableOffset, format = u16(data, p);
        require(format == 1 || format == 2);
        int i = coverageIndex(data, ref(data, p, p + 2L), glyphId);
        if (i < 0) return false;
        int fields = u16(data, p + 4L);
        long addr = p + 6L;
        if (format == 2) {
            int count = u16(data, p + 6L);
            index(i, count);
            range(data, p + 8L, count * width(fields));
            addr = p + 8L + i * width(fields);
        }
        validateValue(p, addr, fields);
        value(p, addr, fields, out);
        return true;
    }

    /// Searches a sorted PairSet and returns the first ValueRecord, or -1.
    private long pair(int pairs, int second, int stride) {
        int lo = 0, hi = u16(data, pairs);
        range(data, pairs + 2L, (long) hi * (stride + 2));
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            long entry = pairs + 2L + mid * (stride + 2);
            int glyph = u16(data, entry);
            if (glyph < second) lo = mid + 1;
            else if (glyph > second) hi = mid;
            else return entry + 2;
        }
        return -1;
    }

    /// Resolves a class pair, checking the full matrix with wide arithmetic.
    private long matrix(int p, int first, int second, int stride) {
        int rows = u16(data, p + 12L), cols = u16(data, p + 14L);
        range(data, p + 16L, (long) rows * cols * stride);
        int row = index(glyphClass(data, ref(data, p, p + 8L), first), rows);
        int col = index(glyphClass(data, ref(data, p, p + 10L), second), cols);
        return p + 16L + ((long) row * cols + col) * stride;
    }

    /// Adds both PairPos records, supporting explicit pairs and class matrices.
    public boolean lookupPairPos(int subtableOffset, int firstGlyph, int secondGlyph,
                                 GlyphPositionAdjustment first, GlyphPositionAdjustment second) {
        int p = subtableOffset, format = u16(data, p);
        require(format == 1 || format == 2);
        int i = coverageIndex(data, ref(data, p, p + 2L), firstGlyph);
        if (i < 0) return false;
        int a = u16(data, p + 4L), b = u16(data, p + 6L);
        int stride = width(a) + width(b);
        int parent = p;
        long addr;
        if (format == 1) {
            index(i, u16(data, p + 8L));
            parent = ref(data, p, p + 10L + 2L * i);
            addr = pair(parent, secondGlyph, stride);
            if (addr < 0) return false;
        } else {
            addr = matrix(p, firstGlyph, secondGlyph, stride);
        }
        validateValue(parent, addr, a);
        validateValue(parent, addr + width(a), b);
        value(parent, addr, a, first);
        value(parent, addr + width(a), b, second);
        return true;
    }

    /// Whether a PairPos subtable defines a non-empty value record for the second glyph.
    public boolean pairPosHasSecondValue(int subtableOffset) {
        return u16(data, subtableOffset + 6L) != 0;
    }

    /// Reports anchors of a covered mark and base sharing the mark class.
    public boolean lookupMarkBasePos(int subtableOffset, int baseGlyph, int markGlyph, MarkBaseSink sink) {
        return attachment(subtableOffset, baseGlyph, markGlyph, -1, sink);
    }

    /// Selects a component anchor or a base/mark anchor for a negative component.
    public boolean attachment(int subtableOffset, int baseGlyph, int markGlyph, int component, MarkBaseSink sink) {
        int p = subtableOffset;
        require(u16(data, p) == 1);
        int mark = coverageIndex(data, ref(data, p, p + 2L), markGlyph);
        int base = coverageIndex(data, ref(data, p, p + 4L), baseGlyph);
        if (mark < 0 || base < 0) return false;
        int classes = u16(data, p + 6L);
        int marks = ref(data, p, p + 8L), bases = ref(data, p, p + 10L);
        index(mark, u16(data, marks));
        int count = u16(data, bases);
        index(base, count);
        if (component >= 0) {
            bases = ref(data, bases, bases + 2L + 2L * base);
            count = u16(data, bases);
            if (count == 0) return false;
            base = Math.min(component, count - 1);
        }
        range(data, bases + 2L, 2L * count * classes);
        long record = marks + 2L + mark * 4;
        int cls = index(u16(data, record), classes);
        int delta = u16(data, bases + 2L + 2L * ((long) base * classes + cls));
        if (delta == 0) return false;
        int markDelta = u16(data, record + 2);
        if (markDelta == 0) return false;
        long a = position(offset(data, bases, delta));
        long b = position(offset(data, marks, markDelta));
        sink.accept((int)(a >> 32), (int)a, (int)(b >> 32), (int)b);
        return true;
    }
}
