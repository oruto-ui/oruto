package org.glavo.oruto.gpu.metal.internal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUAddressMode;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayout;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUCompareOp;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPULoadAction;
import org.glavo.oruto.spi.gpu.GPUStoreOp;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.glavo.oruto.spi.gpu.GPUVertexFormat;
import org.glavo.oruto.spi.gpu.GPUVertexStepMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Pure Metal enum mappings and resource-slot layout computation matching {@code MSLEmitter}.
@NotNullByDefault
public final class MetalProgrammableMappings {
    /// First Metal buffer slot reserved for vertex and instance streams so uniform/storage buffers never collide.
    public static final int VERTEX_BUFFER_BASE = 24;
    /// Metal guarantees 31 buffer binding slots ({@code 0..30}) per stage.
    public static final int MAX_BUFFER_SLOTS = 31;
    /// Maximum number of vertex/instance buffer slots mapped at {@code VERTEX_BUFFER_BASE + slot}.
    public static final int MAX_VERTEX_BUFFER_SLOTS = MAX_BUFFER_SLOTS - VERTEX_BUFFER_BASE;
    /// Metal buffer slot reserved by {@code MSLEmitter} for direct per-instance device buffer fetches.
    public static final int INSTANCE_DIRECT_BUFFER_INDEX = 1;
    /// {@code MTLPixelFormatDepth32Float}.
    public static final int PIXEL_FORMAT_DEPTH32_FLOAT = 252;
    /// {@code MTLIndexTypeUInt32}.
    public static final long INDEX_TYPE_UINT32 = 1L;
    /// {@code MTLWindingCounterClockwise}.
    public static final long WINDING_COUNTER_CLOCKWISE = 1L;
    /// Required constant-buffer offset alignment in bytes on macOS Metal.
    public static final int MIN_UNIFORM_BUFFER_OFFSET_ALIGNMENT = 256;

    /// Resource class in Metal's separate buffer, texture, and sampler binding namespaces.
    @NotNullByDefault
    public enum SlotKind {
        /// Bound with {@code set*Buffer:offset:atIndex:}.
        BUFFER,
        /// Bound with {@code set*Texture:atIndex:}.
        TEXTURE,
        /// Bound with {@code set*SamplerState:atIndex:}.
        SAMPLER
    }

    /// Resolved Metal slot mapping for one declared bind-group layout entry.
    @NotNullByDefault
    public record SlotBinding(
            int groupIndex,
            int binding,
            int stageMask,
            GPUBindingType type,
            SlotKind kind,
            int metalIndex,
            int dynamicOffsetIndex
    ) {}

    /// Precomputed Metal slot tables for all bind-group layouts of a programmable pipeline.
    @NotNullByDefault
    public record PipelineSlotLayout(
            @Unmodifiable List<@Unmodifiable List<SlotBinding>> groups,
            int bufferCount,
            int textureCount,
            int samplerCount
    ) {
        /// Returns the slot mapping for {@code (groupIndex, binding)}, or {@code null} when absent.
        public @Nullable SlotBinding find(int groupIndex, int binding) {
            if (groupIndex < 0 || groupIndex >= groups.size()) {
                return null;
            }
            for (var slot : groups.get(groupIndex)) {
                if (slot.binding() == binding) {
                    return slot;
                }
            }
            return null;
        }
    }

    /// Static mapping helpers only.
    private MetalProgrammableMappings() {}

    /// Maps an SPI vertex attribute format to its {@code MTLVertexFormat} constant.
    public static int vertexFormat(GPUVertexFormat format) {
        Objects.requireNonNull(format, "format");
        return switch (format) {
            case FLOAT32 -> 28; // MTLVertexFormatFloat
            case FLOAT32X2 -> 29; // MTLVertexFormatFloat2
            case FLOAT32X3 -> 30; // MTLVertexFormatFloat3
            case FLOAT32X4 -> 31; // MTLVertexFormatFloat4
            case UINT32 -> 36; // MTLVertexFormatUInt
            case UNORM8X4 -> 9; // MTLVertexFormatUChar4Normalized
            case SINT32X4 -> 35; // MTLVertexFormatInt4
        };
    }

    /// Maps a vertex buffer step mode to its {@code MTLVertexStepFunction} constant.
    public static long vertexStepFunction(GPUVertexStepMode stepMode) {
        Objects.requireNonNull(stepMode, "stepMode");
        return switch (stepMode) {
            case VERTEX -> 1L; // MTLVertexStepFunctionPerVertex
            case INSTANCE -> 2L; // MTLVertexStepFunctionPerInstance
        };
    }

    /// Validates {@code slot} and returns its Metal vertex buffer index ({@code VERTEX_BUFFER_BASE + slot}).
    public static int vertexBufferIndex(int slot) {
        if (slot < 0 || slot >= MAX_VERTEX_BUFFER_SLOTS) {
            throw new IllegalArgumentException(
                    "Vertex buffer slot " + slot + " out of Metal range [0, " + (MAX_VERTEX_BUFFER_SLOTS - 1) + "]");
        }
        return VERTEX_BUFFER_BASE + slot;
    }

