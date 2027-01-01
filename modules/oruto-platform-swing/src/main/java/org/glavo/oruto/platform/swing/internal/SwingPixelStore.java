package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import org.glavo.oruto.base.geometry.IntRect;
import org.glavo.oruto.spi.surface.RetainedSoftwareFrameBase;
import org.glavo.oruto.spi.surface.SoftwareFrame;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer premultiplied pixels. Only the front-buffer handoff and Swing blit share a lock.
@NotNullByDefault
public final class SwingPixelStore implements SoftwarePresentCapability, AutoCloseable {
    /// Backing image with direct BGRA access on little-endian machines.
    @NotNullByDefault
    private static final class Buffer {
        /// Image owned by the renderer until publication.
        final BufferedImage image;
        /// Unpacked ARGB words.
        final int[] words;
        /// Writable byte representation.
        final MemorySegment bytes;
        /// Conversion source only on big-endian machines.
        final @Nullable IntBuffer staging;

        /// Allocates an exact physical extent.
        Buffer(int width, int height) {
            image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
            words = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
            if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
                bytes = MemorySegment.ofArray(words);
                staging = null;
            } else {
                var data = ByteBuffer.allocate(Math.multiplyExact(words.length, 4)).order(ByteOrder.LITTLE_ENDIAN);
                bytes = MemorySegment.ofArray(data.array());
                staging = data.asIntBuffer();
            }
        }

        /// Matches both dimensions, including changes that preserve area.
        boolean matches(int width, int height) {
            return image.getWidth() == width && image.getHeight() == height;
        }

