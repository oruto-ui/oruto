package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.platform.macos.internal.MacOSDisplayMapper;
import java.lang.foreign.*;
import java.util.*;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.*;

/// Main-thread NSScreen snapshots in menu-bar display coordinates.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSDisplays implements DisplayTopologyCapability {
    /// Connected displays.
    private @Unmodifiable List<DisplayInfo> screens = List.of();
    /// Topology observer.
    private @Nullable Runnable listener;

    /// Reads a native frame in points.
    static Rect rect(MemorySegment object, String selector, Arena a) {
        var r = (MemorySegment)msg("R",object,selector,a);
        return new Rect((float)at(r,0),(float)at(r,1),(float)at(r,2),(float)at(r,3));
    }

    /// Rebuilds the snapshot after screen changes.
    void refresh() {
        try (var scope = pool(); var a = Arena.ofConfined()) {
            var list = ptr(cls("NSScreen"),"screens");
            var next = new ArrayList<DisplayInfo>();
            float height = 0;
            for (long i = 0; i < number(list,"count"); i++) {
                var screen = (MemorySegment)msg("pl",list,"objectAtIndex:",i);
                var frame = rect(screen,"frame",a);
                if (i == 0) height = frame.height();
                var mapper = new MacOSDisplayMapper(height);
                float scale = (float)(double)msg("d",screen,"backingScaleFactor");
                long id = number(ptr(ptr(screen,"deviceDescription"),"objectForKey:",str("NSScreenNumber")),"unsignedIntegerValue");
                var name = responds(screen, "localizedName") ? text(ptr(screen, "localizedName")) : "Display " + id;
                float refreshHz = responds(screen, "maximumFramesPerSecond")
                        ? Math.max(0f, (float) number(screen, "maximumFramesPerSecond")) : 60f;
                DisplayColorSpace gamut = responds(screen, "canRepresentDisplayGamut:")
                        && (byte) msg("bl", screen, "canRepresentDisplayGamut:", 1L) != 0
                        ? DisplayColorSpace.DISPLAY_P3 : DisplayColorSpace.SRGB;
                float headroom = responds(screen, "maximumExtendedDynamicRangeColorComponentValue")
                        ? Math.max(1f, (float) (double) msg("d", screen, "maximumExtendedDynamicRangeColorComponentValue"))
                        : 1f;
                var capabilities = new DisplayCapabilities(refreshHz, DisplaySubpixelOrder.NONE,
                        gamut, headroom, DisplayMedium.STANDARD,
                        org.glavo.oruto.base.color.Color.REFERENCE_SDR_WHITE_NITS);
                next.add(new DisplayInfo(id,name,i == 0,mapper.flip(frame),
                        mapper.flip(rect(screen,"visibleFrame",a)),mapper.physical(frame,scale),scale,capabilities));
            }
            if (screens.equals(next)) return;
            screens = List.copyOf(next);
            if (listener != null) listener.run();
        }
    }

    /// Current AppKit coordinate transform.
    MacOSDisplayMapper mapper() {
        var list = displays();
        return new MacOSDisplayMapper(list.isEmpty() ? 0f : list.getFirst().logicalBounds().height());
    }

    /// Current display list.
    @Override public @Unmodifiable List<DisplayInfo> displays() {
        if (screens.isEmpty()) refresh();
        return screens;
    }

    /// Replaces the observer.
    @Override public void setListener(@Nullable Runnable listener) { this.listener = listener; }
}
