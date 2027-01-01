package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.SurfaceRotation;
import java.lang.foreign.*;
import java.lang.invoke.MethodHandles;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static org.glavo.oruto.platform.kms.internal.KMSLayouts.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Serializes both presentation paths and releases old scanout storage only after a flip.
@NotNullByDefault
final class KMSScanout implements AutoCloseable {
    /// Native controller and saved state.
    final KMSDisplay display;
    /// Optional atomic hardware plane composition capability.
    final KMSPlaneComposition planeComposition;
    /// Optional EGL target.
    final @Nullable GBMBridge gbm;
    /// Physical horizontal extent.
    final int width;
    /// Physical vertical extent.
    final int height;
    /// Active DRM descriptor.
    private final int fd;
    /// Selected controller.
    private final int crtc;
    /// libdrm callback table.
    private final MemorySegment events;
    /// Backpressure wait descriptor.
    private final MemorySegment pollfd;
    /// Native errno scratch.
    private final MemorySegment errno;
    /// Lazy double buffer storage.
    private final List<KMSDumbBuffer> buffers = new ArrayList<>(2);
    /// Current scanout registration.
    private int front;
    /// Current GBM lock, or NULL for software.
    private MemorySegment frontBo = NULL;
    /// Queued framebuffer.
    private int next;
    /// Queued GBM lock.
    private MemorySegment nextBo = NULL;
    /// Unique event cookie for the current flip.
    private long serial;
    /// Cookie received by the most recent callback.
    private long completed;
    /// Actual CPU copy traffic during the last submission.
    private long syncedBytes;
    /// Whether scanout is permitted.
    private boolean active = true;
    /// Available cursor image, if supported.
    private @Nullable KMSDumbBuffer cursor;
    /// Requested cursor visibility.
    private boolean visible = true;
    /// Whether the hardware cursor is currently attached.
    private boolean attached;
    /// Whether the driver rejected cursor planes.
    private boolean unsupported;
    /// Cursor horizontal position.
    private int x;
    /// Cursor vertical position.
    private int y;
    /// Retirement guard.
    private boolean closed;

    /// Initializes the event context before allocating any native scanout resources.
    KMSScanout(Arena arena, KMSDisplay display) {
        this.display = display;
        fd = display.fd;
        crtc = display.selection.crtc();
        width = display.selection.mode().width();
        height = display.selection.mode().height();
        x = width / 2;
        y = height / 2;
        events = arena.allocate(EVENTS);
        events.set(JAVA_INT, 0, 2);
        events.set(ADDRESS, 16, callback(arena, MethodHandles.lookup(), this, "flipped", FLIP));
        pollfd = arena.allocate(POLL);
        pollfd.set(JAVA_INT, 0, fd);
        pollfd.set(JAVA_SHORT, 4, (short) 1);
        errno = arena.allocate(Linker.Option.captureStateLayout());
        gbm = display.rotation == SurfaceRotation.DEGREES_0 ? GBMBridge.create(fd, width, height) : null;
        planeComposition = new KMSPlaneComposition(fd, crtc, display.planeDiscovery);
    }

    /// Records completion without reentering the native library from an upcall.
    private void flipped(int file, int sequence, int seconds, int micros, MemorySegment cookie) {
        try { completed = cookie.address(); } catch (Throwable ignored) { /* Never unwind through C. */ }
    }

    /// Whether both front and queued storage are busy.
    synchronized boolean pending() { return next != 0; }

    /// Drains an event if another thread has not already handled it.
    synchronized void dispatch() {
        if (!closed && next != 0 && waitReadable(errno, pollfd, 1, 0)) drain();
    }

    /// Processes a readable DRM descriptor.
    private void drain() {
        if (drmHandleEvent.result(fd, events) != 0) throw new IllegalStateException("DRM event read failed");
        if (completed == serial) advance();
    }

    /// Bounds backpressure if the display disappears during a flip.
    private void awaitFlip() {
        while (next != 0) {
            if (!waitReadable(errno, pollfd, 1, 1500)) throw new IllegalStateException("DRM flip timed out");
            drain();
        }
    }

    /// Leases a non-scanning buffer without copying pixels that may be overwritten.
    synchronized KMSDumbBuffer acquire() {
        if (closed || !active) throw new IllegalStateException("Inactive scanout");
        awaitFlip();
        for (var buffer : buffers) if (buffer.fb != front) return buffer;
        var buffer = new KMSDumbBuffer(fd, width, height, false);
        if (front != 0) buffer.pending = IntDamageRegion.of(new IntRect(0, 0, width, height));
        buffers.add(buffer);
        return buffer;
    }

