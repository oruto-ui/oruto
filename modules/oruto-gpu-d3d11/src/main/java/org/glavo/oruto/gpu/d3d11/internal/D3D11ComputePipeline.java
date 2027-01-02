package org.glavo.oruto.gpu.d3d11.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUComputePipeline;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUProgrammableValidation;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Direct3D 11 programmable compute pipeline backed by an SM 5.0 {@code cs_5_0} DXBC shader.
@NotNullByDefault
final class D3D11ComputePipeline implements GPUComputePipeline {
    /// Resolved HLSL register assignment and optional structured stride for one compute bind-group entry.
    @NotNullByDefault
    record RegisterSlot(
            int binding,
            int stageMask,
            GPUBindingType type,
            int register,
            int dynamicOffsetIndex,
            int strideBytes
    ) {}

    /// Structured buffer element strides extracted from the DXBC {@code SHEX} declaration section.
    @NotNullByDefault
    private record StructuredStrides(
            Map<Integer, Integer> srvStrides,
            Map<Integer, Integer> uavStrides
    ) {}

    /// DXBC container magic {@code "DXBC"} in little-endian order.
    private static final int DXBC_MAGIC = 0x43425844;
    /// DXBC SM 5.0 shader chunk magic {@code "SHEX"} in little-endian order.
    private static final int SHEX_TAG = 0x58454853;
    /// DXBC SM 4.0 shader chunk magic {@code "SHDR"} in little-endian order.
    private static final int SHDR_TAG = 0x52444853;
    /// SM 5.0 opcode for {@code dcl_uav_structured}.
    private static final int OPCODE_DCL_UAV_STRUCTURED = 0x9E;
    /// SM 5.0 opcode for {@code dcl_resource_structured}.
    private static final int OPCODE_DCL_RESOURCE_STRUCTURED = 0xA2;

    /// Owning device instance.
    final D3D11Device device;
    /// Immutable pipeline descriptor.
    private final GPUComputePipelineDescriptor desc;
    /// Borrowed {@code ID3D11ComputeShader} owned by {@link Pipelines}.
    final MemorySegment computeShader;
    /// Per-group sequential HLSL register mappings ordered by ascending binding index.
    private final RegisterSlot @Unmodifiable [] @Unmodifiable [] groupSlots;
    /// Tracks whether this pipeline has been closed.
    private boolean closed;

    /// Validates compute support, compiles/fetches the cached compute shader, and extracts structured strides.
    D3D11ComputePipeline(D3D11Device device, GPUComputePipelineDescriptor desc) {
        this.device = device;
        this.desc = Objects.requireNonNull(desc, "desc");
        GPUProgrammableValidation.validateComputePipeline(device.capabilities(), desc);
        for (var groupLayout : desc.bindGroupLayouts()) {
            device.bindGroupLayout(groupLayout).ensureOpen();
        }
        byte @Nullable [] csBytes = desc.computeShader().payload(GPUShaderFormat.DXBC_5_0);
        if (csBytes == null) {
            throw new IllegalArgumentException(
                    "Compute shader '" + desc.computeShader().label() + "' is missing DXBC_5_0 payload");
        }
        StructuredStrides strides = extractStructuredStrides(csBytes);
        this.groupSlots = buildRegisterMap(desc, strides);
        try (var arena = Arena.ofConfined()) {
            var csNative = arena.allocateFrom(ValueLayout.JAVA_BYTE, csBytes);
            this.computeShader = device.pipelines.getOrCreateComputeShader(desc.computeShader().cacheKey(), csNative);
        }
        device.live.add(this);
    }

    /// Assigns sequential {@code b#}, {@code t#}, {@code u#}, and {@code s#} registers across groups in ascending binding order.
    private static RegisterSlot @Unmodifiable [] @Unmodifiable [] buildRegisterMap(
            GPUComputePipelineDescriptor desc,
            StructuredStrides strides
    ) {
        var layouts = desc.bindGroupLayouts();
        var mapped = new RegisterSlot[layouts.size()][];
        int nextB = 0;
        int nextT = 0;
        int nextU = 0;
        int nextS = 0;
        for (int g = 0; g < layouts.size(); g++) {
            var sorted = new ArrayList<GPUBindGroupLayoutEntry>(layouts.get(g).descriptor().entries());
            sorted.sort(Comparator.comparingInt(GPUBindGroupLayoutEntry::binding));
            var slots = new RegisterSlot[sorted.size()];
            int dynamicIndex = 0;
            for (int i = 0; i < sorted.size(); i++) {
                var entry = sorted.get(i);
                int dynIdx = -1;
                int stride = 0;
                int register = switch (entry.type()) {
                    case UNIFORM_BUFFER -> nextB++;
                    case DYNAMIC_UNIFORM_BUFFER -> {
                        dynIdx = dynamicIndex++;
                        yield nextB++;
                    }
                    case SAMPLED_TEXTURE, DEPTH_TEXTURE -> nextT++;
                    case READ_ONLY_STORAGE_BUFFER -> {
                        int reg = nextT++;
                        stride = strides.srvStrides().getOrDefault(reg, 0);
                        yield reg;
                    }
                    case STORAGE_BUFFER -> {
                        int reg = nextU++;
                        stride = strides.uavStrides().getOrDefault(reg, 0);
                        yield reg;
                    }
                    case STORAGE_TEXTURE -> nextU++;
                    case SAMPLER, COMPARISON_SAMPLER -> nextS++;
                };
                slots[i] = new RegisterSlot(entry.binding(), entry.stageMask(), entry.type(), register, dynIdx, stride);
            }
            mapped[g] = slots;
        }
        return mapped;
    }

