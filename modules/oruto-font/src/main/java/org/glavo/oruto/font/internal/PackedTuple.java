package org.glavo.oruto.font.internal;

import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.font.internal.Bytes.*;

/// Reusable packed point and delta reader for gvar and cvar.
@NotNullByDefault
public class PackedTuple {
    /// Absolute offset in the tuple table.
    public long pos;

    /// Returns zero for an all-points tuple.
    public final int points(MemorySegment data,int[] ids,int limit,long end) {
        int n=u8(data,pos++);
        if ((n&128)!=0) n=((n&127)<<8)|u8(data,pos++);
        require(n<=limit && pos<=end);
        int point=0;
        for (int i=0;i<n;) {
            int flags=u8(data,pos++);
            int stop=i+1+(flags&127), bytes=1+(flags>>7);
            require(stop<=n && pos+(stop-i)*bytes<=end);
            while (i<stop) {
                int diff=bytes==1 ? u8(data,pos) : u16(data,pos);
                pos+=bytes;
                require(i==0 || diff>0);
                point+=diff;
                ids[i++]=index(point,limit);
            }
        }
        return n;
    }

    /// Decodes signed or zero runs directly into point order.
    public final void deltas(MemorySegment data,float[] out,int[] ids,int count,int n,long end) {
        decode(data, out, null, ids, count, n, end);
    }

    /// Decodes unscaled control values without floating-point conversion.
    public final void deltas(MemorySegment data, int[] out, int[] ids, int count, int n, long end) {
        decode(data, null, out, ids, count, n, end);
    }

    /// Directs each packed run to the requested numeric representation.
    private void decode(MemorySegment data, float @Nullable [] values, int @Nullable [] integers,
                        int[] ids, int count, int n, long end) {
        if (count != 0) {
            if (values != null) Arrays.fill(values, 0, n, 0);
            if (integers != null) Arrays.fill(integers, 0, n, 0);
        }
        int limit=count==0 ? n : count;
        for (int i=0;i<limit;) {
            int flags=u8(data,pos++);
            int stop=i+1+(flags&63);
            int bytes=(flags&128)!=0 ? 0 : (flags&64)!=0 ? 2 : 1;
            require(stop<=limit && pos+(stop-i)*bytes<=end);
            while (i<stop) {
                int index = count == 0 ? i : ids[i];
                int delta = bytes == 0 ? 0 : bytes == 1 ? (byte) u8(data, pos) : s16(data, pos);
                if (values != null) values[index] = delta;
                if (integers != null) integers[index] = delta;
                pos+=bytes;
                i++;
            }
        }
    }

}