    /// Synchronizes the back buffer immediately before submitting its framebuffer.
    synchronized void present(KMSDumbBuffer buffer, @Nullable IntDamageRegion dirty) {
        syncedBytes = 0;
        if (closed || !active) return;
        awaitFlip();
        var bounds = new IntRect(0, 0, width, height);
        var repaint = dirty == null ? IntDamageRegion.of(bounds) : dirty.intersect(bounds);
        if (front != 0 && repaint.isEmpty()) return;
        @Nullable KMSDumbBuffer other = buffers.size() < 2 ? null
                : buffer == buffers.getFirst() ? buffers.getLast() : buffers.getFirst();
        var pending = IntDamageRegion.EMPTY;
        if (other != null && other.fb == front) {
            var result = KMSBufferSync.prepare(other.pixels, other.pitch, other.pending,
                    buffer.pixels, buffer.pitch, buffer.pending, bounds, repaint);
            syncedBytes = result.copiedBytes();
            pending = result.frontPending();
        } else if (other != null) pending = other.pending.unionBounded(repaint);
        submit(buffer.fb, NULL);
        buffer.pending = IntDamageRegion.EMPTY;
        if (other != null) other.pending = pending;
    }

    /// Bytes copied during the last software presentation.
    synchronized long lastSyncedBytes() { return syncedBytes; }

    /// Locks the just-swapped BO until a later flip replaces it.
    synchronized void swap() {
        if (closed || !active || gbm == null) return;
        awaitFlip();
        var bo = gbm_surface_lock_front_buffer.pointer(gbm.surface);
        if (bo.address() == 0) throw new IllegalStateException("Cannot lock GBM front buffer");
        try {
            submit(gbm.framebuffer(bo), bo);
        } catch (RuntimeException | Error failure) {
            release(bo);
            throw failure;
        }
    }

    /// Uses a synchronous modeset for initial scanout or drivers without page flips.
    private void submit(int fb, MemorySegment bo) {
        boolean queued = front != 0 && drmModePageFlip.result(fd, crtc, fb, 1, MemorySegment.ofAddress(++serial)) == 0;
        if (!queued) display.show(fb);
        next = fb;
        nextBo = bo;
        if (!queued) {
            advance();
            updateCursor();
        }
    }

    /// Retires the previous front buffer and releases any atomic auxiliary FBs replaced by this flip.
    private void advance() {
        release(frontBo);
        front = next;
        frontBo = nextBo;
        next = 0;
        nextBo = NULL;
        planeComposition.onFlipCompleted(completed);
    }

    /// Unlocks a hardware buffer, ignoring the CPU sentinel.
    private void release(MemorySegment bo) {
        if (bo.address() != 0 && gbm != null) gbm_surface_release_buffer.run(gbm.surface, bo);
    }

    /// Moves the cursor plane in physical coordinates.
    synchronized void move(int px, int py) {
        x = Math.clamp(px, 0, width - 1);
        y = Math.clamp(py, 0, height - 1);
        if (attached) drmModeMoveCursor.result(fd, crtc, x, y);
    }

    /// Requests or hides the optional arrow plane.
    synchronized void cursor(boolean show) {
        visible = show;
        updateCursor();
    }

    /// Tries a conventional 64-pixel ARGB plane once per session.
    private void updateCursor() {
        if (!active || closed || !visible || front == 0 || unsupported) {
            if (attached) drmModeSetCursor.result(fd, crtc, 0, 0, 0);
            attached = false;
            return;
        }
        if (cursor == null) {
            try {
                cursor = new KMSDumbBuffer(fd, 64, 64, true);
                cursor.pixels.fill((byte) 0);
                for (int row = 0; row < 21; row++) {
                    for (int col = 0; col <= row / 2; col++) {
                        boolean edge = col == 0 || col == row / 2 || row == 20;
                        cursor.pixels.set(JAVA_INT, (long) row * cursor.pitch + col * 4L, edge ? 0xff000000 : -1);
                    }
                }
            } catch (IllegalStateException unavailable) {
                unsupported = true;
                return;
            }
        }
        attached = drmModeSetCursor.result(fd, crtc, cursor.handle, 64, 64) == 0;
        unsupported = !attached;
        move(x, y);
    }

    /// Restores the console while the seat is still authorized.
    synchronized void pause() {
        if (!active) {
            display.restore();
            return;
        }
        active = false;
        // A pending flip must settle before changing the controller route.
        try {
            awaitFlip();
        } finally {
            updateCursor();
            display.restore();
        }
    }

    /// Reinstalls the last completed frame after a VT switch.
    synchronized void resume() {
        if (closed || active) return;
        if (front != 0) display.show(front);
        active = true;
        updateCursor();
    }

    /// Detaches EGL-owned storage before EGL destroys the window surface.
    synchronized void retireGPU() {
        if (closed || gbm == null) return;
        awaitFlip();
        if (frontBo.address() != 0) {
            boolean running = active;
            pause();
            release(frontBo);
            frontBo = NULL;
            front = 0;
            active = running;
        }
        gbm.retire();
    }

    /// Retires the current generation while retaining the native display and window.
    synchronized void hibernate() {
        pause();
        retireGPU();
        retireSoftware();
    }

    /// Releases idle software buffers and the cursor plane.
    private void retireSoftware() {
        for (var buffer : buffers) buffer.close();
        buffers.clear();
        if (cursor != null) cursor.close();
        cursor = null;
        front = 0;
        syncedBytes = 0;
    }

    /// Restores before removing any registration or GBM lock.
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        try {
            pause();
        } finally {
            planeComposition.close();
            release(frontBo);
            release(nextBo);
            retireSoftware();
            if (gbm != null) gbm.close();
        }
    }
}
