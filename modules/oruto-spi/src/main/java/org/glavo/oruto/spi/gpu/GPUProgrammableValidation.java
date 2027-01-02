package org.glavo.oruto.spi.gpu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable validation helpers for programmable GPU render passes, pipelines, bind groups, and draws.
@NotNullByDefault
public final class GPUProgrammableValidation {
    /// Static validation utilities only.
    private GPUProgrammableValidation() {}

    /// Validates that the device supports programmable pipelines and that color attachments fit adapter limits.
    public static void validateRenderPass(GPUCapabilities caps, GPURenderPassDescriptor descriptor) {
        Objects.requireNonNull(caps, "caps");
        Objects.requireNonNull(descriptor, "descriptor");
        if (!caps.supportsProgrammablePipelines()) {
            throw new UnsupportedOperationException("Backend does not support programmable pipelines");
        }
        if (descriptor.colorAttachments().size() > caps.maxColorAttachments()) {
            throw new IllegalArgumentException(
                    "Render pass color attachment count " + descriptor.colorAttachments().size()
                            + " exceeds maxColorAttachments " + caps.maxColorAttachments());
        }
    }

    /// Validates pipeline attachment formats and bind-group count against the active render pass and adapter limits.
    public static void validatePipelineCompatibility(
            GPUCapabilities caps,
            GPURenderPassDescriptor pass,
            GPURenderPipelineDescriptor pipeline
    ) {
        Objects.requireNonNull(caps, "caps");
        Objects.requireNonNull(pass, "pass");
        Objects.requireNonNull(pipeline, "pipeline");
        if (!caps.supportsProgrammablePipelines()) {
            throw new UnsupportedOperationException("Backend does not support programmable pipelines");
        }
        if (pipeline.bindGroupLayouts().size() > caps.maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Pipeline bind group count " + pipeline.bindGroupLayouts().size()
                            + " exceeds maxBindGroups " + caps.maxBindGroups());
        }
        var colorAttachments = pass.colorAttachments();
        var colorFormats = pipeline.colorFormats();
        if (colorFormats.size() != colorAttachments.size()) {
            throw new IllegalArgumentException(
                    "Pipeline color format count " + colorFormats.size()
                            + " does not match render pass attachment count " + colorAttachments.size());
        }
        for (int i = 0; i < colorFormats.size(); i++) {
            var expected = colorFormats.get(i);
            var actual = colorAttachments.get(i).texture().format();
            if (expected != actual) {
                throw new IllegalArgumentException(
                        "Color attachment " + i + " format " + actual
                                + " does not match pipeline format " + expected);
            }
        }
        @Nullable GPUTextureFormat passDepthFormat = pass.depthAttachment() == null
                ? null
                : pass.depthAttachment().texture().format();
        if (passDepthFormat != pipeline.depthFormat()) {
            throw new IllegalArgumentException(
                    "Render pass depth format " + passDepthFormat
                            + " does not match pipeline depth format " + pipeline.depthFormat());
        }
    }

    /// Validates that the device supports compute shaders.
    public static void validateComputeSupport(GPUCapabilities caps) {
        Objects.requireNonNull(caps, "caps");
        if (!caps.supportsCompute()) {
            throw new UnsupportedOperationException("Backend does not support compute shaders");
        }
    }

    /// Validates compute support and bind-group layout limits for a compute pipeline descriptor.
    public static void validateComputePipeline(GPUCapabilities caps, GPUComputePipelineDescriptor descriptor) {
        validateComputeSupport(caps);
        Objects.requireNonNull(descriptor, "descriptor");
        if (descriptor.bindGroupLayouts().size() > caps.maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Compute pipeline bind group count " + descriptor.bindGroupLayouts().size()
                            + " exceeds maxBindGroups " + caps.maxBindGroups());
        }
    }

    /// Validates bind-group slot index, layout compatibility, dynamic offset count, alignment, and buffer bounds
    /// against a compute pipeline descriptor.
    public static void validateComputeBindGroup(
            GPUCapabilities caps,
            GPUComputePipelineDescriptor pipeline,
            int groupIndex,
            GPUBindGroup group,
            int[] dynamicOffsets
    ) {
        Objects.requireNonNull(pipeline, "pipeline");
        validateBindGroupAgainstLayouts(caps, pipeline.bindGroupLayouts(), groupIndex, group, dynamicOffsets);
    }

    /// Validates workgroup dispatch dimensions. Zero dimensions are permitted as safe no-ops; negative values fail.
    public static void validateDispatch(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0) {
            throw new IllegalArgumentException(
                    "Dispatch workgroup counts must be non-negative: (" + x + ", " + y + ", " + z + ")");
        }
    }

    /// Validates bind-group slot index, layout compatibility, dynamic offset count, alignment, and buffer bounds.
    /// Dynamic offsets correspond to {@link GPUBindingType#DYNAMIC_UNIFORM_BUFFER} entries ordered by ascending binding.
    public static void validateBindGroup(
            GPUCapabilities caps,
            GPURenderPipelineDescriptor pipeline,
            int groupIndex,
            GPUBindGroup group,
            int[] dynamicOffsets
    ) {
        Objects.requireNonNull(pipeline, "pipeline");
        validateBindGroupAgainstLayouts(caps, pipeline.bindGroupLayouts(), groupIndex, group, dynamicOffsets);
    }

    /// Shared bind-group compatibility and dynamic-offset validation for graphics and compute pipelines.
    private static void validateBindGroupAgainstLayouts(
            GPUCapabilities caps,
            List<GPUBindGroupLayout> layouts,
            int groupIndex,
            GPUBindGroup group,
            int[] dynamicOffsets
    ) {
        Objects.requireNonNull(caps, "caps");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(dynamicOffsets, "dynamicOffsets");
        if (groupIndex < 0 || groupIndex >= layouts.size()) {
            throw new IllegalArgumentException(
                    "Bind group index " + groupIndex + " out of range for pipeline with "
                            + layouts.size() + " layout(s)");
        }
        if (groupIndex >= caps.maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Bind group index " + groupIndex + " exceeds maxBindGroups " + caps.maxBindGroups());
        }
        var expectedLayout = layouts.get(groupIndex).descriptor();
        var groupDesc = group.descriptor();
        var actualLayout = groupDesc.layout().descriptor();
        if (!expectedLayout.entries().equals(actualLayout.entries())) {
            throw new IllegalArgumentException(
                    "Bind group '" + groupDesc.label() + "' layout '" + actualLayout.label()
                            + "' is incompatible with pipeline layout '" + expectedLayout.label() + "' at group "
                            + groupIndex);
        }

        int expectedDynamicCount = expectedLayout.dynamicUniformCount();
        if (dynamicOffsets.length != expectedDynamicCount) {
            throw new IllegalArgumentException(
                    "Expected " + expectedDynamicCount + " dynamic offset(s) for group " + groupIndex
                            + ", got " + dynamicOffsets.length);
        }
        if (expectedDynamicCount == 0) {
            return;
        }

        // Match dynamic offsets in ascending binding order (WebGPU convention).
        var dynamicEntries = new ArrayList<GPUBindGroupLayoutEntry>(expectedDynamicCount);
        for (var entry : expectedLayout.entries()) {
            if (entry.type() == GPUBindingType.DYNAMIC_UNIFORM_BUFFER) {
                dynamicEntries.add(entry);
            }
        }
        dynamicEntries.sort(Comparator.comparingInt(GPUBindGroupLayoutEntry::binding));

        int alignment = caps.minUniformBufferOffsetAlignment();
        int alignmentMask = alignment - 1;
        for (int i = 0; i < dynamicEntries.size(); i++) {
            int dynamicOffset = dynamicOffsets[i];
            int binding = dynamicEntries.get(i).binding();
            if (dynamicOffset < 0) {
                throw new IllegalArgumentException(
                        "Dynamic offset for group " + groupIndex + " binding " + binding
                                + " must be non-negative: " + dynamicOffset);
            }
            if ((dynamicOffset & alignmentMask) != 0) {
                throw new IllegalArgumentException(
                        "Dynamic offset " + dynamicOffset + " for group " + groupIndex + " binding " + binding
                                + " is not aligned to minUniformBufferOffsetAlignment " + alignment);
            }
            @Nullable GPUBindGroupEntry bound = findEntry(groupDesc, binding);
            if (!(bound instanceof GPUBindGroupEntry.BufferBinding bufferBinding)) {
                throw new IllegalArgumentException(
                        "Dynamic uniform binding " + binding + " in group " + groupIndex + " is not a BufferBinding");
            }
            long bufferSize = bufferBinding.buffer().byteSize();
            if (bufferBinding.offsetBytes() > Long.MAX_VALUE - dynamicOffset) {
                throw new IllegalArgumentException(
                        "Dynamic offset overflow for group " + groupIndex + " binding " + binding);
            }
            long effectiveOffset = bufferBinding.offsetBytes() + dynamicOffset;
            if (bufferBinding.sizeBytes() > bufferSize || effectiveOffset > bufferSize - bufferBinding.sizeBytes()) {
                throw new IllegalArgumentException(
                        "Dynamic uniform range [" + effectiveOffset + ", " + effectiveOffset + " + "
                                + bufferBinding.sizeBytes() + ") exceeds buffer byteSize " + bufferSize
                                + " for group " + groupIndex + " binding " + binding);
            }
        }
    }

    /// Validates vertex/instance buffer slot index, usage flags, and starting offset.
    public static void validateVertexBuffer(
            GPURenderPipelineDescriptor pipeline,
            int slot,
            GPUBuffer buffer,
            long offsetBytes
    ) {
        Objects.requireNonNull(pipeline, "pipeline");
        Objects.requireNonNull(buffer, "buffer");
        if (slot < 0 || slot >= pipeline.vertexLayouts().size()) {
            throw new IllegalArgumentException(
                    "Vertex buffer slot " + slot + " out of range for pipeline with "
                            + pipeline.vertexLayouts().size() + " layout(s)");
        }
        var stepMode = pipeline.vertexLayouts().get(slot).stepMode();
        int allowedUsage = stepMode == GPUVertexStepMode.INSTANCE
                ? GPUBufferUsage.INSTANCE.mask() | GPUBufferUsage.VERTEX.mask()
                : GPUBufferUsage.VERTEX.mask();
        if ((buffer.usageMask() & allowedUsage) == 0) {
            throw new IllegalArgumentException(
                    "Vertex buffer for slot " + slot + " (" + stepMode + ") is missing required usage flag");
        }
        if (offsetBytes < 0 || offsetBytes > buffer.byteSize()) {
            throw new IllegalArgumentException(
                    "Vertex buffer offsetBytes " + offsetBytes + " out of range [0, " + buffer.byteSize() + "]");
        }
    }

    /// Validates 32-bit unsigned index buffer usage, alignment, and starting offset.
    public static void validateIndexBuffer(GPUBuffer buffer, long offsetBytes) {
        Objects.requireNonNull(buffer, "buffer");
        if ((buffer.usageMask() & GPUBufferUsage.INDEX.mask()) == 0) {
            throw new IllegalArgumentException("Index buffer is missing INDEX usage");
        }
        if (offsetBytes < 0 || offsetBytes > buffer.byteSize()) {
            throw new IllegalArgumentException(
                    "Index buffer offsetBytes " + offsetBytes + " out of range [0, " + buffer.byteSize() + "]");
        }
        if ((offsetBytes & 3L) != 0L) {
            throw new IllegalArgumentException(
                    "Index buffer offsetBytes must be 4-byte aligned for 32-bit indices: " + offsetBytes);
        }
    }

    /// Validates non-negative arguments for a non-indexed draw call.
    public static void validateDraw(int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        if (vertexCount < 0 || instanceCount < 0 || firstVertex < 0 || firstInstance < 0) {
            throw new IllegalArgumentException("Draw arguments must be non-negative");
        }
    }

    /// Validates arguments for an indexed draw call; {@code baseVertex} may be negative.
    public static void validateDrawIndexed(
            int indexCount,
            int instanceCount,
            int firstIndex,
            int baseVertex,
            int firstInstance
    ) {
        if (indexCount < 0 || instanceCount < 0 || firstIndex < 0 || firstInstance < 0) {
            throw new IllegalArgumentException(
                    "indexCount, instanceCount, firstIndex, and firstInstance must be non-negative");
        }
    }

    /// Finds the bound resource entry matching {@code binding}, or {@code null} if absent.
    private static @Nullable GPUBindGroupEntry findEntry(GPUBindGroupDescriptor descriptor, int binding) {
        for (var entry : descriptor.entries()) {
            if (entry.binding() == binding) {
                return entry;
            }
        }
        return null;
    }
}
