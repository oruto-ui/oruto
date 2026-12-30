package org.glavo.oruto.platform.xdg.internal.xcb;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.capture.*;
import java.lang.foreign.ValueLayout;
import java.util.concurrent.CompletableFuture;

/// X11 ZPixmap capture on an independent worker-owned connection.
@NotNullByDefault
@SuppressWarnings("restricted")
public record XCBScreenCapture(DisplayTopologyCapability topology) implements ScreenCaptureCapability {
    /// Captures the selected root drawable.
    @Override public CompletableFuture<@Nullable CapturedFrame> captureDisplay(long id) {
        for (var d : topology.displays()) if (d.displayId() == id) return captureRegion(d.logicalBounds());
        return CompletableFuture.completedFuture(null);
    }

    /// Clips to the X screen before issuing GetImage.
    @Override public CompletableFuture<@Nullable CapturedFrame> captureRegion(Rect bounds) {
        var d = topology.displays().getFirst();
        var r = d.physical(bounds.intersect(d.logicalBounds()));
        return CompletableFuture.supplyAsync(() -> r.isEmpty() ? null : capture(r,d.scaleFactor()));
    }

    /// Only standard little-endian depth 24/32 visuals with four bytes per pixel are supported.
    private static @Nullable CapturedFrame capture(IntRect r, float scale) {
        try (var api = new XCBBindings()) {
            var reply = api.reply("get_image", api.request("get_image",2,api.root,r.x(),r.y(),r.width(),r.height(),-1));
            try {
                int depth = XCBBindings.u8(reply,1);
                long n = (long)r.width()*r.height();
                if (depth != 24 && depth != 32 || Integer.toUnsignedLong(reply.get(ValueLayout.JAVA_INT,4)) != n)
                    return null;
                var pixels = reply.reinterpret(32+4*n).asSlice(32);
                for (long i = 0; i < n; i++) {
                    long off = i * 4L;
                    pixels.set(ValueLayout.JAVA_INT_UNALIGNED, off,
                            pixels.get(ValueLayout.JAVA_INT_UNALIGNED, off) | 0xFF000000);
                }
                var frame = CapturedFrame.allocate(r.width(),r.height(),true,scale);
                frame.pixels().copyFrom(pixels);
                return frame;
            } finally { api.free(reply); }
        } catch (IllegalStateException unavailable) {
            return null;
        }
    }
}
