package org.glavo.oruto.render.gpu.graph;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.GPULoadOp;
import org.jetbrains.annotations.NotNullByDefault;

/// Fluent pass resource declaration interface used inside {@link RenderGraphBuilder} setup callbacks.
/// Instances are reused across passes and frames and must not be retained past the setup callback.
@NotNullByDefault
public interface RGPassBuilder {
    /// Declares a shader-read dependency on {@code handle}.
    RGPassBuilder readTexture(RGTextureHandle handle);

    /// Declares a color render-target write to {@code handle} with the specified load operation.
    RGPassBuilder writeColorTarget(RGTextureHandle handle, GPULoadOp loadOp);

    /// Declares a color render-target write to {@code handle} with an explicit clear color hint.
    RGPassBuilder writeColorTarget(RGTextureHandle handle, GPULoadOp loadOp, Color clearColor);

    /// Declares a depth attachment write to {@code handle} with the specified load operation and clear depth.
    RGPassBuilder writeDepthTarget(RGTextureHandle handle, GPULoadOp loadOp, float clearDepth);

    /// Declares a shader-read dependency on {@code handle}.
    RGPassBuilder readBuffer(RGBufferHandle handle);

    /// Declares a compute storage-buffer write to {@code handle}.
    RGPassBuilder writeStorageBuffer(RGBufferHandle handle);

    /// Declares a compute storage-texture write to {@code handle}.
    RGPassBuilder writeStorageTexture(RGTextureHandle handle);

    /// Marks whether this pass has observable side effects preventing dead-pass culling.
    RGPassBuilder setSideEffect(boolean sideEffect);
}
