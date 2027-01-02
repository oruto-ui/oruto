package org.glavo.oruto.render.cpu.internal.tile;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import org.glavo.oruto.render.cpu.CPURenderTarget;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Frame output metadata with optional staging for caller-confined destinations.
@NotNullByDefault
final class TileOutput {
    /// Allows a packed 4K frame without retaining arbitrarily large intermediate storage.
    private static final int LIMIT = 32 * 1024 * 1024;
    /// Distinct thread identity for the segment access check. This thread is never started.
    private static final Thread PROBE = Thread.ofPlatform().inheritInheritableThreadLocals(false).unstarted(() -> {});
    /// Original rendered pixel extent and byte distance between physical scanout rows.
    int width, height, stride;
    /// Packed output layout.
    ScenePixelFormat format = ScenePixelFormat.RGBA8_UNORM;
    /// Clockwise rotation applied when flushing tiles into scanout storage.
    SurfaceRotation rotation = SurfaceRotation.DEGREES_0;
    /// Ordered dithering on low precision targets.
    boolean dither;
    /// Rendered output bounds after propagating damage.
    int left, right, top, bottom;
    /// Exact writes for partial presentation, including any clean gaps.
    @org.jetbrains.annotations.Nullable IntDamageRegion damage;
    /// Red byte offset in a four-byte pixel.
    int red;
    /// Transfer function of the stored channels.
    boolean srgb;
    /// Full destination color space.
    ColorSpace colorSpace = ColorSpace.SRGB;
    /// Active HDR target headroom multiplier (`>= 1.0`).
    float targetHeadroom = 1.0f;
    /// Conservative content peak luminance (`>= 1.0`).
    float contentPeak = 1.0f;
    /// Active SDR reference white luminance in nits.
    float sdrWhiteNits = Color.REFERENCE_SDR_WHITE_NITS;
    /// Active tone-mapping operator.
    ToneMappingMode toneMapping = ToneMappingMode.BT2408;
    /// Active color-management policy.
    ColorManagementPolicy policy = ColorManagementPolicy.MANAGED;
    /// True when output encoding must run {@link org.glavo.oruto.base.color.ColorMapping} instead of the SDR fast path.
    boolean needsColorResolve;
    /// Stored alpha convention.
    SceneAlphaMode alpha = SceneAlphaMode.OPAQUE;
    /// Writable storage for the current frame.
    MemorySegment storage = MemorySegment.NULL;
    /// Byte offset of the scanout origin relative to the selected staging rectangle.
    long offset;
    /// Reusable packed rows owned by the renderer.
    private MemorySegment staging = MemorySegment.NULL;
    /// First destination byte in each selected scanout row.
    private int leftBytes;
    /// Physical scanout bounding box for staged rotated frames.
    private int scanLeft, scanTop, scanRight, scanBottom;

    /// Checks whether a second thread can borrow a segment without reading any of its contents.
    static boolean shared(MemorySegment segment) {
        return segment.isAccessibleBy(PROBE);
    }

    /// Borrows the target encoding and row layout independently of the frame extent.
    private void borrow(CPURenderTarget target) {
        format = target.pixelFormat();
        rotation = target.rotation();
        dither = target.dither();
        red = format == ScenePixelFormat.RGBA8_UNORM ? 0 : 2;
        colorSpace = target.colorSpace();
        srgb = colorSpace == ColorSpace.SRGB;
        alpha = target.alphaMode();
        storage = target.segment();
        stride = target.strideBytes();
    }

    /// Returns true when internal tile seams on rotated sub-byte scanout targets stay byte-aligned.
    boolean hasByteAlignedSeams() {
        if (!format.isSubByte() || rotation == SurfaceRotation.DEGREES_0) return true;
        int ppb = format.requiredXAlignment();
        return switch (rotation) {
            case DEGREES_90 -> height % ppb == 0;
            case DEGREES_180 -> width % ppb == 0;
            case DEGREES_270, DEGREES_0 -> true;
        };
    }

