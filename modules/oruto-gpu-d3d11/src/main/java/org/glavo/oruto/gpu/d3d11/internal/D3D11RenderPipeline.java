package org.glavo.oruto.gpu.d3d11.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPURenderPipeline;
import org.glavo.oruto.spi.gpu.GPURenderPipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.glavo.oruto.spi.gpu.GPUVertexFormat;
import org.glavo.oruto.spi.gpu.GPUVertexStepMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_INT;

/// Direct3D 11 programmable render pipeline backed by SM 5.0 DXBC shaders, input layout, and cached fixed-function states.
@NotNullByDefault
final class D3D11RenderPipeline implements GPURenderPipeline {
    /// Resolved HLSL register assignment for one bind-group entry.
    @NotNullByDefault
    record RegisterSlot(
            int binding,
            int stageMask,
            GPUBindingType type,
            int register,
            int dynamicOffsetIndex
    ) {}

    /// Owning device instance.
    final D3D11Device device;
    /// Immutable pipeline descriptor.
    private final GPURenderPipelineDescriptor desc;
    /// Borrowed {@code ID3D11VertexShader} owned by {@link Pipelines}.
    final MemorySegment vertexShader;
    /// Borrowed {@code ID3D11PixelShader} owned by {@link Pipelines}, or {@link MemorySegment#NULL} for depth-only passes.
    final MemorySegment pixelShader;
    /// Borrowed {@code ID3D11InputLayout} owned by {@link Pipelines}, or {@link MemorySegment#NULL} when no vertex layouts are declared.
    final MemorySegment inputLayout;
    /// Borrowed {@code ID3D11RasterizerState} owned by {@link Pipelines}.
    final MemorySegment rasterState;
    /// Borrowed {@code ID3D11DepthStencilState} owned by {@link Pipelines}, or {@link MemorySegment#NULL} when no depth attachment is used.
    final MemorySegment depthState;
    /// Borrowed {@code ID3D11BlendState} owned by {@link Pipelines}.
    final MemorySegment blendState;
    /// {@code D3D11_PRIMITIVE_TOPOLOGY} constant.
    final int topology;
    /// Per-group sequential HLSL register mappings ordered by ascending binding index.
    private final RegisterSlot @Unmodifiable [] @Unmodifiable [] groupSlots;
    /// Tracks whether this pipeline has been closed.
    private boolean closed;

    /// Validates descriptor support, compiles/fetches cached shaders and states, and computes sequential register slots.
    D3D11RenderPipeline(D3D11Device device, GPURenderPipelineDescriptor desc) {
        this.device = device;
        this.desc = Objects.requireNonNull(desc, "desc");
        var caps = device.capabilities();
        if (desc.colorFormats().size() > caps.maxColorAttachments()) {
            throw new IllegalArgumentException(
                    "Pipeline color format count " + desc.colorFormats().size()
                            + " exceeds maxColorAttachments " + caps.maxColorAttachments());
        }
        if (desc.bindGroupLayouts().size() > caps.maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Pipeline bind group count " + desc.bindGroupLayouts().size()
                            + " exceeds maxBindGroups " + caps.maxBindGroups());
        }
        for (var groupLayout : desc.bindGroupLayouts()) {
            device.bindGroupLayout(groupLayout).ensureOpen();
        }
        byte @Nullable [] vsBytes = desc.vertexShader().payload(GPUShaderFormat.DXBC_5_0);
        if (vsBytes == null) {
            throw new IllegalArgumentException(
                    "Vertex shader '" + desc.vertexShader().label() + "' is missing DXBC_5_0 payload");
        }
        byte @Nullable [] fsBytes = null;
        if (desc.fragmentShader() != null) {
            fsBytes = desc.fragmentShader().payload(GPUShaderFormat.DXBC_5_0);
            if (fsBytes == null) {
                throw new IllegalArgumentException(
                        "Fragment shader '" + desc.fragmentShader().label() + "' is missing DXBC_5_0 payload");
            }
        }
        this.groupSlots = buildRegisterMap(desc);

