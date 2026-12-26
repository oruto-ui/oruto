package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.CpuRenderTarget;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame output metadata with optional staging for caller-confined destinations.
@NotNullByDefault
final class TileOutput {
    /// Allows a packed 4K frame without retaining arbitrarily large intermediate storage.
    private static final int LIMIT = 32 * 1024 * 1024;
    /// Distinct thread identity for the segment access check. This thread is never started.
    private static final Thread PROBE = Thread.ofPlatform().inheritInheritableThreadLocals(false).unstarted(() -> {});
    /// Original pixel extent and byte distance between output rows.
    int width, height, stride;
    /// Packed output layout.
    CpuPixelFormat format = CpuPixelFormat.RGBA8_UNORM;
    /// Ordered dithering on low precision targets.
    boolean dither;
    /// Physical output bounds after propagating damage.
    int left, right, top, bottom;
    /// Red byte offset in a four-byte pixel.
    int red;
    /// Transfer function of the stored channels.
    boolean srgb;
    /// Stored alpha convention.
    CpuAlphaMode alpha = CpuAlphaMode.OPAQUE;
    /// Writable storage for the current frame.
    MemorySegment storage = MemorySegment.NULL;
    /// Byte offset of the logical origin relative to the selected output rectangle.
    long offset;
    /// Reusable packed rows owned by the renderer.
    private MemorySegment staging = MemorySegment.NULL;
    /// First destination byte in each selected row.
    private int leftBytes;

    /// Checks whether a second thread can borrow a segment without reading any of its contents.
    static boolean shared(MemorySegment segment) {
        return segment.isAccessibleBy(PROBE);
    }

    /// Selects direct writes or compact staging. Returns whether helpers may paint the frame.
    boolean bind(CpuRenderTarget target, TileBins bins, boolean parallel) {
        width = target.width();
        height = target.height();
        format = target.pixelFormat();
        dither = target.dither();
        int bpp = format.bytesPerPixel();
        red = format == CpuPixelFormat.RGBA8_UNORM ? 0 : 2;
        srgb = target.colorSpace() == ColorSpace.SRGB;
        alpha = target.alphaMode();
        storage = target.segment();
        stride = target.strideBytes();
        offset = 0;
        left = bins.left * 32;
        right = (int) Math.min(width, bins.right * 32L);
        top = bins.top * 32;
        bottom = (int) Math.min(height, bins.bottom * 32L);
        if (!format.hasAlpha()) {
            left = Math.clamp((int) Math.floor(bins.backdrop.x0), 0, width);
            right = Math.clamp((int) Math.ceil(bins.backdrop.x1), 0, width);
            top = Math.clamp((int) Math.floor(bins.backdrop.y0), 0, height);
            bottom = Math.clamp((int) Math.ceil(bins.backdrop.y1), 0, height);
        }
        if (!parallel || shared(storage)) return parallel;
        leftBytes = left * bpp;
        int bytes = right * bpp - leftBytes;
        long size = (long) bytes * (bottom - top);
        if (size > LIMIT || !storage.isAccessibleBy(Thread.currentThread())) return false;
        if (staging.byteSize() < size) staging = MemorySegment.ofArray(new byte[(int) size]);
        storage = staging;
        stride = bytes;
        offset = -(long) top * bytes - leftBytes;
        return true;
    }

    /// Publishes completed rows on the owner thread, preserving padding and undamaged pixels.
    void present(CpuRenderTarget target) {
        if (storage != staging) return;
        long dst = (long) top * target.strideBytes() + leftBytes;
        if (target.strideBytes() == stride) {
            MemorySegment.copy(staging, 0, target.segment(), dst, (long) stride * (bottom - top));
            return;
        }
        for (int y = top; y < bottom; y++, dst += target.strideBytes()) {
            MemorySegment.copy(staging, (long) (y - top) * stride, target.segment(), dst, stride);
        }
    }

    /// Releases borrowed output storage when every lane has returned.
    void release() {
        storage = MemorySegment.NULL;
    }
}
