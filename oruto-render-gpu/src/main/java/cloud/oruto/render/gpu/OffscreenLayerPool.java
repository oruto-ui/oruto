package cloud.oruto.render.gpu;

import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;
import java.util.ArrayList;
import org.jetbrains.annotations.NotNullByDefault;

/// Reusable render targets bucketed by visible pixel extent on one ordered queue.
@SuppressWarnings("exports")
@NotNullByDefault
public final class OffscreenLayerPool implements AutoCloseable {
    /// Device owning the attachments.
    private final GpuDevice device;
    /// Deferred cleanup.
    private final ResourceLifecycleTracker tracker;
    /// Targets before the cursor are reserved by the current submission.
    private final ArrayList<GpuTexture> targets = new ArrayList<>();
    /// Number reserved.
    private int used;
    /// Latest submission.
    private long fence;

    /// Borrows the device and its collector.
    public OffscreenLayerPool(GpuDevice device, ResourceLifecycleTracker tracker) {
        this.device = device;
        this.tracker = tracker;
    }

    /// Rounds a nonempty intersection up to a 64-pixel bucket within device limits.
    private int bucket(int value) {
        int max = device.capabilities().maxTextureDimension();
        if (value <= 0 || value > max) throw new IllegalArgumentException("Invalid layer dimension");
        return (int) Math.min(max, (value + 63L) & ~63L);
    }

    /// Borrows an attachment through the end of this frame.
    public GpuTexture acquire(int width, int height) {
        int w = bucket(width), h = bucket(height);
        for (int i = used; i < targets.size(); i++) {
            GpuTexture target = targets.get(i);
            if (target.width() == w && target.height() == h) {
                targets.set(i, targets.get(used));
                targets.set(used++, target);
                return target;
            }
        }
        var target = device.createTexture(new GpuTextureDescriptor(w, h, GpuTextureFormat.RGBA8_UNORM,
                GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask(), "Layer"));
        targets.add(used++, target);
        return target;
    }

    /// Returns frame reservations and trims unused size buckets.
    public void endFrame(long submittedFence) {
        fence = Math.max(fence, submittedFence);
        while (targets.size() > used) tracker.retireOwned(device.primaryQueue(), fence, targets.removeLast()::close);
        used = 0;
    }

    /// Retires every attachment behind its queue fence.
    public void purgeAll() {
        used = 0;
        endFrame(0);
    }

    /// Releases completed allocations.
    @Override
    public void close() {
        purgeAll();
        tracker.collectReclaimable();
    }
}
