package org.glavo.oruto.spi.external;

import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Callback recording a hardware Z-buffered 3D scene directly into an offscreen color + depth target
/// during the enclosing 2D UI frame submission.
@NotNullByDefault
@FunctionalInterface
public interface External3DProducer {
    /// Records 3D render pass commands via {@link org.glavo.oruto.spi.gpu.GPU3DCapability} into {@code colorTarget}
    /// and {@code depthTarget}.
    void render(GPUDevice device, GPUCommandEncoder encoder, GPUTexture colorTarget, GPUTexture depthTarget);

    /// Releases any cached GPU resources associated with the specified device generation on the render thread.
    default void releaseDeviceResources(long deviceGeneration) {}
}
