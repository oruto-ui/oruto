package org.glavo.oruto.platform.android.internal;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Retains RGBA staging pixels and serializes software leases with native window changes.
@NotNullByDefault
final class AndroidSoftwarePresenter extends RetainedSoftwareFrameBase {
    /// Current native window, dimensions and lifecycle.
    private final AndroidWindowSurface surface;
    /// Native window buffer operations.
    private final AndroidNativeOps ops;
    /// Whether `ANativeWindow_setBuffersGeometry` succeeded for the current window and size.
    private boolean buffersConfigured;
    /// Retained CPU staging buffer preserving undamaged pixels across partial updates.
    private byte @Nullable [] stagingBytes;
    /// Segment view over [stagingBytes].
    private @Nullable MemorySegment stagingSegment;
    /// Current exclusive software frame lease.
    private @Nullable Frame currentWriter;
    /// Total frames successfully posted via software fallback.
    private long softwareFrameCount;

    /// Binds the software path to the lifetime of a primary surface.
    AndroidSoftwarePresenter(AndroidWindowSurface surface, AndroidNativeOps ops) {
        this.surface = surface;
        this.ops = ops;
    }

    /// Forces the next submitted frame to reconfigure and repaint the whole buffer.
    synchronized void invalidateGeometry() {
        buffersConfigured = false;
    }

    /// Releases retained pixels after the frame pump has hibernated.
    synchronized void discardBuffers() {
        stagingBytes = null;
        stagingSegment = null;
        buffersConfigured = false;
    }

    /// Leases the retained RGBA8 staging buffer for CPU rendering and submission via `ANativeWindow_lock`.
    synchronized @Nullable SoftwareFrame acquireFrame(int physicalWidth, int physicalHeight) {
        if (currentWriter != null || surface.lifecycleState() != SurfaceLifecycleState.ACTIVE || surface.nativeHandle() == 0) {
            return null;
        }
        var size = surface.metrics().physicalSize();
        if (physicalWidth <= 0 || physicalHeight <= 0
                || physicalWidth != size.width() || physicalHeight != size.height()) {
            return null;
        }
        int byteSize = Math.multiplyExact(Math.multiplyExact(physicalWidth, 4), physicalHeight);
        if (stagingBytes == null || stagingBytes.length != byteSize) {
            stagingBytes = new byte[byteSize];
            stagingSegment = MemorySegment.ofArray(stagingBytes);
        }
        beginLease(physicalWidth, physicalHeight);
        currentWriter = new Frame(Objects.requireNonNull(stagingSegment), physicalWidth, physicalHeight, pendingSequence());
        return currentWriter;
    }

    /// Total frames submitted through the software presentation path.
    synchronized long softwareFrameCount() {
        return softwareFrameCount;
    }

    /// Exclusive staging lease copying damaged rows into a locked `ANativeWindow_Buffer`.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Writable staging pixels.
        private final MemorySegment pixels;
        /// Physical frame width.
        private final int width;
        /// Physical frame height.
        private final int height;
        /// Surface-local submission identifier.
        private final long frameId;
        /// Bytes copied into the locked native window buffer.
        private long syncedBytes;
        /// Prevents duplicate submissions.
        private boolean submitted;

        /// Wraps one staging buffer lease.
        Frame(MemorySegment pixels, int width, int height, long frameId) {
            this.pixels = pixels;
            this.width = width;
            this.height = height;
            this.frameId = frameId;
        }

        /// Top-down RGBA8 staging pixels.
        @Override public MemorySegment pixels() { return pixels; }
        /// Physical width in pixels.
        @Override public int width() { return width; }
        /// Physical height in pixels.
        @Override public int height() { return height; }
        /// Staging row stride in bytes (`width * 4`).
        @Override public int strideBytes() { return width * 4; }
        /// Android `WINDOW_FORMAT_RGBA_8888` uses RGBA byte order.
        @Override public boolean bgraOrder() { return false; }
        /// Lease identifier.
        @Override public long frameId() { return frameId; }
        /// Bytes copied during the last submission.
        @Override public long lastSyncedBytes() { return syncedBytes; }
        /// Submits full surface damage.
        @Override public void present() { present((IntRect) null); }
        /// Submits a single damage rectangle.
        @Override public void present(@Nullable IntRect physicalDamage) {
            present(physicalDamage == null ? null : IntDamageRegion.of(physicalDamage));
        }

