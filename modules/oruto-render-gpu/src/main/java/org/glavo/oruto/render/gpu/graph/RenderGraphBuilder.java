package org.glavo.oruto.render.gpu.graph;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUCommandEncoder;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Declarative per-frame render graph construction API.
@NotNullByDefault
public interface RenderGraphBuilder {
    /// Declares a transient GPU texture pooled and aliased across non-overlapping live passes.
    RGTextureHandle createTransientTexture(RGTextureDesc desc);

    /// Imports an externally owned texture (such as a swapchain backbuffer or cached atlas).
    RGTextureHandle importTexture(GPUTexture external, RGResourceState initialState, RGResourceState finalState);

    /// Declares a transient GPU buffer pooled and aliased across non-overlapping live passes.
    RGBufferHandle createTransientBuffer(RGBufferDesc desc);

    /// Imports an externally owned buffer.
    RGBufferHandle importBuffer(GPUBuffer external, RGResourceState initialState, RGResourceState finalState);

    /// Declares a raster graphics pass whose dependencies are configured by {@code setup} and recorded by {@code execute}.
    void addRasterPass(
            String name,
            Consumer<RGPassBuilder> setup,
            BiConsumer<RGPassContext, GPUCommandEncoder> execute
    );

    /// Declares a compute pass whose dependencies are configured by {@code setup} and recorded by {@code execute}.
    void addComputePass(
            String name,
            Consumer<RGPassBuilder> setup,
            BiConsumer<RGPassContext, GPUCommandEncoder> execute
    );
}
