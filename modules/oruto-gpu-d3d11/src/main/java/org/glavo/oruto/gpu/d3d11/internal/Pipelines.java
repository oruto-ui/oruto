package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.shader.ui.OrutoUIShaders;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.COM.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Immutable shader pairs, input layout and fixed function state for a single D3D11 device.
@NotNullByDefault
final class Pipelines implements AutoCloseable {
    /// Created references in ownership order.
    private final ArrayList<COM> states = new ArrayList<>();
    /// Vertex programs by portable pipeline.
    final MemorySegment @Unmodifiable [] vs = new MemorySegment[GPUPipelineKind.values().length];
    /// Pixel programs by portable pipeline.
    final MemorySegment @Unmodifiable [] ps = new MemorySegment[vs.length];
    /// Blend states.
    final MemorySegment @Unmodifiable [] blends = new MemorySegment[GPUBlendState.values().length];
    /// Clamp samplers.
    final MemorySegment @Unmodifiable [] samplers = new MemorySegment[GPUFilterMode.values().length];
    /// Instance elements.
    final MemorySegment layout;
    /// Scissored triangle strips.
    final MemorySegment raster;
    /// Shared constant buffer.
    final MemorySegment uniforms;
    /// Device pointer.
    private final MemorySegment device;
    /// Lazily initialized 3D mesh pipelines and state caches.
    private final MemorySegment @Unmodifiable [] meshVs = new MemorySegment[GPU3DPipelineKind.values().length];
    private final MemorySegment @Unmodifiable [] meshPs = new MemorySegment[GPU3DPipelineKind.values().length];
    private @Nullable MemorySegment meshLayout;
    private @Nullable MemorySegment meshUniforms;
    private final MemorySegment @Nullable [] cullRasters = new MemorySegment[GPUCullMode.values().length];
    private final Map<GPUDepthState, MemorySegment> depthStates = new HashMap<>();
    /// Cached programmable vertex shaders keyed by {@link GPUShaderProgram#cacheKey()}.
    private final Map<String, MemorySegment> programmableVs = new HashMap<>();
    /// Cached programmable pixel shaders keyed by {@link GPUShaderProgram#cacheKey()}.
    private final Map<String, MemorySegment> programmablePs = new HashMap<>();
    /// Cached programmable compute shaders keyed by {@link GPUShaderProgram#cacheKey()}.
    private final Map<String, MemorySegment> programmableCs = new HashMap<>();
    /// Cached programmable input layouts keyed by vertex-layout signature plus vertex shader cache key.
    private final Map<String, MemorySegment> programmableLayouts = new HashMap<>();
    /// Per-slot dynamic staging constant buffers used when direct {@code VSSetConstantBuffers1} binding is bypassed.
    private final Map<Integer, COM> stagingCbs = new HashMap<>();
    /// Allocated byte widths for {@link #stagingCbs}.
    private final Map<Integer, Integer> stagingCbSizes = new HashMap<>();
    /// Process-wide shader cache independent of device generations.
    private static final Map<String, MemorySegment> CACHE = new HashMap<>();