    /// Scans the DXBC {@code SHEX} chunk for {@code dcl_resource_structured} and {@code dcl_uav_structured} byte strides.
    private static StructuredStrides extractStructuredStrides(byte[] dxbc) {
        var srvStrides = new HashMap<Integer, Integer>();
        var uavStrides = new HashMap<Integer, Integer>();
        if (dxbc.length < 32) {
            return new StructuredStrides(srvStrides, uavStrides);
        }
        var buf = ByteBuffer.wrap(dxbc).order(ByteOrder.LITTLE_ENDIAN);
        if (buf.getInt(0) != DXBC_MAGIC) {
            return new StructuredStrides(srvStrides, uavStrides);
        }
        int chunkCount = buf.getInt(28);
        if (chunkCount < 0 || 32L + (long) chunkCount * 4L > dxbc.length) {
            return new StructuredStrides(srvStrides, uavStrides);
        }
        for (int c = 0; c < chunkCount; c++) {
            int chunkOffset = buf.getInt(32 + c * 4);
            if (chunkOffset < 0 || chunkOffset + 16 > dxbc.length) {
                continue;
            }
            int tag = buf.getInt(chunkOffset);
            if (tag != SHEX_TAG && tag != SHDR_TAG) {
                continue;
            }
            int chunkSize = buf.getInt(chunkOffset + 4);
            int dataStart = chunkOffset + 8;
            if (chunkSize < 8 || (long) dataStart + chunkSize > dxbc.length) {
                break;
            }
            int totalWords = buf.getInt(dataStart + 4);
            int maxWords = chunkSize / 4;
            int wordLimit = Math.min(totalWords, maxWords);
            int pos = 2;
            while (pos < wordLimit) {
                int token = buf.getInt(dataStart + pos * 4);
                int opcode = token & 0x7FF;
                int len = (token >>> 24) & 0x7F;
                if (len <= 0 || pos + len > wordLimit) {
                    break;
                }
                if ((opcode == OPCODE_DCL_RESOURCE_STRUCTURED || opcode == OPCODE_DCL_UAV_STRUCTURED) && len >= 4) {
                    // Advance past any extended opcode tokens before reading the resource operand token.
                    int opPos = pos + 1;
                    if ((token & 0x80000000) != 0) {
                        while (opPos < pos + len && (buf.getInt(dataStart + opPos * 4) & 0x80000000) != 0) {
                            opPos++;
                        }
                        opPos++;
                    }
                    // Advance past any extended operand tokens to reach the register index dword.
                    if (opPos < pos + len) {
                        int operandToken = buf.getInt(dataStart + opPos * 4);
                        int regPos = opPos + 1;
                        if ((operandToken & 0x80000000) != 0) {
                            while (regPos < pos + len && (buf.getInt(dataStart + regPos * 4) & 0x80000000) != 0) {
                                regPos++;
                            }
                            regPos++;
                        }
                        if (regPos < pos + len - 1) {
                            int register = buf.getInt(dataStart + regPos * 4);
                            int strideBytes = buf.getInt(dataStart + (pos + len - 1) * 4);
                            if (strideBytes > 0) {
                                if (opcode == OPCODE_DCL_RESOURCE_STRUCTURED) {
                                    srvStrides.put(register, strideBytes);
                                } else {
                                    uavStrides.put(register, strideBytes);
                                }
                            }
                        }
                    }
                }
                pos += len;
            }
            break;
        }
        return new StructuredStrides(srvStrides, uavStrides);
    }

    /// Rejects subsequent usage after {@link #close()}.
    void ensureOpen() {
        if (closed) {
            throw new IllegalStateException("Compute pipeline '" + desc.label() + "' is closed");
        }
    }

    /// Returns the resolved register assignments for {@code groupIndex}.
    RegisterSlot @Unmodifiable [] groupSlots(int groupIndex) {
        return groupSlots[groupIndex];
    }

    /// Returns the immutable descriptor used to construct this compute pipeline.
    @Override
    public GPUComputePipelineDescriptor descriptor() {
        return desc;
    }

    /// Marks this compute pipeline closed and removes it from device tracking.
    /// Underlying shaders remain cached on {@link Pipelines} until device shutdown.
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        device.live.remove(this);
    }
}
