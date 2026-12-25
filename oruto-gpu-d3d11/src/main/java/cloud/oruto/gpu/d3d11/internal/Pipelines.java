package cloud.oruto.gpu.d3d11.internal;

import cloud.oruto.spi.gpu.*;
import java.io.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import static cloud.oruto.gpu.d3d11.internal.Call.*;
import static cloud.oruto.gpu.d3d11.internal.Com.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Immutable shader pairs, input layout and fixed function state for a single D3D11 device.
@SuppressWarnings("exports")
@NotNullByDefault
final class Pipelines implements AutoCloseable {
    /// Created references in ownership order.
    private final ArrayList<Com> states = new ArrayList<>();
    /// Vertex programs by portable pipeline.
    final MemorySegment @Unmodifiable [] vs = new MemorySegment[GpuPipelineKind.values().length];
    /// Pixel programs by portable pipeline.
    final MemorySegment @Unmodifiable [] ps = new MemorySegment[vs.length];
    /// Blend states.
    final MemorySegment @Unmodifiable [] blends = new MemorySegment[GpuBlendState.values().length];
    /// Clamp samplers.
    final MemorySegment @Unmodifiable [] samplers = new MemorySegment[GpuFilterMode.values().length];
    /// Instance elements.
    final MemorySegment layout;
    /// Scissored triangle strips.
    final MemorySegment raster;
    /// Shared constant buffer.
    final MemorySegment uniforms;
    /// Device pointer.
    private final MemorySegment device;
    /// Lazily initialized 3D mesh pipelines and state caches.
    private final MemorySegment @Unmodifiable [] meshVs = new MemorySegment[Gpu3dPipelineKind.values().length];
    private final MemorySegment @Unmodifiable [] meshPs = new MemorySegment[Gpu3dPipelineKind.values().length];
    private @Nullable MemorySegment meshLayout;
    private @Nullable MemorySegment meshUniforms;
    private final MemorySegment @Nullable [] cullRasters = new MemorySegment[GpuCullMode.values().length];
    private final Map<GpuDepthState, MemorySegment> depthStates = new HashMap<>();
    /// Process-wide shader cache independent of device generations.
    private static final Map<String, MemorySegment> CACHE = new HashMap<>();