    /// Creates the UI shaders and their shared input layout before accepting a device.
    Pipelines(MemorySegment device) {
        this.device = device;
        try (var arena = Arena.ofConfined()) {
            MemorySegment input = NULL;
            for (var pipeline : GPUPipelineKind.values()) {
                int i = pipeline.ordinal();
                String name = pipeline.name().toLowerCase(Locale.ROOT);
                var vertex = bytecode("vs_" + name, false);
                var pixel = bytecode("ps_" + name, false);
                vs[i] = keep(create(CreateVertexShader, device, vertex, vertex.byteSize(), NULL));
                ps[i] = keep(create(CreatePixelShader, device, pixel, pixel.byteSize(), NULL));
                if (i == 0) input = inputLayout(arena, vertex);
            }
            layout = input;
            uniforms = keep(create(CreateBuffer, device, ints(arena, 32, 0, 4, 0, 0, 0), NULL));
            raster = keep(create(CreateRasterizerState, device, ints(arena, 3, 1, 0, 0, 0, 0, 1, 1, 0, 0)));
            for (var filter : GPUFilterMode.values()) {
                var desc = ints(arena, filter == GPUFilterMode.NEAREST ? 0 : 0x15, 3, 3, 3, 0, 1, 1, 0, 0, 0, 0, 0, 0);
                samplers[filter.ordinal()] = keep(create(CreateSamplerState, device, desc));
            }
            for (var mode : GPUBlendState.values()) blends[mode.ordinal()] = blend(arena, mode);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Retains a reference until device shutdown.
    private MemorySegment keep(COM com) {
        states.add(com);
        return com.ptr();
    }

    /// Four R32G32B32A32_FLOAT per-instance elements with step rate one.
    private MemorySegment inputLayout(Arena arena, MemorySegment vertex) {
        var elements = arena.allocate(128, 8);
        var semantic = arena.allocateFrom("LANE");
        for (int i = 0; i < 4; i++) {
            elements.set(ADDRESS, i * 32L, semantic);
            MemorySegment.copy(ints(arena, i, 2, 0, i * 16, 1, 1), 0, elements, i * 32L + 8, 24);
        }
        return keep(create(CreateInputLayout, device, elements, 4, vertex, vertex.byteSize()));
    }

    /// D3D11_BLEND factors for associated linear color. Complex layer blends run in the pixel shader.
    private MemorySegment blend(Arena arena, GPUBlendState mode) {
        int zero = 1, one = 2, sa = 5, invSa = 6, da = 7, invDa = 8;
        int src = one, dst = invSa;
        switch (mode) {
            case SRC, MULTIPLY, OVERLAY, DARKEN, LIGHTEN -> dst = zero;
            case CLEAR -> { src = zero; dst = zero; }
            case DST_OVER -> { src = invDa; dst = one; }
            case SRC_IN -> { src = da; dst = zero; }
            case DST_IN -> { src = zero; dst = sa; }
            case SRC_OUT -> { src = invDa; dst = zero; }
            case DST_OUT -> src = zero;
            case SRC_ATOP -> src = da;
            case PLUS -> dst = one;
            case SCREEN -> dst = 4;
            case DUAL_SOURCE_LCD -> dst = 17;
            case SRC_OVER_PREMULTIPLIED -> { }
        }
        var desc = arena.allocate(264, 4);
        MemorySegment.copy(ints(arena, 1, src, dst, 1, src, dst == 4 ? invSa : dst == 17 ? 19 : dst, 1, 15), 0, desc, 8, 32);
        return keep(create(CreateBlendState, device, desc));
    }

    /// Lazily initializes the 3D shader pair, 64-byte vertex input layout, and 256-byte staging constant buffer.
    void ensureMesh3D() {
        if (meshLayout != null) return;
        try (var arena = Arena.ofConfined()) {
            MemorySegment input = NULL;
            for (var kind : GPU3DPipelineKind.values()) {
                int i = kind.ordinal();
                String vsName = kind == GPU3DPipelineKind.MESH_LIT
                        ? Oruto3DShaders.VS_LIT
                        : Oruto3DShaders.VS_UNLIT;
                String fsName = kind == GPU3DPipelineKind.MESH_LIT
                        ? Oruto3DShaders.FS_LIT
                        : Oruto3DShaders.FS_UNLIT;
                var vertex = bytecode(vsName, true);
                var pixel = bytecode(fsName, true);
                meshVs[i] = keep(create(CreateVertexShader, device, vertex, vertex.byteSize(), NULL));
                meshPs[i] = keep(create(CreatePixelShader, device, pixel, pixel.byteSize(), NULL));
                if (i == 0) input = meshInputLayout(arena, vertex);
            }
            meshLayout = input;
            meshUniforms = keep(create(CreateBuffer, device,
                    ints(arena, GPU3DPipelineKind.UNIFORM_SIZE_BYTES, 2, 4, 0x10000, 0, 0), NULL));
        }
    }

    /// Four R32G32B32A32_FLOAT per-vertex elements matching {@link GPU3DPipelineKind}.
    private MemorySegment meshInputLayout(Arena arena, MemorySegment vertex) {
        var elements = arena.allocate(128, 8);
        String[] semantics = {"POSITION", "NORMAL", "TEXCOORD", "COLOR"};
        for (int i = 0; i < 4; i++) {
            elements.set(ADDRESS, i * 32L, arena.allocateFrom(semantics[i]));
            // Format R32G32B32A32_FLOAT (2), input slot 0, byte offset i*16, PER_VERTEX_DATA (0), step rate 0.
            MemorySegment.copy(ints(arena, 0, 2, 0, i * 16, 0, 0), 0, elements, i * 32L + 8, 24);
        }
        return keep(create(CreateInputLayout, device, elements, 4, vertex, vertex.byteSize()));
    }

    /// Returns cached rasterizer state for {@code cullMode} with CCW front faces.
    MemorySegment rasterFor(GPUCullMode cullMode) {
        int idx = cullMode.ordinal();
        @Nullable MemorySegment cached = cullRasters[idx];
        if (cached != null) return cached;
        int d3dCull = switch (cullMode) {
            case NONE -> 1;
            case FRONT -> 2;
            case BACK -> 3;
        };
        try (var arena = Arena.ofConfined()) {
            // FillMode SOLID (3), CullMode, FrontCounterClockwise=TRUE (1), DepthClipEnable=1, ScissorEnable=1.
            cached = keep(create(CreateRasterizerState, device,
                    ints(arena, 3, d3dCull, 1, 0, 0, 0, 1, 1, 0, 0)));
        }
        cullRasters[idx] = cached;
        return cached;
    }

    /// Maps portable comparison operator onto {@code D3D11_COMPARISON_FUNC}.
    static int compareFunc(GPUCompareOp op) {
        return switch (op) {
            case LESS -> 2;
            case LESS_EQUAL -> 4;
            case GREATER -> 5;
            case GREATER_EQUAL -> 7;
            case ALWAYS -> 8;
        };
    }

    /// Returns cached depth-stencil state matching {@code state}.
    MemorySegment depthStateFor(GPUDepthState state) {
        @Nullable MemorySegment cached = depthStates.get(state);
        if (cached != null) return cached;
        int func = compareFunc(state.compareOp());
        try (var arena = Arena.ofConfined()) {
            var desc = arena.allocate(52, 4);
            desc.set(JAVA_INT, 0, state.testEnabled() ? 1 : 0);
            desc.set(JAVA_INT, 4, state.writeEnabled() ? 1 : 0);
            desc.set(JAVA_INT, 8, func);
            desc.set(JAVA_INT, 12, 0); // StencilEnable = FALSE
            desc.set(JAVA_BYTE, 16, (byte) 0xff);
            desc.set(JAVA_BYTE, 17, (byte) 0xff);
            // Default KEEP / ALWAYS stencil faces.
            MemorySegment.copy(ints(arena, 1, 1, 1, 8, 1, 1, 1, 8), 0, desc, 20, 32);
            cached = keep(create(CreateDepthStencilState, device, desc));
        }
        depthStates.put(state, cached);
        return cached;
    }

    /// Returns a cached programmable vertex shader for {@code cacheKey}, compiling {@code dxbc} on cache miss.
    MemorySegment getOrCreateVertexShader(String cacheKey, MemorySegment dxbc) {
        @Nullable MemorySegment cached = programmableVs.get(cacheKey);
        if (cached != null) return cached;
        cached = keep(create(CreateVertexShader, device, dxbc, dxbc.byteSize(), NULL));
        programmableVs.put(cacheKey, cached);
        return cached;
    }

    /// Returns a cached programmable pixel shader for {@code cacheKey}, compiling {@code dxbc} on cache miss.
    MemorySegment getOrCreatePixelShader(String cacheKey, MemorySegment dxbc) {
        @Nullable MemorySegment cached = programmablePs.get(cacheKey);
        if (cached != null) return cached;
        cached = keep(create(CreatePixelShader, device, dxbc, dxbc.byteSize(), NULL));
        programmablePs.put(cacheKey, cached);
        return cached;
    }

    /// Returns a cached programmable compute shader for {@code cacheKey}, compiling {@code dxbc} on cache miss.
    MemorySegment getOrCreateComputeShader(String cacheKey, MemorySegment dxbc) {
        @Nullable MemorySegment cached = programmableCs.get(cacheKey);
        if (cached != null) return cached;
        cached = keep(create(CreateComputeShader, device, dxbc, dxbc.byteSize(), NULL));
        programmableCs.put(cacheKey, cached);
        return cached;
    }

    /// Returns a cached {@code ID3D11InputLayout} for the descriptor's vertex layouts and vertex shader bytecode.
    MemorySegment getOrCreateInputLayout(GPURenderPipelineDescriptor desc, MemorySegment vsDxbc) {
        String key = inputLayoutCacheKey(desc);
        @Nullable MemorySegment cached = programmableLayouts.get(key);
        if (cached != null) return cached;
        int[] count = new int[1];
        try (var arena = Arena.ofConfined()) {
            var elements = D3D11RenderPipeline.buildInputElements(arena, desc, count);
            cached = keep(create(CreateInputLayout, device, elements, count[0], vsDxbc, vsDxbc.byteSize()));
        }
        programmableLayouts.put(key, cached);
        return cached;
    }

    /// Builds a deterministic cache key covering vertex input layout structure and vertex shader cache key.
    private static String inputLayoutCacheKey(GPURenderPipelineDescriptor desc) {
        var sb = new StringBuilder(128);
        sb.append(desc.vertexShader().cacheKey());
        for (var layout : desc.vertexLayouts()) {
            sb.append('|').append(layout.strideBytes()).append(':').append(layout.stepMode().ordinal());
            for (var attr : layout.attributes()) {
                sb.append(',').append(attr.semanticName()).append('#').append(attr.semanticIndex())
                        .append('@').append(attr.offsetBytes()).append('=').append(attr.format().ordinal());
            }
        }
        return sb.toString();
    }

    /// Returns a dynamic staging constant buffer for {@code registerSlot} holding at least {@code minBytes}
    /// (rounded up to a 16-byte multiple).
    MemorySegment stagingConstantBuffer(int registerSlot, int minBytes) {
        int required = (minBytes + 15) & ~15;
        if (required <= 0) required = 16;
        @Nullable Integer currentSize = stagingCbSizes.get(registerSlot);
        @Nullable COM current = stagingCbs.get(registerSlot);
        if (current != null && currentSize != null && currentSize >= required) {
            return current.ptr();
        }
        int allocated = Math.max(256, (required + 255) & ~255);
        if (current != null) {
            current.close();
        }
        COM created;
        try (var arena = Arena.ofConfined()) {
            // Usage DYNAMIC (2), BindFlags CONSTANT_BUFFER (4), CPUAccessFlags WRITE (0x10000).
            created = create(CreateBuffer, device, ints(arena, allocated, 2, 4, 0x10000, 0, 0), NULL);
        }
        stagingCbs.put(registerSlot, created);
        stagingCbSizes.put(registerSlot, allocated);
        return created.ptr();
    }

    /// Cached 3D vertex shader pointer.
    MemorySegment meshVs(GPU3DPipelineKind kind) { return meshVs[kind.ordinal()]; }
    /// Cached 3D pixel shader pointer.
    MemorySegment meshPs(GPU3DPipelineKind kind) { return meshPs[kind.ordinal()]; }
    /// Cached 3D vertex input layout pointer.
    MemorySegment meshLayout() { return Objects.requireNonNull(meshLayout); }
    /// Dedicated 256-byte constant buffer used when a draw passes a non-zero uniform offset.
    MemorySegment meshUniforms() { return Objects.requireNonNull(meshUniforms); }

    /// Retains one read-only native copy of each verified shader across devices.
    private static synchronized MemorySegment bytecode(String name, boolean mesh) {
        return CACHE.computeIfAbsent(name, key -> {
            byte[] bytes = mesh ? Oruto3DShaders.dxbcBytes(key) : OrutoUIShaders.dxbcBytes(key);
            return Arena.ofAuto().allocateFrom(JAVA_BYTE, bytes).asReadOnly();
        });
    }

    /// Releases all shaders and state objects.
    @Override public void close() {
        stagingCbs.values().forEach(COM::close);
        stagingCbs.clear();
        stagingCbSizes.clear();
        while (!states.isEmpty()) states.removeLast().close();
    }
}
