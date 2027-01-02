package org.glavo.oruto.gpu.metal.internal;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPURenderPipeline;
import org.glavo.oruto.spi.gpu.GPURenderPipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUVertexStepMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Managed handle referencing a cached {@code MTLRenderPipelineState}, depth-stencil state, and slot layout.
@NotNullByDefault
final class MetalRenderPipeline implements GPURenderPipeline {
    /// Owning device.
    final MetalDevice device;
    /// Immutable pipeline description.
    private final GPURenderPipelineDescriptor descriptor;
    /// Borrowed native {@code MTLRenderPipelineState} owned by {@link MetalPipelines}.
    final MemorySegment pipelineState;
    /// Borrowed native {@code MTLDepthStencilState} owned by {@link MetalPipelines}.
    final MemorySegment depthStencilState;
    /// Precomputed Metal buffer, texture, and sampler slot mapping.
    final MetalProgrammableMappings.PipelineSlotLayout slotLayout;
    /// Lowest vertex-layout slot index using {@link GPUVertexStepMode#INSTANCE}, or {@code -1} when absent.
    final int firstInstanceSlot;
    /// Prevents use after close.
    boolean closed;

    /// Validates descriptor ownership/limits and builds or reuses cached native Metal pipeline state.
    MetalRenderPipeline(MetalDevice device, GPURenderPipelineDescriptor descriptor) {
        this.device = device;
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        if (descriptor.colorFormats().size() > device.capabilities().maxColorAttachments()) {
            throw new IllegalArgumentException(
                    "Pipeline color format count " + descriptor.colorFormats().size()
                            + " exceeds maxColorAttachments " + device.capabilities().maxColorAttachments());
        }
        if (descriptor.bindGroupLayouts().size() > device.capabilities().maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Pipeline bind group count " + descriptor.bindGroupLayouts().size()
                            + " exceeds maxBindGroups " + device.capabilities().maxBindGroups());
        }
        for (var layout : descriptor.bindGroupLayouts()) {
            device.bindGroupLayout(layout);
        }
        int instanceSlot = -1;
        var vertexLayouts = descriptor.vertexLayouts();
        for (int i = 0; i < vertexLayouts.size(); i++) {
            // Ensure every vertex/instance layout fits within Metal's buffer slot range.
            MetalProgrammableMappings.vertexBufferIndex(i);
            if (instanceSlot < 0 && vertexLayouts.get(i).stepMode() == GPUVertexStepMode.INSTANCE) {
                instanceSlot = i;
            }
        }
        this.firstInstanceSlot = instanceSlot;
        this.slotLayout = MetalProgrammableMappings.computeSlotLayout(descriptor.bindGroupLayouts());
        this.pipelineState = device.pipelines.programmablePipeline(descriptor, slotLayout);
        this.depthStencilState = device.pipelines.depthState(descriptor.depthState());
        device.live.add(this);
    }

    /// Immutable pipeline description.
    @Override
    public GPURenderPipelineDescriptor descriptor() {
        return descriptor;
    }

    /// Idempotently detaches this pipeline handle; shared native states remain cached until device shutdown.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