    /// Selects direct writes or compact staging. Returns whether helpers may paint the frame.
    boolean bind(CPURenderTarget target, TileBins bins, boolean parallel) {
        borrow(target);
        width = target.width();
        height = target.height();
        if (parallel && !hasByteAlignedSeams()) {
            parallel = false;
        }
        offset = 0;
        left = bins.left * 32;
        right = (int) Math.min(width, bins.right * 32L);
        top = bins.top * 32;
        bottom = (int) Math.min(height, bins.bottom * 32L);
        if (damage != null) {
            var box = damage.bounds();
            left = box.x();
            right = box.right();
            top = box.y();
            bottom = box.bottom();
        }
        if (!parallel || shared(storage)) return parallel;
        if (rotation != SurfaceRotation.DEGREES_0) {
            if (left >= right || top >= bottom) return false;
            var scanBox = rotation.toScanoutRect(new IntRect(left, top, right - left, bottom - top), width, height);
            scanLeft = scanBox.x();
            scanTop = scanBox.y();
            scanRight = scanBox.right();
            scanBottom = scanBox.bottom();
            int ppb = format.requiredXAlignment();
            if (format.isSubByte() && (scanLeft % ppb != 0)) return false;
            leftBytes = format.packedRowBytes(scanLeft);
            int bytes = format.packedRowBytes(scanBox.width());
            long size = (long) bytes * scanBox.height();
            if (size > LIMIT || !storage.isAccessibleBy(Thread.currentThread())) return false;
            if (staging.byteSize() < size) staging = MemorySegment.ofArray(new byte[(int) size]);
            storage = staging;
            stride = bytes;
            offset = -(long) scanTop * bytes - leftBytes;
            return true;
        }
        scanLeft = left;
        scanTop = top;
        scanRight = right;
        scanBottom = bottom;
        int ppb = format.requiredXAlignment();
        if (format.isSubByte() && (left % ppb != 0)) return false;
        leftBytes = format.packedRowBytes(left);
        int bytes = format.packedRowBytes(right) - leftBytes;
        long size = (long) bytes * (bottom - top);
        if (size > LIMIT || !storage.isAccessibleBy(Thread.currentThread())) return false;
        if (staging.byteSize() < size) staging = MemorySegment.ofArray(new byte[(int) size]);
        storage = staging;
        stride = bytes;
        offset = -(long) top * bytes - leftBytes;
        return true;
    }

    /// Publishes completed rows on the owner thread, preserving padding and undamaged pixels.
    void present(CPURenderTarget target, TileBins bins) {
        if (storage != staging) return;
        if (damage != null && (!bins.fullFrame || damage.size() > 1)) {
            var region = rotation == SurfaceRotation.DEGREES_0
                    ? damage : rotation.toScanoutDamage(damage, width, height);
            if (region == null || region.isEmpty()) return;
            if (format.isSubByte()) {
                int ppb = format.requiredXAlignment();
                for (var run : region.rects()) {
                    if (run.x() % ppb != 0) {
                        copyRows(target, (long) scanTop * target.strideBytes() + leftBytes, scanTop, scanBottom);
                        return;
                    }
                    int xByte = run.x() / ppb;
                    int runBytes = format.packedRowBytes(run.width());
                    for (int y = run.y(); y < run.bottom(); y++) {
                        MemorySegment.copy(staging, (long) (y - scanTop) * stride + xByte - leftBytes,
                                target.segment(), (long) y * target.strideBytes() + xByte, runBytes);
                    }
                }
                return;
            }
            int bpp = format.bytesPerPixel();
            for (var run : region.rects()) {
                int x = run.x() * bpp;
                for (int y = run.y(); y < run.bottom(); y++) {
                    MemorySegment.copy(staging, (long) (y - scanTop) * stride + x - leftBytes,
                            target.segment(), (long) y * target.strideBytes() + x, (long) run.width() * bpp);
                }
            }
            return;
        }
        copyRows(target, (long) scanTop * target.strideBytes() + leftBytes, scanTop, scanBottom);
    }

    /// Copies a contiguous rectangle while preserving destination row padding.
    private void copyRows(CPURenderTarget target, long dst, int firstRow, int endRow) {
        if (target.strideBytes() == stride) {
            MemorySegment.copy(staging, 0, target.segment(), dst, (long) stride * (endRow - firstRow));
            return;
        }
        for (int y = firstRow; y < endRow; y++, dst += target.strideBytes()) {
            MemorySegment.copy(staging, (long) (y - firstRow) * stride, target.segment(), dst, stride);
        }
    }

    /// Uses global coordinates for filtering and dithering while addressing local storage.
    boolean bindRegion(CPURenderTarget target, IntRect bounds, int fullWidth, int fullHeight, boolean parallel) {
        borrow(target);
        width = fullWidth;
        height = fullHeight;
        damage = null;
        left = bounds.x();
        right = bounds.right();
        top = bounds.y();
        bottom = bounds.bottom();
        scanLeft = left;
        scanTop = top;
        scanRight = right;
        scanBottom = bottom;
        int leftByteOffset = format.isSubByte()
                ? (int) (((long) left * format.bitsPerPixel()) / 8L)
                : left * format.bytesPerPixel();
        if (parallel && !shared(storage)) {
            stride = format.packedRowBytes(bounds.width());
            int size = Math.multiplyExact(stride, bounds.height());
            if (staging.byteSize() < size) staging = MemorySegment.ofArray(new byte[size]);
            storage = staging;
        }
        offset = -(long) top * stride - leftByteOffset;
        return parallel;
    }

    /// Copies packed staging rows back on the region's owning thread, preserving padding.
    void presentRegion(CPURenderTarget target) {
        if (storage == staging) copyRows(target, 0, top, bottom);
    }

    /// Releases borrowed output storage when every lane has returned.
    void release() {
        storage = MemorySegment.NULL;
        damage = null;
    }
}