    /// Maps a sequential uniform/storage buffer index to its Metal buffer index, skipping {@code buffer(1)}
    /// which {@code MSLEmitter} reserves for per-instance {@code instances} fetches.
    public static int bufferSlotIndex(int sequentialBufferIndex) {
        if (sequentialBufferIndex < 0) {
            throw new IllegalArgumentException("Buffer index must be non-negative: " + sequentialBufferIndex);
        }
        int metalIndex = sequentialBufferIndex == 0 ? 0 : sequentialBufferIndex + 1;
        if (metalIndex >= VERTEX_BUFFER_BASE) {
            throw new IllegalArgumentException(
                    "Too many buffer bindings for Metal slot range [0, " + (VERTEX_BUFFER_BASE - 1)
                            + "] excluding reserved buffer(1)");
        }
        return metalIndex;
    }

    /// Maps a minification or magnification filter to {@code MTLSamplerMinMagFilter}.
    public static long minMagFilter(GPUFilterMode mode) {
        Objects.requireNonNull(mode, "mode");
        return switch (mode) {
            case NEAREST -> 0L; // MTLSamplerMinMagFilterNearest
            case LINEAR -> 1L; // MTLSamplerMinMagFilterLinear
        };
    }

    /// Maps a mip filter to {@code MTLSamplerMipFilter}; {@code null} selects {@code NotMipmapped}.
    public static long mipFilter(@Nullable GPUFilterMode mode) {
        if (mode == null) {
            return 0L; // MTLSamplerMipFilterNotMipmapped
        }
        return switch (mode) {
            case NEAREST -> 1L; // MTLSamplerMipFilterNearest
            case LINEAR -> 2L; // MTLSamplerMipFilterLinear
        };
    }

    /// Maps a texture coordinate wrap mode to {@code MTLSamplerAddressMode}.
    public static long addressMode(GPUAddressMode mode) {
        Objects.requireNonNull(mode, "mode");
        return switch (mode) {
            case CLAMP_TO_EDGE -> 0L; // MTLSamplerAddressModeClampToEdge
            case REPEAT -> 2L; // MTLSamplerAddressModeRepeat
            case MIRRORED_REPEAT -> 3L; // MTLSamplerAddressModeMirrorRepeat
        };
    }

    /// Maps a comparison operator to {@code MTLCompareFunction}.
    public static long compareFunction(GPUCompareOp op) {
        Objects.requireNonNull(op, "op");
        return switch (op) {
            case LESS -> 1L; // MTLCompareFunctionLess
            case LESS_EQUAL -> 3L; // MTLCompareFunctionLessEqual
            case GREATER -> 4L; // MTLCompareFunctionGreater
            case GREATER_EQUAL -> 6L; // MTLCompareFunctionGreaterEqual
            case ALWAYS -> 7L; // MTLCompareFunctionAlways
        };
    }

    /// Maps an optional sampler comparison operator to {@code MTLCompareFunction}; {@code null} disables comparison.
    public static long samplerCompareFunction(@Nullable GPUCompareOp op) {
        return op == null ? 0L /* MTLCompareFunctionNever */ : compareFunction(op);
    }

    /// Maps a render-pass attachment load action to {@code MTLLoadAction}.
    public static long loadAction(GPULoadAction action) {
        Objects.requireNonNull(action, "action");
        return switch (action) {
            case DONT_CARE -> 0L; // MTLLoadActionDontCare
            case LOAD -> 1L; // MTLLoadActionLoad
            case CLEAR -> 2L; // MTLLoadActionClear
        };
    }

    /// Maps a render-pass attachment store action to {@code MTLStoreAction}.
    public static long storeAction(GPUStoreOp storeOp) {
        Objects.requireNonNull(storeOp, "storeOp");
        return switch (storeOp) {
            case DISCARD -> 0L; // MTLStoreActionDontCare
            case STORE -> 1L; // MTLStoreActionStore
        };
    }

    /// Maps a triangle face culling mode to {@code MTLCullMode}.
    public static long cullMode(GPUCullMode cullMode) {
        Objects.requireNonNull(cullMode, "cullMode");
        return switch (cullMode) {
            case NONE -> 0L; // MTLCullModeNone
            case FRONT -> 1L; // MTLCullModeFront
            case BACK -> 2L; // MTLCullModeBack
        };
    }

    /// Maps a primitive topology to {@code MTLPrimitiveType}.
    public static long primitiveType(GPUTopology topology) {
        Objects.requireNonNull(topology, "topology");
        return switch (topology) {
            case LINES -> 1L; // MTLPrimitiveTypeLine
            case TRIANGLES -> 3L; // MTLPrimitiveTypeTriangle
        };
    }

    /// Clamps requested anisotropy into Metal's valid integer range {@code [1, 16]}.
    public static long maxAnisotropy(float maxAnisotropy) {
        if (!Float.isFinite(maxAnisotropy) || maxAnisotropy < 1.0f) {
            throw new IllegalArgumentException(
                    "maxAnisotropy must be finite and at least 1.0f: " + maxAnisotropy);
        }
        return Math.clamp(Math.round((double) maxAnisotropy), 1L, 16L);
    }

