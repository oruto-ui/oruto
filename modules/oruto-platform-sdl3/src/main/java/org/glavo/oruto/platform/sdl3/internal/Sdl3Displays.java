package org.glavo.oruto.platform.sdl3.internal;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.spi.host.*;
import org.jetbrains.annotations.Unmodifiable;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Native topology and window-dependent HDR information.
@NotNullByDefault
public final class Sdl3Displays implements DisplayTopologyCapability {
    /// Owner of display queries.
    private final Sdl3PlatformHost host;
    /// Native functions.
    private final Sdl3Bindings sdl;
    /// Topology change receiver.
    private @Nullable Runnable listener;

    /// Uses live window properties for displays carrying HDR content.
    Sdl3Displays(Sdl3PlatformHost host) {
        this.host = host;
        sdl = host.sdl;
    }

    /// Uses conservative SDR defaults unless the driver reports usable HDR headroom.
    public static DisplayCapabilities capabilities(float rate, boolean hdr, float headroom, float nits) {
        var defaults = DisplayCapabilities.DEFAULT;
        boolean extended = hdr && Float.isFinite(headroom) && headroom > 1;
        return new DisplayCapabilities(Float.isFinite(rate) && rate > 0 ? rate : defaults.refreshRateHz(),
                defaults.subpixelOrder(), extended ? DisplayColorSpace.EXTENDED_LINEAR_SRGB : defaults.colorSpace(),
                extended ? headroom : 1, defaults.medium(),
                extended && Float.isFinite(nits) && nits > 0 ? nits : defaults.sdrWhiteNits());
    }

    /// Converts SDL_Rect to logical desktop coordinates.
    private static Rect bounds(MemorySegment rect) {
        return new Rect(rect.get(JAVA_INT, 0), rect.get(JAVA_INT, 4), rect.get(JAVA_INT, 8), rect.get(JAVA_INT, 12));
    }

    /// Reads headroom from an associated window. Only Windows defines SDR white in scRGB units.
    private DisplayCapabilities color(Arena a, int id, float refresh) {
        int props = sdl.getDisplayProperties(id);
        boolean hdr = sdl.getBooleanProperty(props, a.allocateFrom("SDL.display.HDR_enabled"), false);
        if (hdr) {
            for (var surface : host.windows.values()) {
                if (sdl.getDisplayForWindow(surface.window) != id) continue;
                int window = sdl.getWindowProperties(surface.window);
                float room = sdl.getFloatProperty(window, a.allocateFrom("SDL.window.HDR_headroom"), 1);
                if (room > 1 && Float.isFinite(room)) {
                    float white = System.getProperty("os.name", "").startsWith("Windows")
                            ? sdl.getFloatProperty(window, a.allocateFrom("SDL.window.SDR_white_level"), 0) * 80f : 0;
                    return capabilities(refresh, true, room, white);
                }
            }
        }
        return capabilities(refresh, false, 1, 0);
    }

    /// Enumerates attached outputs and frees the SDL ID array.
    @Override public @Unmodifiable List<DisplayInfo> displays() {
        host.checkOpen();
        try (var a = Arena.ofConfined()) {
            var count = a.allocate(JAVA_INT);
            var ids = sdl.getDisplays(count);
            if (ids.address() == 0) return List.of();
            try {
                var result = new ArrayList<DisplayInfo>();
                int n = count.get(JAVA_INT, 0), primary = sdl.getPrimaryDisplay();
                var list = ids.reinterpret(4L * n);
                var r = a.allocate(Sdl3Layouts.NATIVE.rect);
                for (int i = 0; i < n; i++) {
                    int id = list.getAtIndex(JAVA_INT, i);
                    if (!sdl.getDisplayBounds(id, r)) continue;
                    var box = bounds(r);
                    if (box.isEmpty()) continue;
                    var work = sdl.getDisplayUsableBounds(id, r) ? bounds(r) : box;
                    float scale = sdl.getDisplayContentScale(id);
                    if (!(scale > 0 && Float.isFinite(scale))) scale = 1;
                    float refresh = 0, density = 1;
                    var mode = sdl.getCurrentDisplayMode(id);
                    if (mode.address() != 0) {
                        mode = mode.reinterpret(Sdl3Layouts.NATIVE.displayMode.byteSize());
                        refresh = mode.get(JAVA_FLOAT, 20);
                        float ratio = mode.get(JAVA_FLOAT, 16);
                        if (ratio > 0 && Float.isFinite(ratio)) density = ratio;
                    }
                    var physical = new IntRect(Math.round(box.x() * density), Math.round(box.y() * density),
                            Math.max(1, Math.round(box.width() * density)), Math.max(1, Math.round(box.height() * density)));
                    result.add(new DisplayInfo(Integer.toUnsignedLong(id), Sdl3Bindings.string(sdl.getDisplayName(id)),
                            id == primary, box, work.isEmpty() ? box : work, physical, scale, color(a, id, refresh)));
                }
                return List.copyOf(result);
            } finally {
                sdl.free(ids);
            }
        }
    }

    /// Registers a topology change receiver.
    @Override public void setListener(@Nullable Runnable listener) { this.listener = listener; }

    /// Delivers an output or HDR update.
    void changed() { if (listener != null) listener.run(); }
}
