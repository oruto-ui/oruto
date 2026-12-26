package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.VariationCoordinates;
import java.lang.foreign.MemorySegment;
import java.util.*;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Checked, allocation-free access to OpenType item variation stores.
@NotNullByDefault
final class VariationStore {
    /// Static binary accessors only.
    private VariationStore() {}

    /// Contribution from one axis of a multi-axis support region.
    static float support(int value, int lo, int peak, int hi) {
        if (peak == 0 || lo > peak || peak > hi || lo < 0 && hi > 0 || value == peak) return 1;
        if (value <= lo || value >= hi) return 0;
        return value < peak ? (float)(value - lo) / (peak - lo) : (float)(hi - value) / (hi - peak);
    }

    /// Resolves a region index through the selected item's region list.
    static float scalar(MemorySegment data, long store, long item, int column, VariationCoordinates coords) {
        long regions = store + u32(data, store + 2);
        int axes = u16(data, regions);
        require(axes >= coords.axisCount());
        int region = index(u16(data, item + 6 + 2L * column), u16(data, regions + 2));
        long p = regions + 4 + region * 6L * axes;
        float weight = 1;
        for (int i = 0; i < axes; i++, p += 6) {
            weight *= support(coords.coordF2Dot14(i), s16(data,p), s16(data,p+2), s16(data,p+4));
        }
        return weight;
    }

    /// Resolves a packed map entry or the implicit (0,glyph) mapping.
    static int metric(MemorySegment data, int glyph, boolean bearing, VariationCoordinates coords) {
        require(word(data,0) == 0x10000);
        long map = u32(data, bearing ? 12 : 8);
        return mappedDelta(data, u32(data, 4), map, glyph, coords);
    }

    /// Resolves a delta-set index, using the implicit mapping when no map exists.
    static int mappedDelta(MemorySegment data, long store, long map, long glyph, VariationCoordinates coords) {
        int outer = (int) (glyph >>> 16), inner = (int) glyph & 65535;
        if (map != 0) {
            int format = u8(data,map), flags = u8(data,map+1);
            require(format <= 1 && flags < 64);
            int bytes = 1 + (flags >> 4), bits = 1 + (flags & 15);
            long count = format == 0 ? u16(data,map+2) : u32(data,map+2);
            require(count > 0 && bits <= 8 * bytes);
            long p = map + (format == 0 ? 4 : 6);
            range(data,p,count*bytes);
            p += Math.min(glyph,count-1)*bytes;
            int packed = 0;
            for (int i = 0; i < bytes; i++) packed = packed << 8 | u8(data,p+i);
            outer = packed >>> bits;
            inner = packed & ((1 << bits)-1);
        }
        return delta(data, store, outer, inner, coords);
    }

    /// Accumulates one mixed-width row before rounding to font units.
    static int delta(MemorySegment data, long store, int outer, int inner, VariationCoordinates coords) {
        if (outer == 65535 && inner == 65535) return 0;
        require(store > 0);
        require(u16(data,store) == 1);
        // A missing delta set leaves the base design value unchanged.
        if (outer < 0 || outer >= u16(data, store + 6)) return 0;
        long off = u32(data,store+8+4L*outer);
        if (off == 0) return 0;
        long item = store + off;
        if (inner < 0 || inner >= u16(data, item)) return 0;
        int flags = u16(data,item+2), count = u16(data,item+4);
        int wide = flags & 32767, unit = (flags & 32768) == 0 ? 1 : 2;
        require(wide <= count);
        long p = item + 6 + 2L*count + (long)inner*(wide+count)*unit;
        float result = 0;
        for (int i = 0; i < count; i++) {
            int width = i < wide ? 2*unit : unit;
            int value = width == 4 ? word(data,p) : width == 2 ? s16(data,p) : (byte)u8(data,p);
            result += value * scalar(data,store,item,i,coords);
            p += width;
        }
        return Math.round(result);
    }

    /// Updates the design metrics once per instance.
    static FontMetrics metrics(MemorySegment data, FontMetrics m, VariationCoordinates coords) {
        int stride = u16(data,6), count = u16(data,8), store = u16(data,10);
        require(word(data,0) == 0x10000 && stride >= 8);
        range(data,12,(long)count*stride);
        if (store == 0) return m;
        int ascent=m.ascent(), descent=m.descent(), gap=m.lineGap(), cap=m.capHeight(), x=m.xHeight();
        int underline=m.underlinePosition(), thickness=m.underlineThickness();
        int strike=m.strikeoutPosition(), size=m.strikeoutSize();
        for (long p=12, i=0; i<count; i++, p+=stride) {
            int d = delta(data,store,u16(data,p+4),u16(data,p+6),coords);
            switch (word(data,p)) {
                case 0x68617363 -> ascent += d; // hasc
                case 0x68647363 -> descent += d; // hdsc
                case 0x686c6770 -> gap += d; // hlgp
                case 0x63706874 -> cap += d; // cpht
                case 0x78686774 -> x += d; // xhgt
                case 0x756e646f -> underline += d; // undo
                case 0x756e6473 -> thickness += d; // unds
                case 0x7374726f -> strike += d; // stro
                case 0x73747273 -> size += d; // strs
            }
        }
        return new FontMetrics(m.unitsPerEm(),ascent,descent,gap,cap,x,underline,thickness,strike,size,m.boundingBox());
    }
}
