package org.glavo.oruto.render.gpu;

import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Callback rendering a hardware Z-buffered 3D scene directly into an offscreen color + depth target
/// during the same {@link GPUCommandEncoder} submission as the enclosing 2D UI frame.
@NotNullByDefault
@FunctionalInterface
public interface GPU3DSurfaceProducer {
    /// Records 3D render pass commands via {@link org.glavo.oruto.spi.gpu.GPU3DCapability} into {@code colorTarget}
    /// and {@code depthTarget}.
    void render(GPUDevice device, GPUCommandEncoder encoder, GPUTexture colorTarget, GPUTexture depthTarget);
}