    /// Compiles missing DXBC entries with strict warnings before accepting a device.
    Pipelines(MemorySegment device) {
        this.device = device;
        try (var arena = Arena.ofConfined()) {
            MemorySegment input = NULL;
            for (var pipeline : GpuPipelineKind.values()) {
                int i = pipeline.ordinal();
                String name = pipeline.name().toLowerCase(Locale.ROOT);
                var vertex = compiled("vs_" + name, "vs_5_0");
                var pixel = compiled("ps_" + name, "ps_5_0");
                vs[i] = keep(create(CreateVertexShader, device, vertex, vertex.byteSize(), NULL));
                ps[i] = keep(create(CreatePixelShader, device, pixel, pixel.byteSize(), NULL));
                if (i == 0) input = inputLayout(arena, vertex);
            }
            layout = input;
            uniforms = keep(create(CreateBuffer, device, ints(arena, 32, 0, 4, 0, 0, 0), NULL));
            raster = keep(create(CreateRasterizerState, device, ints(arena, 3, 1, 0, 0, 0, 0, 1, 1, 0, 0)));
            for (var filter : GpuFilterMode.values()) {
                var desc = ints(arena, filter == GpuFilterMode.NEAREST ? 0 : 0x15, 3, 3, 3, 0, 1, 1, 0, 0, 0, 0, 0, 0);
                samplers[filter.ordinal()] = keep(create(CreateSamplerState, device, desc));
            }
            for (var mode : GpuBlendState.values()) blends[mode.ordinal()] = blend(arena, mode);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Retains a reference until device shutdown.
    private MemorySegment keep(Com com) {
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
    private MemorySegment blend(Arena arena, GpuBlendState mode) {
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
    void ensureMesh3d() {
        if (meshLayout != null) return;
        try (var arena = Arena.ofConfined()) {
            MemorySegment input = NULL;
            for (var kind : Gpu3dPipelineKind.values()) {
                int i = kind.ordinal();
                String vsName = kind == Gpu3dPipelineKind.MESH_LIT
                        ? cloud.oruto.shader.ui.Oruto3dShaders.VS_LIT
                        : cloud.oruto.shader.ui.Oruto3dShaders.VS_UNLIT;
                String fsName = kind == Gpu3dPipelineKind.MESH_LIT
                        ? cloud.oruto.shader.ui.Oruto3dShaders.FS_LIT
                        : cloud.oruto.shader.ui.Oruto3dShaders.FS_UNLIT;
                var vertex = compiled3d(vsName, "vs_5_0");
                var pixel = compiled3d(fsName, "ps_5_0");
                meshVs[i] = keep(create(CreateVertexShader, device, vertex, vertex.byteSize(), NULL));
                meshPs[i] = keep(create(CreatePixelShader, device, pixel, pixel.byteSize(), NULL));
                if (i == 0) input = meshInputLayout(arena, vertex);
            }
            meshLayout = input;
            meshUniforms = keep(create(CreateBuffer, device,
                    ints(arena, Gpu3dPipelineKind.UNIFORM_SIZE_BYTES, 2, 4, 0x10000, 0, 0), NULL));
        }
    }

    /// Four R32G32B32A32_FLOAT per-vertex elements matching {@link Gpu3dPipelineKind}.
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
    MemorySegment rasterFor(GpuCullMode cullMode) {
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

    /// Returns cached depth-stencil state matching {@code state}.
    MemorySegment depthStateFor(GpuDepthState state) {
        @Nullable MemorySegment cached = depthStates.get(state);
        if (cached != null) return cached;
        int func = switch (state.compareOp()) {
            case LESS -> 2;
            case LESS_EQUAL -> 4;
            case GREATER -> 5;
            case GREATER_EQUAL -> 7;
            case ALWAYS -> 8;
        };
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

    /// Cached 3D vertex shader pointer.
    MemorySegment meshVs(Gpu3dPipelineKind kind) { return meshVs[kind.ordinal()]; }
    /// Cached 3D pixel shader pointer.
    MemorySegment meshPs(Gpu3dPipelineKind kind) { return meshPs[kind.ordinal()]; }
    /// Cached 3D vertex input layout pointer.
    MemorySegment meshLayout() { return Objects.requireNonNull(meshLayout); }
    /// Dedicated 256-byte constant buffer used when a draw passes a non-zero uniform offset.
    MemorySegment meshUniforms() { return Objects.requireNonNull(meshUniforms); }

    /// Loads or compiles one 3D shader entry point with strict warnings.
    private static synchronized MemorySegment compiled3d(String name, String profile) {
        @Nullable MemorySegment hit = CACHE.get(name);
        if (hit != null) return hit;
        byte[] code = resource(name + ".dxbc");
        if (code.length == 0) {
            compilations++;
            var source = Source3d.HLSL;
            try (var arena = Arena.ofConfined()) {
                var output = arena.allocate(ADDRESS);
                var errors = arena.allocate(ADDRESS);
                int hr = D3DCompile.result(arena.allocateFrom(JAVA_BYTE, source), (long) source.length, NULL, NULL,
                        NULL, arena.allocateFrom(name), arena.allocateFrom(profile), 0x40800, 0, output, errors);
                try (@Nullable Com diagnostics = reference(errors); @Nullable Com binary = reference(output)) {
                    if (hr < 0 || binary == null || diagnostics != null) {
                        throw new IllegalStateException(name + ": " + (diagnostics == null ? Integer.toHexString(hr)
                                : Call.blob(diagnostics.ptr()).getString(0)));
                    }
                    code = Call.blob(binary.ptr()).toArray(JAVA_BYTE);
                }
            }
        }
        if (code.length < 4 || MemorySegment.ofArray(code).get(JAVA_INT_UNALIGNED, 0) != 0x43425844) {
            throw new IllegalStateException("Invalid DXBC for " + name);
        }
        var result = Arena.ofAuto().allocateFrom(JAVA_BYTE, code).asReadOnly();
        CACHE.put(name, result);
        return result;
    }

    /// Lazy fallback avoids generating 3D HLSL source when precompiled DXBC is bundled.
    @NotNullByDefault
    private static final class Source3d {
        static final byte @Unmodifiable [] HLSL = cloud.oruto.shader.ui.Oruto3dShaders.hlslSource()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /// Loads optional precompiled bytecode.
    static byte @Unmodifiable [] resource(String name) {
        try (var in = Pipelines.class.getResourceAsStream("/cloud/oruto/gpu/d3d11/shaders/" + name)) {
            if (in != null) return in.readAllBytes();
            return new byte[0];
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /// Caches only completed compilations. Flags enable strict syntax and warnings as errors.
    private static synchronized MemorySegment compiled(String name, String profile) {
        @Nullable MemorySegment hit = CACHE.get(name);
        if (hit != null) return hit;
        byte[] code = resource(name + ".dxbc");
        if (code.length == 0) {
            compilations++;
            var source = Source.HLSL;
            try (var arena = Arena.ofConfined()) {
                var output = arena.allocate(ADDRESS);
                var errors = arena.allocate(ADDRESS);
                int hr = D3DCompile.result(arena.allocateFrom(JAVA_BYTE, source), (long) source.length, NULL, NULL,
                        NULL, arena.allocateFrom(name), arena.allocateFrom(profile), 0x40800, 0, output, errors);
                try (@Nullable Com diagnostics = reference(errors); @Nullable Com binary = reference(output)) {
                    if (hr < 0 || binary == null || diagnostics != null) {
                        throw new IllegalStateException(name + ": " + (diagnostics == null ? Integer.toHexString(hr)
                                : Call.blob(diagnostics.ptr()).getString(0)));
                    }
                    code = Call.blob(binary.ptr()).toArray(JAVA_BYTE);
                }
            }
        }
        if (code.length < 4 || MemorySegment.ofArray(code).get(JAVA_INT_UNALIGNED, 0) != 0x43425844) {
            throw new IllegalStateException("Invalid DXBC for " + name);
        }
        var result = Arena.ofAuto().allocateFrom(JAVA_BYTE, code).asReadOnly();
        CACHE.put(name, result);
        return result;
    }

    /// Takes an optional compiler output.
    private static @Nullable Com reference(MemorySegment slot) {
        var ptr = slot.get(ADDRESS, 0);
        return ptr.address() == 0 ? null : new Com(ptr);
    }

    /// Releases all shaders and state objects.
    @Override public void close() {
        while (!states.isEmpty()) states.removeLast().close();
    }

    /// Lazy fallback avoids generating shader source during a packaged launch.
    @NotNullByDefault
    private static final class Source {
        /// Shared across all stages.
        static final byte @Unmodifiable [] HLSL = cloud.oruto.shader.ui.OrutoUiShaders.hlslSource()
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /// Number of compiler requests in this process.
    static int compilations;

    /// Build entry point using exactly the runtime profiles and flags.
    public static void main(String[] args) throws IOException {
        var directory = java.nio.file.Files.createDirectories(java.nio.file.Path.of(args[0]));
        for (var pipeline : GpuPipelineKind.values()) {
            for (var stage : java.util.List.of("vs", "ps")) {
                String name = stage + "_" + pipeline.name().toLowerCase(Locale.ROOT);
                var bytes = compiled(name, stage + "_5_0").toArray(JAVA_BYTE);
                java.nio.file.Files.write(directory.resolve(name + ".dxbc"), bytes);
            }
        }
        for (var entry : java.util.List.of(
                new String[]{cloud.oruto.shader.ui.Oruto3dShaders.VS_LIT, "vs_5_0"},
                new String[]{cloud.oruto.shader.ui.Oruto3dShaders.FS_LIT, "ps_5_0"},
                new String[]{cloud.oruto.shader.ui.Oruto3dShaders.VS_UNLIT, "vs_5_0"},
                new String[]{cloud.oruto.shader.ui.Oruto3dShaders.FS_UNLIT, "ps_5_0"})) {
            var bytes = compiled3d(entry[0], entry[1]).toArray(JAVA_BYTE);
            java.nio.file.Files.write(directory.resolve(entry[0] + ".dxbc"), bytes);
        }
    }

}
