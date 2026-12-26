package org.glavo.oruto.spi.external;

import org.glavo.oruto.spi.gpu.GpuCommandEncoder;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Callback recording a hardware Z-buffered 3D scene directly into an offscreen color + depth target
/// during the enclosing 2D UI frame submission.
@NotNullByDefault
@SuppressWarnings("exports")
@FunctionalInterface
public interface External3dProducer {
    /// Records 3D render pass commands via {@link org.glavo.oruto.spi.gpu.Gpu3dCapability} into {@code colorTarget}
    /// and {@code depthTarget}.
    void render(GpuDevice device, GpuCommandEncoder encoder, GpuTexture colorTarget, GpuTexture depthTarget);

    /// Releases any cached GPU resources associated with the specified device generation on the render thread.
    default void releaseDeviceResources(long deviceGeneration) {}
}
