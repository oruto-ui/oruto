package cloud.oruto.spi.external;

import cloud.oruto.spi.gpu.GpuCommandEncoder;
import cloud.oruto.spi.gpu.GpuDevice;
import cloud.oruto.spi.gpu.GpuTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Callback recording a hardware Z-buffered 3D scene directly into an offscreen color + depth target
/// during the enclosing 2D UI frame submission.
@NotNullByDefault
@SuppressWarnings("exports")
@FunctionalInterface
public interface External3dProducer {
    /// Records 3D render pass commands via {@link cloud.oruto.spi.gpu.Gpu3dCapability} into {@code colorTarget}
    /// and {@code depthTarget}.
    void render(GpuDevice device, GpuCommandEncoder encoder, GpuTexture colorTarget, GpuTexture depthTarget);

    /// Releases any cached GPU resources associated with the specified device generation on the render thread.
    default void releaseDeviceResources(long deviceGeneration) {}
}
