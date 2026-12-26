package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional command-encoder capability for hardware Z-buffered 3D mesh render passes.
/// Queried via {@link GpuCommandEncoder#queryCapability(Class)}.
///
/// Callers supply canonical clip-space MVP matrices with depth in {@code [0, 1]} and counter-clockwise
/// front-face winding. Drivers map NDC coordinates and depth ranges to native conventions transparently.
@SuppressWarnings("exports")
@NotNullByDefault
public interface Gpu3dCapability {
    /// Starts a 3D render pass targeting a color attachment and matching {@link GpuTextureFormat#DEPTH32_FLOAT} depth buffer.
    void begin3dPass(GpuTexture colorTarget, GpuTexture depthTarget, GpuLoadOp colorLoadOp,
                     boolean clearDepth, float clearDepthValue, GpuViewport viewport);

    /// Restricts subsequent 3D draws to the specified top-left pixel rectangle.
    void set3dScissor(int x, int y, int width, int height);

    /// Draws a 3D mesh or line list using the fixed 64-byte vertex layout and 256-byte uniform layout.
    /// When {@code indexBuffer} is non-null, {@code indexCount} 32-bit unsigned indices are drawn.
    void drawMesh3d(Gpu3dPipelineKind pipeline, GpuBlendState blendState, GpuDepthState depthState,
                    GpuCullMode cullMode, GpuTopology topology,
                    GpuBuffer vertexBuffer, int vertexOffsetBytes, int vertexCount,
                    @Nullable GpuBuffer indexBuffer, int indexOffsetBytes, int indexCount,
                    GpuBuffer uniformBuffer, int uniformOffsetBytes,
                    @Nullable GpuTexture albedoTexture, GpuFilterMode filter);

    /// Ends the current 3D render pass, making color and depth writes visible to subsequent passes.
    void end3dPass();
}