        var pipelines = device.pipelines;
        try (var arena = Arena.ofConfined()) {
            var vsNative = arena.allocateFrom(java.lang.foreign.ValueLayout.JAVA_BYTE, vsBytes);
            this.vertexShader = pipelines.getOrCreateVertexShader(desc.vertexShader().cacheKey(), vsNative);
            if (fsBytes != null && desc.fragmentShader() != null) {
                var fsNative = arena.allocateFrom(java.lang.foreign.ValueLayout.JAVA_BYTE, fsBytes);
                this.pixelShader = pipelines.getOrCreatePixelShader(desc.fragmentShader().cacheKey(), fsNative);
            } else {
                this.pixelShader = NULL;
            }
            if (desc.vertexLayouts().isEmpty()) {
                this.inputLayout = NULL;
            } else {
                this.inputLayout = pipelines.getOrCreateInputLayout(desc, vsNative);
            }
        }
        this.rasterState = pipelines.rasterFor(desc.cullMode());
        this.depthState = desc.depthFormat() == null ? NULL : pipelines.depthStateFor(desc.depthState());
        this.blendState = pipelines.blends[desc.blendState().ordinal()];
        this.topology = switch (desc.topology()) {
            case LINES -> 2;
            case TRIANGLES -> 4;
        };
        device.live.add(this);
    }

    /// Assigns sequential {@code b#}, {@code t#}, and {@code s#} registers across all groups in ascending binding order.
    private static RegisterSlot @Unmodifiable [] @Unmodifiable [] buildRegisterMap(GPURenderPipelineDescriptor desc) {
        var layouts = desc.bindGroupLayouts();
        var mapped = new RegisterSlot[layouts.size()][];
        int nextB = 0;
        int nextT = 0;
        int nextS = 0;
        for (int g = 0; g < layouts.size(); g++) {
            var sorted = new ArrayList<GPUBindGroupLayoutEntry>(layouts.get(g).descriptor().entries());
            sorted.sort(Comparator.comparingInt(GPUBindGroupLayoutEntry::binding));
            var slots = new RegisterSlot[sorted.size()];
            int dynamicIndex = 0;
            for (int i = 0; i < sorted.size(); i++) {
                var entry = sorted.get(i);
                int dynIdx = -1;
                int register = switch (entry.type()) {
                    case UNIFORM_BUFFER -> nextB++;
                    case DYNAMIC_UNIFORM_BUFFER -> {
                        dynIdx = dynamicIndex++;
                        yield nextB++;
                    }
                    case SAMPLED_TEXTURE, DEPTH_TEXTURE, READ_ONLY_STORAGE_BUFFER -> nextT++;
                    case SAMPLER, COMPARISON_SAMPLER -> nextS++;
                    case STORAGE_BUFFER, STORAGE_TEXTURE -> throw new UnsupportedOperationException(
                            "Writable storage binding type " + entry.type()
                                    + " is not supported on D3D11 programmable render pipelines");
                };
                slots[i] = new RegisterSlot(entry.binding(), entry.stageMask(), entry.type(), register, dynIdx);
            }
            mapped[g] = slots;
        }
        return mapped;
    }

    /// Packs {@code D3D11_INPUT_ELEMENT_DESC[]} (32 bytes per element on Win64) for all vertex and instance layouts.
    static MemorySegment buildInputElements(Arena arena, GPURenderPipelineDescriptor desc, int[] outCount) {
        int total = 0;
        for (var layout : desc.vertexLayouts()) {
            total += layout.attributes().size();
        }
        outCount[0] = total;
        var elements = arena.allocate(total * 32L, 8);
        int cursor = 0;
        var layouts = desc.vertexLayouts();
        for (int slot = 0; slot < layouts.size(); slot++) {
            var layout = layouts.get(slot);
            boolean perInstance = layout.stepMode() == GPUVertexStepMode.INSTANCE;
            int inputSlotClass = perInstance ? 1 : 0;
            int stepRate = perInstance ? 1 : 0;
            for (var attr : layout.attributes()) {
                long base = cursor * 32L;
                elements.set(ADDRESS, base, arena.allocateFrom(attr.semanticName()));
                elements.set(JAVA_INT, base + 8, attr.semanticIndex());
                elements.set(JAVA_INT, base + 12, dxgiFormat(attr.format()));
                elements.set(JAVA_INT, base + 16, slot);
                elements.set(JAVA_INT, base + 20, attr.offsetBytes());
                elements.set(JAVA_INT, base + 24, inputSlotClass);
                elements.set(JAVA_INT, base + 28, stepRate);
                cursor++;
            }
        }
        return elements;
    }

    /// Maps portable vertex attribute formats onto {@code DXGI_FORMAT}.
    static int dxgiFormat(GPUVertexFormat format) {
        return switch (format) {
            case FLOAT32 -> 41;      // DXGI_FORMAT_R32_FLOAT
            case FLOAT32X2 -> 16;    // DXGI_FORMAT_R32G32_FLOAT
            case FLOAT32X3 -> 6;     // DXGI_FORMAT_R32G32B32_FLOAT
            case FLOAT32X4 -> 2;     // DXGI_FORMAT_R32G32B32A32_FLOAT
            case UINT32 -> 42;       // DXGI_FORMAT_R32_UINT
            case UNORM8X4 -> 28;     // DXGI_FORMAT_R8G8B8A8_UNORM
            case SINT32X4 -> 4;      // DXGI_FORMAT_R32G32B32A32_SINT
        };
    }

    /// Rejects subsequent usage after {@link #close()}.
    void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Render pipeline '" + desc.label() + "' is closed");
        }
    }

    /// Returns the resolved register assignments for {@code groupIndex}.
    RegisterSlot @Unmodifiable [] groupSlots(int groupIndex) {
        return groupSlots[groupIndex];
    }

    /// Returns the immutable descriptor used to construct this pipeline.
    @Override
    public GPURenderPipelineDescriptor descriptor() {
        return desc;
    }

    /// Marks this pipeline closed and removes it from device tracking.
    /// Underlying shaders and fixed-function state objects remain cached on {@link Pipelines} until device shutdown.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
