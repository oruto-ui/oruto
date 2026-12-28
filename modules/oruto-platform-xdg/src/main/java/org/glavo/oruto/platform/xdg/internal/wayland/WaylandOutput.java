package org.glavo.oruto.platform.xdg.internal.wayland;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.DisplayCapabilities;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.spi.host.DisplaySubpixelOrder;
import java.lang.foreign.MemorySegment;
import static org.glavo.oruto.platform.xdg.internal.wayland.WaylandHost.*;

/// Accumulates one atomic wl_output update.
@NotNullByDefault
public final class WaylandOutput {
    /// Registry global.
    private final int id;
    /// Screen label.
    private String name;
    /// Compositor position, current pixel mode, subpixel geometry, refresh (mHz), and transform.
    private int x, y, w, h, subpixel, refreshMilliHz, transform;
    /// Logical pixel ratio.
    private int scale = 1;
    /// Probed display color gamut from `wp-color-management-v1`.
    private DisplayColorSpace colorSpace = DisplayColorSpace.SRGB;
    /// Probed HDR headroom multiplier (`>= 1.0f`).
    private float hdrHeadroom = 1f;
    /// Probed reference diffuse SDR white luminance in nits.
    private float sdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;

    /// Starts before the first geometry event.
    WaylandOutput(int id) { this.id = id; name = "Output " + id; }

    /// Ignores non-current modes.
    void event(int op, MemorySegment a) {
        switch (op) {
            case 0 -> {
                x = number(a,0);
                y = number(a,1);
                subpixel = number(a,4);
                name = string(a,6);
                transform = number(a,7);
            }
            case 1 -> {
                if ((number(a,0)&1) != 0) {
                    w = number(a,1);
                    h = number(a,2);
                    refreshMilliHz = number(a,3);
                }
            }
            case 3 -> scale = Math.max(1,number(a,0));
            case 4 -> name = string(a,0);
        }
    }

    /// Converts a Wayland `wl_output::mode` refresh value in millihertz to hertz (`0f` when unknown).
    public static float refreshHzFromMillihertz(int mHz) {
        return mHz > 0 ? mHz / 1000f : 0f;
    }

    /// Maps `wl_output::geometry` subpixel and transform enums to the rotated physical subpixel order.
    public static DisplaySubpixelOrder mapSubpixel(int wlSubpixel, int wlTransform) {
        int dx;
        int dy;
        switch (wlSubpixel) {
            case 0 -> { return DisplaySubpixelOrder.UNKNOWN; }
            case 1 -> { return DisplaySubpixelOrder.NONE; }
            case 2 -> { dx = 1; dy = 0; }
            case 3 -> { dx = -1; dy = 0; }
            case 4 -> { dx = 0; dy = 1; }
            case 5 -> { dx = 0; dy = -1; }
            default -> { return DisplaySubpixelOrder.UNKNOWN; }
        }
        int t = wlTransform & 7;
        if ((t & 4) != 0) dx = -dx;
        int rdx;
        int rdy;
        switch (t & 3) {
            case 0 -> { rdx = dx; rdy = dy; }
            case 1 -> { rdx = dy; rdy = -dx; }
            case 2 -> { rdx = -dx; rdy = -dy; }
            case 3 -> { rdx = -dy; rdy = dx; }
            default -> { rdx = dx; rdy = dy; }
        }
        if (rdx > 0) return DisplaySubpixelOrder.RGB_HORIZONTAL;
        if (rdx < 0) return DisplaySubpixelOrder.BGR_HORIZONTAL;
        return rdy > 0 ? DisplaySubpixelOrder.RGB_VERTICAL : DisplaySubpixelOrder.BGR_VERTICAL;
    }

    /// Applies resolved `wp-color-management-v1` image description parameters to this output.
    public void updateColorDescription(int primariesNamed, int tfNamed, int maxLumNits, int refLumNits) {
        this.colorSpace = mapColorSpace(primariesNamed, tfNamed);
        float ref = refLumNits > 0 ? refLumNits : Color.REFERENCE_SDR_WHITE_NITS;
        this.sdrWhiteNits = ref;
        this.hdrHeadroom = maxLumNits > 0 ? Math.max(1f, maxLumNits / ref) : 1f;
    }

    /// Maps `wp_color_manager_v1.primaries` and `transfer_function` enums to [DisplayColorSpace].
    public static DisplayColorSpace mapColorSpace(int primariesNamed, int tfNamed) {
        // wp_color_manager_v1 transfer_function: 5 = ext_linear, 10 = ext_srgb, 11 = st2084_pq, 13 = hlg.
        if (tfNamed == 5 || tfNamed == 10 || tfNamed == 11 || tfNamed == 13) {
            return DisplayColorSpace.EXTENDED_LINEAR_SRGB;
        }
        // wp_color_manager_v1 primaries: 6 = bt2020, 8 = dci_p3, 9 = display_p3.
        return switch (primariesNamed) {
            case 6 -> DisplayColorSpace.REC_2020;
            case 8, 9 -> DisplayColorSpace.DISPLAY_P3;
            default -> DisplayColorSpace.SRGB;
        };
    }

    /// Rotated modes exchange the two dimensions.
    @Nullable DisplayInfo info() {
        if (w <= 0 || h <= 0) return null;
        int width = (transform&1) == 0 ? w : h;
        int height = (transform&1) == 0 ? h : w;
        var r = new Rect(x,y,(float)width/scale,(float)height/scale);
        var capabilities = new DisplayCapabilities(refreshHzFromMillihertz(refreshMilliHz),
                mapSubpixel(subpixel, transform), colorSpace, hdrHeadroom, DisplayMedium.STANDARD, sdrWhiteNits);
        return new DisplayInfo(Integer.toUnsignedLong(id),name,false,r,r,
                new IntRect(x*scale,y*scale,width,height),scale,capabilities);
    }
}
