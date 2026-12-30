package org.glavo.oruto.spi.gpu;

import org.glavo.oruto.spi.CapabilityProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Ordered passes using top-left pixels and UVs. Drivers map to native NDC and depth [0, 1].
@NotNullByDefault
public interface GPUCommandEncoder extends CapabilityProvider, AutoCloseable {
    /// Starts a pass targeting a renderable texture.
    void beginRenderPass(GPUTexture target, GPULoadOp loadOp, GPUViewport viewport);

    /// Restricts subsequent draws in target pixels.
    void setScissor(int x, int y, int width, int height);

    /// Draws contiguous instances with two optional sampled textures and four uniform scalars.
    void drawInstanced(GPUPipelineKind pipeline, GPUBlendState blendState, GPUBuffer instanceBuffer,
                       int instanceOffsetBytes, int instanceCount, int instanceStrideBytes,
                       @Nullable GPUTexture texture0, GPUFilterMode filter0,
                       @Nullable GPUTexture texture1, GPUFilterMode filter1,
                       float u0, float u1, float u2, float u3);

    /// Ends the current pass, making its writes visible to later passes.
    void endRenderPass();

    /// Releases this handle.
    @Override
    void close();
}