    /// Computes sequential Metal buffer, texture, and sampler slot indices across {@code (groupIndex, binding)}
    /// matching {@code MSLEmitter}: uniform buffers are assigned first ({@code u -> u == 0 ? 0 : u + 1}),
    /// followed by storage buffers in the same skipped-slot sequence; textures and samplers each receive
    /// dense zero-based indices in ascending {@code (groupIndex, binding)} order.
    public static PipelineSlotLayout computeSlotLayout(List<GPUBindGroupLayout> bindGroupLayouts) {
        Objects.requireNonNull(bindGroupLayouts, "bindGroupLayouts");
        var perGroupEntries = new ArrayList<@Unmodifiable List<GPUBindGroupLayoutEntry>>(bindGroupLayouts.size());
        var perGroupResults = new ArrayList<List<SlotBinding>>(bindGroupLayouts.size());
        var dynamicIndices = new HashMap<Long, Integer>();

        for (int g = 0; g < bindGroupLayouts.size(); g++) {
            var sorted = new ArrayList<>(bindGroupLayouts.get(g).descriptor().entries());
            sorted.sort(Comparator.comparingInt(GPUBindGroupLayoutEntry::binding));
            int dynamicIdx = 0;
            for (var entry : sorted) {
                if (entry.type() == GPUBindingType.DYNAMIC_UNIFORM_BUFFER) {
                    dynamicIndices.put(slotKey(g, entry.binding()), dynamicIdx++);
                }
            }
            perGroupEntries.add(List.copyOf(sorted));
            perGroupResults.add(new ArrayList<>(sorted.size()));
        }

        int bufferSeq = 0;
        // Pass 1: uniform buffers first so indices always match MSLEmitter hlslRegister() values.
        for (int g = 0; g < perGroupEntries.size(); g++) {
            for (var entry : perGroupEntries.get(g)) {
                if (entry.type() == GPUBindingType.UNIFORM_BUFFER
                        || entry.type() == GPUBindingType.DYNAMIC_UNIFORM_BUFFER) {
                    int metalIndex = bufferSlotIndex(bufferSeq++);
                    int dynamicIndex = dynamicIndices.getOrDefault(slotKey(g, entry.binding()), -1);
                    perGroupResults.get(g).add(new SlotBinding(
                            g, entry.binding(), entry.stageMask(), entry.type(),
                            SlotKind.BUFFER, metalIndex, dynamicIndex));
                }
            }
        }
        // Pass 2: storage buffers follow uniform buffers using the same buffer(1)-skipping scheme.
        for (int g = 0; g < perGroupEntries.size(); g++) {
            for (var entry : perGroupEntries.get(g)) {
                if (entry.type() == GPUBindingType.READ_ONLY_STORAGE_BUFFER
                        || entry.type() == GPUBindingType.STORAGE_BUFFER) {
                    int metalIndex = bufferSlotIndex(bufferSeq++);
                    perGroupResults.get(g).add(new SlotBinding(
                            g, entry.binding(), entry.stageMask(), entry.type(),
                            SlotKind.BUFFER, metalIndex, -1));
                }
            }
        }
        // Pass 3: textures and samplers receive dense sequential indices.
        int textureSeq = 0;
        int samplerSeq = 0;
        for (int g = 0; g < perGroupEntries.size(); g++) {
            for (var entry : perGroupEntries.get(g)) {
                switch (entry.type()) {
                    case SAMPLED_TEXTURE, DEPTH_TEXTURE, STORAGE_TEXTURE ->
                            perGroupResults.get(g).add(new SlotBinding(
                                    g, entry.binding(), entry.stageMask(), entry.type(),
                                    SlotKind.TEXTURE, textureSeq++, -1));
                    case SAMPLER, COMPARISON_SAMPLER ->
                            perGroupResults.get(g).add(new SlotBinding(
                                    g, entry.binding(), entry.stageMask(), entry.type(),
                                    SlotKind.SAMPLER, samplerSeq++, -1));
                    case UNIFORM_BUFFER, DYNAMIC_UNIFORM_BUFFER, READ_ONLY_STORAGE_BUFFER, STORAGE_BUFFER -> {
                        // Already assigned in passes 1 and 2.
                    }
                }
            }
        }

        var immutableGroups = new ArrayList<@Unmodifiable List<SlotBinding>>(perGroupResults.size());
        for (var groupList : perGroupResults) {
            groupList.sort(Comparator.comparingInt(SlotBinding::binding));
            immutableGroups.add(List.copyOf(groupList));
        }
        return new PipelineSlotLayout(List.copyOf(immutableGroups), bufferSeq, textureSeq, samplerSeq);
    }

    /// Packs {@code (groupIndex, binding)} into a unique lookup key.
    private static long slotKey(int groupIndex, int binding) {
        return (((long) groupIndex) << 32) | (binding & 0xFFFFFFFFL);
    }
}
