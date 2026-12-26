package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.CapabilityProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Ordered passes using top-left pixels and UVs. Drivers map to native NDC and depth [0, 1].
@SuppressWarnings("exports")
@NotNullByDefault
public interface GpuCommandEncoder extends CapabilityProvider, AutoCloseable {
    /// Starts a pass targeting a renderable texture.
    void beginRenderPass(GpuTexture target, GpuLoadOp loadOp, GpuViewport viewport);

    /// Restricts subsequent draws in target pixels.
    void setScissor(int x, int y, int width, int height);

    /// Draws contiguous instances with two optional sampled textures and four uniform scalars.
    void drawInstanced(GpuPipelineKind pipeline, GpuBlendState blendState, GpuBuffer instanceBuffer,
                       int instanceOffsetBytes, int instanceCount, int instanceStrideBytes,
                       @Nullable GpuTexture texture0, GpuFilterMode filter0,
                       @Nullable GpuTexture texture1, GpuFilterMode filter1,
                       float u0, float u1, float u2, float u3);

    /// Ends the current pass, making its writes visible to later passes.
    void endRenderPass();

    /// Releases this handle.
    @Override
    void close();
}
