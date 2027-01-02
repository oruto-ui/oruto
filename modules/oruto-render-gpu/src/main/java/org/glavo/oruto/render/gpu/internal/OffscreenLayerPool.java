package org.glavo.oruto.render.gpu.internal;

import org.glavo.oruto.render.gpu.graph.RGTransientPool;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable render targets bucketed by visible pixel extent on one ordered queue,
/// backed by a shared {@link RGTransientPool}.
@NotNullByDefault
public final class OffscreenLayerPool implements AutoCloseable {
    /// Grace period in frames before retiring an unused pooled attachment bucket.
    private static final long IDLE_GRACE_FRAMES = RGTransientPool.DEFAULT_IDLE_GRACE_FRAMES;
    /// Default usage mask for offscreen render targets.
    private static final int LAYER_USAGE_MASK =
            GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask();

    /// Device owning the attachments.
    private final GPUDevice device;
    /// Shared transient texture pool providing bucketing reuse, idle sweeping, and hibernation.
    private final RGTransientPool transientPool;

    /// Borrows the device and its collector.
    public OffscreenLayerPool(GPUDevice device, ResourceLifecycleTracker tracker) {
        this.device = device;
        this.transientPool = new RGTransientPool(device, tracker, IDLE_GRACE_FRAMES);
    }

    /// Returns the backing transient pool shared with the frame render graph.
    public RGTransientPool transientPool() {
        return transientPool;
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
        return transientPool.acquireDirect(
                w,
                h,
                format,
                LAYER_USAGE_MASK,
                format == GPUTextureFormat.RGBA16_FLOAT ? "Layer FP16" : "Layer"
        );
    }

    /// Returns a completed intermediate attachment for immediate reuse later in the same frame.
    public void release(GPUTexture texture) {
        transientPool.releaseDirect(texture);
    }

    /// Returns frame reservations and trims size buckets unused for at least {@link #IDLE_GRACE_FRAMES} frames.
    public void endFrame(long submittedFence) {
        transientPool.endFrame(submittedFence);
    }

    /// Immediately drops all pooled attachments so pool VRAM returns to {@code 0 B}.
    public void hibernate() {
        transientPool.hibernate();
    }

    /// Retires every attachment behind its queue fence.
    public void purgeAll() {
        transientPool.hibernate();
    }

    /// Releases completed allocations.
    @Override
    public void close() {
        transientPool.close();
    }
}