        /// Locks the native window buffer, copies rows using `stridePixels * 4` bytes, and unlocks/posts.
        @Override
        public void present(@Nullable IntDamageRegion physicalDamage) {
            synchronized (AndroidSoftwarePresenter.this) {
                if (submitted || currentWriter != this) {
                    throw new IllegalStateException("Inactive software frame");
                }
                submitted = true;
                if (physicalDamage != null && physicalDamage.isEmpty()) {
                    syncedBytes = 0L;
                    return;
                }
                long windowPtr = surface.nativeHandle();
                if (surface.lifecycleState() != SurfaceLifecycleState.ACTIVE || windowPtr == 0) {
                    syncedBytes = 0L;
                    return;
                }
                boolean initialFrame = !buffersConfigured;
                if (initialFrame) {
                    int rc = ops.nativeWindowSetBuffersGeometry(
                            windowPtr, width, height, AndroidNDK.WINDOW_FORMAT_RGBA_8888);
                    if (rc != 0) {
                        ops.log(AndroidNDK.ANDROID_LOG_WARN, "OrutoAndroid",
                                "ANativeWindow_setBuffersGeometry failed: " + rc);
                        syncedBytes = 0L;
                        return;
                    }
                    buffersConfigured = true;
                }
                @Nullable IntRect requestedDirty = initialFrame || physicalDamage == null
                        ? null : physicalDamage.bounds();
                @Nullable var locked = ops.nativeWindowLock(windowPtr, requestedDirty);
                if (locked == null) {
                    syncedBytes = 0L;
                    return;
                }
                try {
                    int copyW = Math.min(width, locked.width());
                    int copyH = Math.min(height, locked.height());
                    if (locked.stridePixels() < locked.width() || copyW <= 0 || copyH <= 0) {
                        syncedBytes = 0L;
                        return;
                    }
                    var dirty = locked.dirtyBounds();
                    int left = Math.clamp(dirty.x(), 0, copyW);
                    int top = Math.clamp(dirty.y(), 0, copyH);
                    int right = Math.clamp((long) dirty.x() + dirty.width(), left, copyW);
                    int bottom = Math.clamp((long) dirty.y() + dirty.height(), top, copyH);
                    long srcRowStrideBytes = (long) width * 4L;
                    // Android ANativeWindow_Buffer.stride is in PIXELS, not bytes.
                    long dstRowStrideBytes = Math.multiplyExact((long) locked.stridePixels(), 4L);
                    long copyRowBytes = (long) (right - left) * 4L;
                    if (copyRowBytes > 0L && bottom > top) {
                        long xOffsetBytes = (long) left * 4L;
                        for (int y = top; y < bottom; y++) {
                            long srcOffset = y * srcRowStrideBytes + xOffsetBytes;
                            long dstOffset = y * dstRowStrideBytes + xOffsetBytes;
                            MemorySegment.copy(pixels, srcOffset, locked.bits(), dstOffset, copyRowBytes);
                        }
                        syncedBytes = copyRowBytes * (bottom - top);
                        softwareFrameCount++;
                    } else {
                        syncedBytes = 0L;
                    }
                } finally {
                    ops.nativeWindowUnlockAndPost(windowPtr);
                }
            }
        }

        /// Releases the exclusive software writer slot.
        @Override
        public void close() {
            synchronized (AndroidSoftwarePresenter.this) {
                if (currentWriter == this) {
                    currentWriter = null;
                    if (submitted) commitLease();
                    else abortLease();
                }
            }
        }
    }
}
