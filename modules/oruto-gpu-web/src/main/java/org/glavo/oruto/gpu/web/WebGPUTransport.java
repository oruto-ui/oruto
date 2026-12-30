package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Ordered delivery of one canvas's GPU batches. A transport may serve successive device generations.
@NotNullByDefault
public interface WebGPUTransport {
    /// The only surface for which this transport accepts swapchains.
    Surface surface();

    /// Routing identifier written to the packet header.
    default long surfaceId() { return surface().surfaceId(); }

    /// Whether to keep upload mirrors to reduce traffic across a network connection.
    default boolean incrementalUploads() { return true; }

    /// Returns false while the consumer has too many outstanding frames.
    boolean acquire(WebGPUDevice device);

    /// Delivers an immutable GPU_BATCH packet. Report completion with {@link WebGPUDevice#complete(long)}.
    void send(WebGPUDevice device, long fence, byte @Unmodifiable [] packet);

    /// Called when an allocation exceeds the negotiated texture limit.
    default void unsupported(WebGPUDevice device) {}

    /// Retires this generation's resources without affecting a replacement device.
    void release(WebGPUDevice device);
}
