package org.glavo.oruto.gpu.metal.internal;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.jetbrains.annotations.NotNullByDefault;

/// Managed handle referencing a cached {@code MTLComputePipelineState} and compute slot layout.
@NotNullByDefault
final class MetalComputePipeline implements GPUComputePipeline {
    /// Owning device.
    final MetalDevice device;
    /// Immutable compute pipeline description including workgroup dimensions.
    private final GPUComputePipelineDescriptor descriptor;
    /// Borrowed native {@code MTLComputePipelineState} owned by {@link MetalPipelines}.
    final MemorySegment pipelineState;
    /// Precomputed Metal buffer, texture, and sampler slot mapping matching {@code MSLEmitter}.
    final MetalProgrammableMappings.PipelineSlotLayout slotLayout;
    /// Prevents use after close.
    boolean closed;

    /// Validates bind-group ownership and builds or reuses cached native Metal compute pipeline state.
    MetalComputePipeline(MetalDevice device, GPUComputePipelineDescriptor descriptor) {
        this.device = device;
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        for (var layout : descriptor.bindGroupLayouts()) {
            device.bindGroupLayout(layout);
        }
        this.slotLayout = MetalProgrammableMappings.resolveComputeSlots(descriptor.bindGroupLayouts());
        this.pipelineState = device.pipelines.computePipeline(descriptor, slotLayout);
        device.live.add(this);
    }

    /// Immutable compute pipeline description.
    @Override
    public GPUComputePipelineDescriptor descriptor() {
        return descriptor;
    }

    /// Configured workgroup size along the X axis.
    int workgroupSizeX() {
        return descriptor.workgroupSizeX();
    }

    /// Configured workgroup size along the Y axis.
    int workgroupSizeY() {
        return descriptor.workgroupSizeY();
    }

    /// Configured workgroup size along the Z axis.
    int workgroupSizeZ() {
        return descriptor.workgroupSizeZ();
    }

    /// Idempotently detaches this pipeline handle; shared native state remains cached until device shutdown.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
