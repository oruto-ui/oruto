package org.glavo.oruto.render.gpu.internal;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable render targets bucketed by visible pixel extent on one ordered queue.
@NotNullByDefault
public final class OffscreenLayerPool implements AutoCloseable {
    /// Tracks occupancy and last-used frame for one pooled attachment.
    @NotNullByDefault
    private static final class Entry {
        /// Pooled GPU texture.
        final GPUTexture texture;
        /// True while leased to an active pass in the current frame.
        boolean busy;
        /// Frame index in which this attachment was most recently acquired.
        long lastFrame;

        /// Wraps a newly allocated attachment as busy in the specified frame.
        Entry(GPUTexture texture, boolean busy, long lastFrame) {
            this.texture = texture;
            this.busy = busy;
            this.lastFrame = lastFrame;
        }
    }

    /// Device owning the attachments.
    private final GPUDevice device;
    /// Deferred cleanup.
    private final ResourceLifecycleTracker tracker;
    /// All live pooled attachments across every size bucket used recently.
    private final ArrayList<Entry> entries = new ArrayList<>();
    /// Current frame counter used to trim only buckets unused in the finished frame.
    private long frame;
    /// Latest submission.
    private long fence;

    /// Borrows the device and its collector.
    public OffscreenLayerPool(GPUDevice device, ResourceLifecycleTracker tracker) {
        this.device = device;
        this.tracker = tracker;
    }

    /// Rounds a nonempty intersection up to a 64-pixel bucket within device limits.
    private int bucket(int value) {
        int max = device.capabilities().maxTextureDimension();
        if (value <= 0 || value > max) throw new IllegalArgumentException("Invalid layer dimension");
        return (int) Math.min(max, (value + 63L) & ~63L);
    }

    /// Borrows an RGBA8 attachment through release or the end of this frame.
    public GPUTexture acquire(int width, int height) {
        return acquire(width, height, GPUTextureFormat.RGBA8_UNORM);
    }

    /// Borrows an attachment of the requested format through release or the end of this frame.
    public GPUTexture acquire(int width, int height, GPUTextureFormat format) {
        int w = bucket(width), h = bucket(height);
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (!entry.busy && entry.texture.width() == w && entry.texture.height() == h
                    && entry.texture.format() == format) {
                entry.busy = true;
                entry.lastFrame = frame;
                return entry.texture;
            }
        }
        var target = device.createTexture(new GPUTextureDescriptor(w, h, format,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(),
                format == GPUTextureFormat.RGBA16_FLOAT ? "Layer FP16" : "Layer"));
        entries.add(new Entry(target, true, frame));
        return target;
    }

    /// Returns a completed intermediate attachment for immediate reuse later in the same frame.
    public void release(GPUTexture texture) {
        for (int i = 0; i < entries.size(); i++) {
            Entry entry = entries.get(i);
            if (entry.texture == texture) {
                entry.busy = false;
                return;
            }
        }
    }

    /// Grace period in frames before retiring an unused pooled attachment bucket.
    private static final long IDLE_GRACE_FRAMES = 16;

    /// Returns frame reservations and trims size buckets unused for at least {@link #IDLE_GRACE_FRAMES} frames.
    public void endFrame(long submittedFence) {
        fence = Math.max(fence, submittedFence);
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry entry = entries.get(i);
            entry.busy = false;
            if (frame - entry.lastFrame >= IDLE_GRACE_FRAMES) {
                entries.remove(i);
                tracker.retireOwned(device.primaryQueue(), fence, entry.texture::close);
            }
        }
        frame++;
    }

    /// Retires every attachment behind its queue fence.
    public void purgeAll() {
        for (int i = entries.size() - 1; i >= 0; i--) {
            tracker.retireOwned(device.primaryQueue(), fence, entries.get(i).texture::close);
        }
        entries.clear();
        frame++;
    }

    /// Releases completed allocations.
    @Override
    public void close() {
        purgeAll();
        tracker.collectReclaimable();
    }
}
