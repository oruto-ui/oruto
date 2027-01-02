package org.glavo.oruto.render.gpu.graph;

import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.jetbrains.annotations.NotNullByDefault;

/// Execution-time resource resolver passed to live render-graph pass callbacks.
/// Instances are reused across passes and frames and must not be retained past the execute callback.
@NotNullByDefault
public interface RGPassContext {
    /// Resolves the physical GPU texture assigned to {@code handle} for this frame.
    GPUTexture texture(RGTextureHandle handle);

    /// Resolves the physical GPU buffer assigned to {@code handle} for this frame.
    GPUBuffer buffer(RGBufferHandle handle);

    /// Returns the active GPU device executing the graph.
    GPUDevice device();
}
