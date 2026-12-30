package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional command-encoder capability for hardware Z-buffered 3D mesh render passes.
/// Queried via {@link GPUCommandEncoder#queryCapability(Class)}.
///
/// Callers supply canonical clip-space MVP matrices with depth in {@code [0, 1]} and counter-clockwise
/// front-face winding. Drivers map NDC coordinates and depth ranges to native conventions transparently.
@NotNullByDefault
public interface GPU3DCapability {
    /// Starts a 3D render pass targeting a color attachment and matching {@link GPUTextureFormat#DEPTH32_FLOAT} depth buffer.
    void begin3DPass(GPUTexture colorTarget, GPUTexture depthTarget, GPULoadOp colorLoadOp,
                     boolean clearDepth, float clearDepthValue, GPUViewport viewport);

    /// Restricts subsequent 3D draws to the specified top-left pixel rectangle.
    void set3DScissor(int x, int y, int width, int height);

    /// Draws a 3D mesh or line list using the fixed 64-byte vertex layout and 256-byte uniform layout.
    /// When {@code indexBuffer} is non-null, {@code indexCount} 32-bit unsigned indices are drawn.
    void drawMesh3D(GPU3DPipelineKind pipeline, GPUBlendState blendState, GPUDepthState depthState,
                    GPUCullMode cullMode, GPUTopology topology,
                    GPUBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                    @Nullable GPUBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                    GPUBuffer uniformBuffer, int uniformOffsetBytes,
                    @Nullable GPUTexture albedoTexture, GPUFilterMode filter);

    /// Ends the current 3D render pass, making color and depth writes visible to subsequent passes.
    void end3DPass();
}
