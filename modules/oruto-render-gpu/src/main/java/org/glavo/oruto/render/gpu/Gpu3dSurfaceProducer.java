package org.glavo.oruto.render.gpu;

import org.glavo.oruto.spi.gpu.GpuCommandEncoder;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Callback rendering a hardware Z-buffered 3D scene directly into an offscreen color + depth target
/// during the same {@link GpuCommandEncoder} submission as the enclosing 2D UI frame.
@SuppressWarnings("exports")
@NotNullByDefault
@FunctionalInterface
public interface Gpu3dSurfaceProducer {
    /// Records 3D render pass commands via {@link org.glavo.oruto.spi.gpu.Gpu3dCapability} into {@code colorTarget}
    /// and {@code depthTarget}.
    void render(GpuDevice device, GpuCommandEncoder encoder, GpuTexture colorTarget, GpuTexture depthTarget);
}
