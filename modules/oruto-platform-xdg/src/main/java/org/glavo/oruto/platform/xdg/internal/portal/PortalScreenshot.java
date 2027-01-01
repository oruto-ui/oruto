package org.glavo.oruto.platform.xdg.internal.portal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.image.*;
import org.glavo.oruto.platform.xdg.internal.dbus.*;
import org.glavo.oruto.spi.capture.*;
import org.glavo.oruto.spi.host.DisplayTopologyCapability;
import java.lang.foreign.MemorySegment;
import java.nio.file.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.glavo.oruto.platform.xdg.internal.dbus.DBusValue.*;

/// Captures the virtual desktop through the portal and crops in screenshot coordinates.
@NotNullByDefault
public final class PortalScreenshot implements ScreenCaptureCapability {
    /// Shared request lifecycle.
    private final PortalRequests requests;
    /// Platform-thread topology.
    private final DisplayTopologyCapability topology;

    /// Missing portals resolve to cancelled captures.
    public PortalScreenshot(@Nullable DBusConnection bus, DisplayTopologyCapability topology) {
        requests = new PortalRequests(bus);
        this.topology = topology;
    }

    /// Captures only the requested output.
    @Override public CompletableFuture<@Nullable CapturedFrame> captureDisplay(long id) {
        for (var d : topology.displays()) if (d.displayId() == id) return captureRegion(d.logicalBounds());
        return CompletableFuture.completedFuture(null);
    }

    /// Decodes outside both the D-Bus reader and the UI thread.
    @Override public CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect bounds) {
        var desktop = topology.virtualDesktopLogicalBounds();
        var region = bounds.intersect(desktop);
        if (region.isEmpty()) return CompletableFuture.completedFuture(null);
        return requests.invoke("org.freedesktop.portal.Screenshot","Screenshot", token -> new DBusValue[]{
                s(""), array("{sv}", List.of(entry(s("handle_token"),v(s(token))),
                        entry(s("interactive"),v(b(false))),entry(s("modal"),v(b(false)))))})
                .thenApplyAsync(signal -> decode(signal,desktop,region));
    }

    /// Only local PNG files are accepted.
    private static @Nullable CapturedFrame decode(@Nullable DBusMessage signal, Rect desktop, Rect region) {
        if (signal == null) return null;
        try {
            if (signal.body().size() != 2 || signal.body().getFirst().number().intValue() != 0) return null;
            for (var option : signal.body().getLast().items()) {
                if (!option.items().getFirst().text().equals("uri")) continue;
                var uri = java.net.URI.create(option.items().getLast().unwrap().text());
                if (!"file".equalsIgnoreCase(uri.getScheme()) || uri.getAuthority() != null) return null;
                var path = Path.of(uri);
                if (!Files.isRegularFile(path) || Files.size(path) > (256L << 20)) return null;
                var bytes = Files.readAllBytes(path);
                var options = DecodeOptions.builder().preferredPixelFormat(PixelFormat.RGBA8_UNORM)
                        .preferredAlphaMode(AlphaMode.STRAIGHT).build();
                try (var pixels = org.glavo.oruto.image.ImageCodecRegistry.builder()
                        .register(new org.glavo.oruto.image.png.PNGImageCodecProvider())
                        .build().decode(MemorySegment.ofArray(bytes), options)) {
                    float sx = pixels.width()/desktop.width(), sy = pixels.height()/desktop.height();
                    int x = Math.round((region.x()-desktop.x())*sx), y = Math.round((region.y()-desktop.y())*sy);
                    int w = Math.min(pixels.width(),Math.round((region.maxX()-desktop.x())*sx))-x;
                    int h = Math.min(pixels.height(),Math.round((region.maxY()-desktop.y())*sy))-y;
                    if (w <= 0 || h <= 0) return null;
                    var frame = CapturedFrame.allocate(w,h,false,sx);
                    for (int i=0;i<h;i++) MemorySegment.copy(pixels.segment(),pixels.rowOffset(y+i)+4L*x,
                            frame.pixels(),(long)i*frame.strideBytes(),frame.strideBytes());
                    return frame;
                }
            }
        } catch (java.io.IOException | RuntimeException invalid) {
            return null;
        }
        return null;
    }
}
