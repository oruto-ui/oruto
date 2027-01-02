package org.glavo.oruto.spi.gpu;

import java.util.Objects;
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

    /// Starts a compute pass for dispatching compute pipelines.
    /// Throws {@link UnsupportedOperationException} when the backend does not support compute passes.
    default void beginComputePass(String label) {
        throw new UnsupportedOperationException("Compute passes are not supported by this backend");
    }

    /// Binds the active compute pipeline for subsequent dispatches in the current compute pass.
    default void setComputePipeline(GPUComputePipeline pipeline) {
        throw new UnsupportedOperationException("Compute passes are not supported by this backend");
    }

    /// Binds a bind group at {@code groupIndex} for subsequent compute dispatches with optional dynamic offsets.
    default void setComputeBindGroup(int groupIndex, GPUBindGroup group, int... dynamicOffsets) {
        throw new UnsupportedOperationException("Compute passes are not supported by this backend");
    }

    /// Dispatches a 3D grid of compute workgroups.
    default void dispatchWorkgroups(int x, int y, int z) {
        throw new UnsupportedOperationException("Compute passes are not supported by this backend");
    }

    /// Ends the current compute pass.
    default void endComputePass() {
        throw new UnsupportedOperationException("Compute passes are not supported by this backend");
    }

    /// Inserts an explicit memory barrier for the given hazard {@code scope}.
    /// Defaults to a validated no-op for backends that manage synchronization implicitly.
    default void memoryBarrier(GPUBarrierScope scope) {
        Objects.requireNonNull(scope, "scope");
    }
}
