package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.CapabilityProvider;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;

/// One GPU generation. Drivers map top-left pixel and UV coordinates to native NDC and depth [0, 1].
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuDevice extends CapabilityProvider, AutoCloseable {
    /// Unique lifetime of the adapter connection.
    long deviceGeneration();

    /// Submission queue of this device generation.
    QueueKey primaryQueue();

    /// Stable adapter information.
    GpuCapabilities capabilities();

    /// Allocates a caller-owned buffer.
    GpuBuffer createBuffer(GpuBufferDescriptor descriptor);

    /// Allocates a caller-owned texture.
    GpuTexture createTexture(GpuTextureDescriptor descriptor);

    /// Creates a presentation queue for a borrowed surface.
    GpuSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing);

    /// Starts an encoder that the caller closes after submission or cancellation.
    GpuCommandEncoder beginFrame();

    /// Submits ordered work and returns a strictly increasing fence.
    long submit(GpuCommandEncoder encoder);

    /// Greatest completed primary queue fence.
    long completedFence();

    /// Whether the generation is permanently invalid.
    boolean isLost();

    /// Releases this handle.
    @Override
    void close();
}
