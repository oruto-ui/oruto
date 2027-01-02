package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional capability on {@link GPUCommandEncoder} for encoding programmable render passes.
/// Queried via {@link GPUCommandEncoder#queryCapability(Class)}.
@NotNullByDefault
public interface GPUProgrammableEncoder {
    /// Starts a programmable render pass targeting the configured color and/or depth attachments.
    void beginProgrammableRenderPass(GPURenderPassDescriptor descriptor);

    /// Binds the active programmable graphics pipeline for subsequent draw commands.
    void setPipeline(GPURenderPipeline pipeline);

    /// Binds a bind group at {@code groupIndex} with optional dynamic uniform buffer offsets.
    void setBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets);

    /// Binds a vertex or instance buffer to {@code slot} starting at {@code offsetBytes}.
    void setVertexBuffer(int slot, GPUBuffer buffer, long offsetBytes);

    /// Binds a 32-bit unsigned index buffer starting at {@code offsetBytes}.
    void setIndexBuffer(GPUBuffer buffer, long offsetBytes);

    /// Restricts subsequent programmable draws to the specified top-left pixel rectangle.
    void setScissor(int x, int y, int width, int height);

    /// Records a non-indexed draw call.
    void draw(int vertexCount, int instanceCount, int firstVertex, int firstInstance);

    /// Records a 32-bit unsigned indexed draw call.
    void drawIndexed(int indexCount, int instanceCount, int firstIndex, int baseVertex, int firstInstance);

    /// Ends the current programmable render pass, making attachment writes visible to later passes.
    void endProgrammableRenderPass();
}
