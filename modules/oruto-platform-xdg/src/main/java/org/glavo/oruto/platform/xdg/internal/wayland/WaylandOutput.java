package org.glavo.oruto.platform.xdg.internal.wayland;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.DisplayInfo;
import java.lang.foreign.MemorySegment;
import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.*;

/// Accumulates one atomic wl_output update.
@NotNullByDefault
final class WaylandOutput {
    /// Registry global.
    private final int id;
    /// Screen label.
    private String name;
    /// Compositor position, current pixel mode and transform.
    private int x,y,w,h,transform;
    /// Logical pixel ratio.
    private int scale = 1;

    /// Starts before the first geometry event.
    WaylandOutput(int id) { this.id = id; name = "Output " + id; }

    /// Ignores non-current modes.
    void event(int op, MemorySegment a) {
        switch (op) {
            case 0 -> {
                x = number(a,0);
                y = number(a,1);
                name = string(a,6);
                transform = number(a,7);
            }
            case 1 -> {
                if ((number(a,0)&1) != 0) {
                    w = number(a,1);
                    h = number(a,2);
                }
            }
            case 3 -> scale = Math.max(1,number(a,0));
            case 4 -> name = string(a,0);
        }
    }

    /// Rotated modes exchange the two dimensions.
    @Nullable DisplayInfo info() {
        if (w <= 0 || h <= 0) return null;
        int width = (transform&1) == 0 ? w : h;
        int height = (transform&1) == 0 ? h : w;
        var r = new Rect(x,y,(float)width/scale,(float)height/scale);
        return new DisplayInfo(Integer.toUnsignedLong(id),name,false,r,r,
                new IntRect(x*scale,y*scale,width,height),scale);
    }
}