        /// Converts only newly drawn rows to native ARGB.
        void convert(IntDamageRegion damage) {
            if (staging == null) return;
            for (var rect : damage.rects()) {
                for (int y = rect.y(); y < rect.bottom(); y++) {
                    int start = y * image.getWidth() + rect.x();
                    staging.get(start, words, start, rect.width());
                }
            }
        }
    }

    /// Physical repaint requests delivered on the EDT.
    private final Consumer<IntRect> repaint;
    /// Last completed image read by Swing.
    private @Nullable Buffer front;
    /// Spare image for asynchronous rendering only.
    private @Nullable Buffer back;
    /// Pixels differing between the two buffers before the next draw.
    private IntDamageRegion previous = IntDamageRegion.EMPTY;
    /// Shared single-writer lease and monotonic sequence tracker.
    private final RetainedSoftwareFrameBase.LeaseState lease = new RetainedSoftwareFrameBase.LeaseState();
    /// Rejects late frames after disposal.
    private volatile boolean closed;

    /// Binds a surface-local repaint callback.
    public SwingPixelStore(Consumer<IntRect> repaint) { this.repaint = repaint; }

    /// Blits while holding the front buffer stable, without waiting for rasterization.
    public synchronized void draw(Graphics graphics, int width, int height) {
        if (front != null) graphics.drawImage(front.image, 0, 0, width, height, null);
    }

    /// Width of the last successful presentation.
    public synchronized int width() { return front == null ? 0 : front.image.getWidth(); }

    /// Height of the last successful presentation.
    public synchronized int height() { return front == null ? 0 : front.image.getHeight(); }

    /// Borrows the displayed image on the EDT, or a separate image on a rendering worker.
    @Override public @Nullable SoftwareFrame acquireFrame(int width, int height) {
        if (width <= 0 || height <= 0) return null;
        boolean inline = EventQueue.isDispatchThread();
        @Nullable Buffer target;
        @Nullable Buffer source;
        long id;
        synchronized (this) {
            if (closed) return null;
            target = inline ? front : back;
            source = inline ? null : front;
            lease.begin(width, height);
            id = lease.pending();
        }
        try {
            // A worker may need a large new image while Swing is still drawing the old one.
            var full = IntDamageRegion.of(new IntRect(0, 0, width, height));
            if (target == null || !target.matches(width, height)) {
                target = new Buffer(width, height);
                previous = full;
            }
            return new Lease(target, source, full, id, inline);
        } catch (RuntimeException | Error failure) {
            synchronized (this) { lease.abort(); }
            throw failure;
        }
    }

    /// One exclusive software write.
    @NotNullByDefault
    private final class Lease implements SoftwareFrame {
        /// Current raster target.
        private final Buffer target;
        /// Retained front image during asynchronous drawing.
        private final @Nullable Buffer source;
        /// Bounds of this submission.
        private final IntDamageRegion full;
        /// Surface-local identity.
        private final long id;
        /// Direct rendering on the EDT.
        private final boolean inline;
        /// Bytes copied from the previous frame.
        private long synced;
        /// Whether the writer submitted this frame.
        private boolean submitted;
        /// Guards against repeated close.
        private boolean released;

        /// Captures the current buffer pair.
        Lease(Buffer target, @Nullable Buffer source, IntDamageRegion full, long id, boolean inline) {
            this.target = target;
            this.source = source;
            this.full = full;
            this.id = id;
            this.inline = inline;
        }

        /// Returns tightly packed BGRA storage.
        @Override public MemorySegment pixels() {
            if (released || submitted) throw new IllegalStateException("Inactive frame");
            return target.bytes;
        }

        /// Physical row width.
        @Override public int width() { return target.image.getWidth(); }
        /// Physical row count.
        @Override public int height() { return target.image.getHeight(); }
        /// Four bytes per pixel.
        @Override public int strideBytes() { return width() * 4; }
        /// The renderer always writes BGRA.
        @Override public boolean bgraOrder() { return true; }
        /// Candidate frame identity.
        @Override public long frameId() { return id; }
        /// Reports actual buffer synchronization cost.
        @Override public long lastSyncedBytes() { return synced; }
        /// Publishes a full image.
        @Override public void present() { submit(null, true); }
        /// Publishes a rectangular update.
        @Override public void present(@Nullable IntRect damage) {
            submit(damage == null ? null : IntDamageRegion.of(damage), false);
        }
        /// Preserves only declared updates from a potentially unrestricted writer.
        @Override public void present(@Nullable IntDamageRegion damage) { submit(damage, false); }
        /// Retains unchanged pixels from earlier incremental submissions.
        @Override public void presentExact(@Nullable IntDamageRegion damage) { submit(damage, true); }

        /// Damage becomes known at submission. Repair the spare outside this draw before swapping.
        private void submit(@Nullable IntDamageRegion damage, boolean exact) {
            if (submitted || released || closed) throw new IllegalStateException("Inactive frame");
            var changed = damage == null ? full : damage.intersect(full.bounds());
            target.convert(changed);
            if (source != null && source.matches(width(), height())) {
                var copy = (exact ? previous : full).subtract(changed);
                for (var rect : copy.rects()) {
                    for (int y = rect.y(); y < rect.bottom(); y++) {
                        int start = y * width() + rect.x();
                        System.arraycopy(source.words, start, target.words, start, rect.width());
                    }
                }
                synced = copy.totalPixels() * 4;
            }
            synchronized (SwingPixelStore.this) {
                if (closed) return;
                back = source;
                front = target;
                previous = changed;
                submitted = true;
            }
            if (!changed.isEmpty()) {
                if (inline) repaint.accept(changed.bounds());
                else EventQueue.invokeLater(() -> {
                    if (!closed) repaint.accept(changed.bounds());
                });
            }
        }

        /// Marks an abandoned back buffer as requiring a full repair.
        @Override public void close() {
            synchronized (SwingPixelStore.this) {
                if (released) return;
                released = true;
                if (submitted) lease.commit();
                else {
                    lease.abort();
                    previous = full;
                }
            }
        }
    }

    /// Retires storage and suppresses late paint notifications.
    @Override public synchronized void close() {
        closed = true;
        front = null;
        back = null;
    }
}
