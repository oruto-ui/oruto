package org.glavo.oruto.platform.win32.internal;

import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Reuses one top-down BGRA bitmap per window and preserves undamaged pixels between frames.
@NotNullByDefault
final class DIBPresenter implements SoftwarePresentCapability, AutoCloseable {
    /// Window owning the destination DC.
    private final Win32Surface window;
    /// Current reusable bitmap.
    private @Nullable Bitmap bitmap;
    /// Exclusive writable frame.
    private @Nullable Frame acquired;
    /// Shared single-writer lease and monotonic sequence tracker.
    private final RetainedSoftwareFrameBase.LeaseState lease = new RetainedSoftwareFrameBase.LeaseState();
    /// True when the most recently presented frame covered the entire bitmap extent.
    private boolean lastPresentFull;
    /// True after the destination has been retired.
    private boolean closed;

    /// Defers allocation until the first positive extent.
    DIBPresenter(Win32Surface window) {
        this.window = window;
    }

    /// Acquires an exclusive write lease. The render thread does not hold a lock while rasterizing.
    @Override
    public synchronized @Nullable SoftwareFrame acquireFrame(int width, int height) {
        if (closed || window.lifecycleState() != SurfaceLifecycleState.ACTIVE
                || acquired != null || width <= 0 || height <= 0) return null;
        Math.multiplyExact(width, 4);
        if (bitmap == null || bitmap.width != width || bitmap.height != height) {
            disposeBitmap();
            bitmap = new Bitmap(window.presentationHandle(), width, height);
        }
        lease.begin(width, height);
        acquired = new Frame(bitmap, lease.pending());
        return acquired;
    }

    /// Repaints exposed pixels unless a concurrent frame will replace them.
    synchronized void repaint(MemorySegment dc) {
        if (acquired == null && bitmap != null) bitmap.blit(dc, window.presentationHandle(), 0, 0, bitmap.width, bitmap.height);
    }

    /// Monotonic count of frames committed on this surface.
    synchronized long sequence() {
        return lease.sequence();
    }

    /// True when the last presented commit updated the full drawable surface.
    synchronized boolean lastPresentFull() {
        return lastPresentFull;
    }

    /// Retires the DC immediately or when the last active writer returns its lease.
    @Override
    public synchronized void close() {
        closed = true;
        if (acquired == null) disposeBitmap();
    }

    /// Discards the retained frame when the current writer has finished.
    synchronized void hibernate() {
        if (acquired == null) disposeBitmap();
        else acquired.retired = true;
    }

    /// Whether a native DIB is still retained.
    synchronized boolean hasStorage() {
        return bitmap != null;
    }

    /// Releases an unused allocation.
    private void disposeBitmap() {
        lastPresentFull = false;
        if (bitmap != null) {
            bitmap.close();
            bitmap = null;
        }
    }

    /// GDI-owned storage with an independent memory DC.
    @NotNullByDefault
    private static final class Bitmap implements AutoCloseable {
        /// Width in physical pixels.
        final int width;
        /// Height in physical pixels.
        final int height;
        /// Writable section address.
        final MemorySegment bits;
        /// Compatible memory DC.
        final MemorySegment dc;
        /// Selected DIB.
        final MemorySegment handle;
        /// Original bitmap to restore before deletion.
        final MemorySegment previous;

        /// Allocates a 32-bit BI_RGB section with top-to-bottom rows.
        Bitmap(MemorySegment hwnd, int width, int height) {
            this.width = width;
            this.height = height;
            var destination = GetDC.handle(hwnd);
            try (var temp = Arena.ofConfined()) {
                var info = temp.allocate(44, 4);
                info.set(JAVA_INT, 0, 40);
                info.set(JAVA_INT, 4, width);
                info.set(JAVA_INT, 8, -height);
                info.set(JAVA_SHORT, 12, (short) 1);
                info.set(JAVA_SHORT, 14, (short) 32);
                var address = temp.allocate(ADDRESS);
                dc = CreateCompatibleDC.handle(destination);
                try {
                    handle = CreateDIBSection.handle(destination, info, 0, address, NULL, 0);
                    try {
                        bits = address.get(ADDRESS, 0);
                        previous = SelectObject.handle(dc, handle);
                    } catch (Throwable failure) {
                        DeleteObject.check(handle);
                        throw failure;
                    }
                } catch (Throwable failure) {
                    DeleteDC.check(dc);
                    throw failure;
                }
            } finally {
                ReleaseDC.check(hwnd, destination);
            }
        }

