package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.VariationCoordinates;
import java.lang.foreign.MemorySegment;
import java.util.*;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Axis metadata and borrowed variation tables shared by all instances of one face.
@NotNullByDefault
final class Variations {
    /// One immutable recent position per design. Never retains earlier animation steps.
    volatile @Nullable FontFace recent;
    /// Ordered axes.
    final @Unmodifiable List<VariationAxis> axes;
    /// Named user positions.
    final @Unmodifiable List<NamedInstance> instances;
    /// Optional metric stores and segment maps.
    final @Nullable MemorySegment horizontal, vertical, global, avar;
    /// Axis segment offsets.
    private final int @Unmodifiable [] maps;
    /// Optional TrueType tuple store.
    final @Nullable Gvar outlines;

    /// Reads and validates the axis directory and segment boundaries.
    Variations(FontFace face, MemorySegment data) {
        int offset = u16(data,4), count = u16(data,8), names = u16(data,12), stride = u16(data,14);
        require(word(data,0)==0x10000 && offset>=16 && count>0 && u16(data,10)==20);
        int bytes = 4+4*count;
        require(stride==bytes || stride==bytes+2);
        range(data,offset,20L*count+(long)names*stride);
        var axesList = new ArrayList<VariationAxis>();
        var tags = new HashSet<TableTag>();
        long p = offset;
        for (int i=0;i<count;i++,p+=20) {
            var tag = new TableTag(word(data,p));
            float min = word(data,p+4)/65536f, def = word(data,p+8)/65536f, max = word(data,p+12)/65536f;
            require(tags.add(tag) && min<=def && def<=max);
            axesList.add(new VariationAxis(tag,min,def,max,u16(data,p+16),u16(data,p+18)));
        }
        axes = List.copyOf(axesList);
        var named = new ArrayList<NamedInstance>();
        for (int i=0;i<names;i++,p+=stride) {
            float[] values = new float[count];
            for (int j=0;j<count;j++) values[j]=word(data,p+4+j*4)/65536f;
            int ps = stride==bytes ? 65535 : u16(data,p+bytes);
            named.add(new NamedInstance(u16(data,p),ps==65535 ? null : ps,values));
        }
        instances = List.copyOf(named);
        horizontal = face.tableData(TableTag.HVAR);
        vertical = face.tableData(TableTag.VVAR);
        global = face.tableData(TableTag.MVAR);
        avar = face.tableData(TableTag.AVAR);
        maps = new int[count];
        if (avar!=null) {
            require((u16(avar,0)==1 || u16(avar,0)==2) && u16(avar,6)==count);
            int cursor=8;
            for (int i=0;i<count;i++) {
                maps[i]=cursor;
                int pairs=u16(avar,cursor);
                cursor+=2;
                int last=-16385;
                for (int j=0;j<pairs;j++,cursor+=4) {
                    int from=s16(avar,cursor);
                    require(from>last && from<=16384 && Math.abs(s16(avar,cursor+2))<=16384);
                    last=from;
                }
            }
        }
        @Nullable var gvar = face.tableData(TableTag.GVAR);
        outlines = gvar==null ? null : new Gvar(gvar,count,face.glyphCount());
    }

    /// Interpolates in fixed-point units before final rounding.
    private float map(int axis,float value) {
        if (avar==null || value==0) return value;
        int cursor=maps[axis], count=u16(avar,cursor);
        int x=-16384, y=-16384;
        for (int j=0;j<count;j++) {
            int next=s16(avar,cursor+2), target=s16(avar,cursor+4);
            if (value==next) return target;
            if (value<next) return y+(target-y)*(value-x)/(next-x);
            x=next;
            y=target;
            cursor+=4;
        }
        return value;
    }

    /// Later settings override earlier values. Missing axes retain their current position.
    VariationCoordinates normalize(VariationCoordinates base, List<VariationSetting> settings,
                                   @Nullable VariationSetting single) {
        @Nullable var last = recent;
        var candidate = last == null ? base : last.variations();
        short @Nullable [] tuple = null;
        for (int i = 0; i < axes.size(); i++) {
            var axis = axes.get(i);
            short value = base.coordF2Dot14(i);
            for (int j = single == null ? settings.size()-1 : 0; j >= 0; j--) {
                var setting = single == null ? settings.get(j) : single;
                if (axis.tag().equals(setting.tag())) {
                    value = (short) Math.round(map(i, axis.normalize(setting.value()) * 16384));
                    break;
                }
            }
            if (tuple == null && value != candidate.coordF2Dot14(i)) {
                tuple = new short[axes.size()];
                for (int j = 0; j < i; j++) tuple[j] = candidate.coordF2Dot14(j);
            }
            if (tuple != null) tuple[i] = value;
        }
        return tuple == null ? candidate : VariationCoordinates.ofF2Dot14(tuple);
    }
}
