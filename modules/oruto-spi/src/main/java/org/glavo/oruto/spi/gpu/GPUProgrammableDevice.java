package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional capability on {@link GPUDevice} for creating programmable pipelines, bind groups, and samplers.
/// Queried via {@link GPUDevice#queryCapability(Class)}.
@NotNullByDefault
public interface GPUProgrammableDevice {
    /// Creates a reusable texture sampler state object.
    GPUSampler createSampler(GPUSamplerDescriptor descriptor);

    /// Creates a descriptor-set / bind-group layout.
    GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor);

    /// Creates a bind group populating the descriptor's layout with validated resources.
    GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor);

    /// Creates a programmable graphics render pipeline backed by compiled shader payloads.
    GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor);

    /// Creates a programmable compute pipeline backed by a compiled compute shader payload.
    /// Throws {@link UnsupportedOperationException} when the backend does not support compute shaders.
    default GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) {
        throw new UnsupportedOperationException("Compute shaders are not supported by this backend");
    }
}