        /// Completes all GDI access before returning the writable DIB to Java.
        void blit(MemorySegment destination, MemorySegment hwnd, int x, int y, int w, int h) {
            if (w <= 0 || h <= 0) return;
            // A hidden HWND can have no drawable DC region. Its DIB remains valid for WM_PAINT.
            int copied = BitBlt.number(destination, x, y, w, h, dc, x, y, 0x00CC0020);
            GdiFlush.check();
            if (copied == 0 && IsWindowVisible.number(hwnd) != 0) {
                try (var temp = Arena.ofConfined()) {
                    if (GetClipBox.number(destination, temp.allocate(16, 4)) != 1) {
                        throw new IllegalStateException("BitBlt failed on a drawable window");
                    }
                }
            }
        }

        /// Releases the section only after deselecting it.
        @Override
        public void close() {
            try {
                SelectObject.handle(dc, previous);
            } finally {
                DeleteDC.check(dc);
                DeleteObject.check(handle);
            }
        }
    }

    /// Frame-local scope invalidates every borrowed pixel view on return.
    @NotNullByDefault
    private final class Frame implements SoftwareFrame {
        /// Allocation held by this lease.
        private final Bitmap buffer;
        /// Lease sequence.
        private final long id;
        /// Each lease belongs to the acquiring thread, either the UI writer or a render worker.
        private final Arena scope = Arena.ofConfined();
        /// Bounded writable view of the native section.
        private final MemorySegment pixels;
        /// Rejects duplicate submissions.
        private boolean submitted;
        /// Prevents a pre-hibernation writer from restoring stale pixels.
        private boolean retired;

        /// Bounds the DIB memory to the dimensions passed to CreateDIBSection.
        @SuppressWarnings("restricted")
        Frame(Bitmap buffer, long id) {
            this.buffer = buffer;
            this.id = id;
            pixels = buffer.bits.reinterpret((long) strideBytes() * height(), scope, null);
        }

        /// Writable BGRA pixels while this frame remains open.
        @Override
        public MemorySegment pixels() {
            return pixels;
        }

        /// Physical row width.
        @Override
        public int width() {
            return buffer.width;
        }

        /// Physical row count.
        @Override
        public int height() {
            return buffer.height;
        }

        /// Tight DWORD-aligned byte stride.
        @Override
        public int strideBytes() {
            return buffer.width * 4;
        }

        /// Win32 stores blue first.
        @Override
        public boolean bgraOrder() {
            return true;
        }

        /// Per-window frame number.
        @Override
        public long frameId() {
            return id;
        }

        /// Copies to the window DC on the presenting thread.
        @Override
        public void present() {
            present((IntRect) null);
        }

        /// Copies only the clamped dirty rectangle to the window DC, or the full frame when null.
        @Override
        public void present(@Nullable IntRect physicalDamage) {
            synchronized (DIBPresenter.this) {
                if (closed || acquired != this || submitted) throw new IllegalStateException("Inactive frame");
                submitted = true;
                if (retired) return;
                int x = 0, y = 0, w = buffer.width, h = buffer.height;
                if (physicalDamage != null) {
                    var clamped = physicalDamage.intersect(new IntRect(0, 0, buffer.width, buffer.height));
                    if (clamped.isEmpty()) return;
                    x = clamped.x();
                    y = clamped.y();
                    w = clamped.width();
                    h = clamped.height();
                }
                var dc = GetDC.handle(window.presentationHandle());
                try {
                    buffer.blit(dc, window.presentationHandle(), x, y, w, h);
                    lastPresentFull = physicalDamage == null
                            || (x == 0 && y == 0 && w == buffer.width && h == buffer.height);
                } finally {
                    ReleaseDC.check(window.presentationHandle(), dc);
                }
            }
        }

        /// Ends a presented or abandoned frame.
        @Override
        public void close() {
            synchronized (DIBPresenter.this) {
                if (acquired != this) return;
                scope.close();
                acquired = null;
                if (submitted) lease.commit();
                else lease.abort();
                if (closed || retired) disposeBitmap();
            }
        }
    }
}
