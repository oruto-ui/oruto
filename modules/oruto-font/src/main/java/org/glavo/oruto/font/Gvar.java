package org.glavo.oruto.font;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.resource.VariationCoordinates;
import java.lang.foreign.MemorySegment;
import java.util.*;
import static org.glavo.oruto.font.internal.Bytes.*;

/// TrueType tuple variations. All mutable state belongs to the caller's outline scratch.
@NotNullByDefault
final class Gvar {
    /// Original table, without per-glyph slices.
    private final MemorySegment data;
    /// Axis and shared peak counts.
    private final int axes, peaks;
    /// Shared tuple and glyph data offsets.
    private final long shared, base;
    /// Four-byte offsets instead of doubled two-byte offsets.
    private final boolean wide;

    /// Validates directory bounds, including the sentinel.
    Gvar(MemorySegment data, int axes, int glyphs) {
        this.data=data;
        this.axes=axes;
        require(word(data,0)==0x10000 && u16(data,4)==axes && u16(data,12)==glyphs);
        peaks=u16(data,6);
        shared=u32(data,8);
        wide=(u16(data,14)&1)!=0;
        base=u32(data,16);
        range(data,shared,2L*peaks*axes);
        long previous=20L+(glyphs+1)*(wide?4:2);
        for (int i=0;i<=glyphs;i++) {
            long offset=offset(i);
            require(offset>=previous && offset<=data.byteSize());
            previous=offset;
        }
    }

    /// Absolute tuple block location.
    private long offset(int glyph) {
        return base+(wide ? u32(data,20+glyph*4) : 2L*u16(data,20+glyph*2));
    }

    /// Reused buffers for one active level of the composite stack.
    @NotNullByDefault
    static final class Work extends org.glavo.oruto.font.internal.PackedTuple {
        /// Weighted sums and current tuple deltas, including four phantom points.
        float[] x=new float[0], y=new float[0], dx=new float[0], dy=new float[0];
        /// Packed shared and private point lists.
        int[] common=new int[0], local=new int[0];
        /// Explicitly varied point flags.
        boolean[] touched=new boolean[0];

        /// Resets sums while retaining peak capacity.
        void reset(int n) {
            require(n>=4 && n<=65540);
            if (n>x.length) {
                int cap=Math.max(n,64);
                x=new float[cap]; y=new float[cap]; dx=new float[cap]; dy=new float[cap];
                common=new int[cap]; local=new int[cap]; touched=new boolean[cap];
            } else {
                Arrays.fill(x,0,n,0);
                Arrays.fill(y,0,n,0);
            }
        }
    }

    /// Circular interpolation in original contour space, independently for each dimension.
    private static void interpolate(float[] original,int base,float[] delta,boolean[] touched,int first,int last,boolean hinted) {
        int anchor=first;
        while (anchor<=last && !touched[anchor]) anchor++;
        if (anchor>last) return;
        int a=anchor;
        do {
            int b=a;
            do { b=b==last ? first : b+1; } while (!touched[b]);
            float left=original[base+a], right=original[base+b];
            double slope = 0;
            if (hinted && left != right) {
                double ratio = 1 + ((double) delta[b] - delta[a]) / (right - left);
                slope = Math.copySign(Math.floor(Math.abs(ratio) * 65536 + .5) / 65536, ratio) - 1;
            }
            for (int j=a==last ? first : a+1;j!=b;j=j==last ? first : j+1) {
                float v=original[base+j];
                if (left==right) delta[j] = delta[a] == delta[b] ? delta[a] : 0;
                else if (v<=Math.min(left,right)) delta[j]=left<right ? delta[a] : delta[b];
                else if (v>=Math.max(left,right)) delta[j]=left>right ? delta[a] : delta[b];
                else if (hinted) delta[j] = (float) (left < right
                        ? delta[a] + (v - left) * slope : delta[b] + (v - right) * slope);
                else delta[j]=delta[a]+(delta[b]-delta[a])*((v-left)/(right-left));
            }
            a=b;
        } while (a!=anchor);
    }

    /// Evaluates a glyph into scratch. Components and phantom points never participate in IUP.
    /// Hinted points retain separate deltas until both design and device coordinates are rounded.
    Work apply(int glyph, VariationCoordinates coords, GlyphOutlineScratch s, int depth,
               int start,int contour,int count,boolean hinted) {
        var w=s.work(depth);
        int n=count+4;
        w.reset(n);
        long block=offset(glyph), end=offset(glyph+1);
        if (block==end) return w;
        int flags=u16(data,block);
        long header=block+4, payload=block+u16(data,block+2);
        require(header<=payload && payload<=end);
        w.pos=payload;
        int common=(flags&0x8000)==0 ? 0 : w.points(data,w.common,n,end);
        long pos=w.pos;
        for (int tuple=0;tuple<(flags&4095);tuple++) {
            int length=u16(data,header), kind=u16(data,header+2);
            header+=4;
            long peak;
            if ((kind&0x8000)!=0) {
                peak=header;
                header+=2L*axes;
            } else peak=shared+2L*axes*index(kind&4095,peaks);
            long region=header;
            boolean intermediate=(kind&0x4000)!=0;
            if (intermediate) header+=4L*axes;
            require(header<=payload && pos+length<=end);
            float weight=1;
            for (int i=0;i<axes;i++) {
                int p=s16(data,peak+2L*i);
                int lo=intermediate ? s16(data,region+2L*i) : Math.min(0,p);
                int hi=intermediate ? s16(data,region+2L*(axes+i)) : Math.max(0,p);
                if (hinted) {
                    int value = Math.round(coords.coordFloat(i) * 65536);
                    float contribution = VariationStore.support(value, lo * 4, p * 4, hi * 4);
                    weight = Math.round(weight * contribution * 65536) / 65536f;
                } else {
                    weight *= VariationStore.support(coords.coordF2Dot14(i), lo, p, hi);
                }
            }
            w.pos=pos;
            pos+=length;
            if (weight==0) continue;
            boolean local=(kind&0x2000)!=0;
            int[] ids=local ? w.local : w.common;
            int used=local ? w.points(data,ids,n,pos) : common;
            w.deltas(data,w.dx,ids,used,n,pos);
            w.deltas(data,w.dy,ids,used,n,pos);
            if (hinted && used != 0 && weight != 1) {
                // Interpolate the scaled endpoints on the 16.16 grid.
                for (int i = 0; i < used; i++) {
                    w.dx[ids[i]] *= weight;
                    w.dy[ids[i]] *= weight;
                }
                weight = 1;
            }
            if (used!=0 && contour>=0) {
                Arrays.fill(w.touched,0,n,false);
                for (int i=0;i<used;i++) w.touched[ids[i]]=true;
                int first=0;
                for (int i=contour;i<s.contours;i++) {
                    int last=s.endPts[i]-start;
                    interpolate(s.xs,start,w.dx,w.touched,first,last,hinted);
                    interpolate(s.ys,start,w.dy,w.touched,first,last,hinted);
                    first=last+1;
                }
            }
            for (int i=0;i<n;i++) {
                w.x[i]+=weight*w.dx[i];
                w.y[i]+=weight*w.dy[i];
            }
        }
        if (!hinted && contour>=0) for (int i=0;i<count;i++) {
            s.xs[start+i]+=w.x[i];
            s.ys[start+i]+=w.y[i];
        }
        return w;
    }
}
