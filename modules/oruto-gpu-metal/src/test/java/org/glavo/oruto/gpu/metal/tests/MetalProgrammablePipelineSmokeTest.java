package org.glavo.oruto.gpu.metal.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.metal.MetalGPUBackend;
import org.glavo.oruto.gpu.metal.MetalGPUBackendProvider;
import org.glavo.oruto.gpu.metal.internal.MetalObjc;
import org.glavo.oruto.gpu.metal.internal.MetalProgrammableMappings;
import org.glavo.oruto.gpu.metal.internal.MetalProgrammableMappings.SlotKind;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Portable unit tests and gated macOS live GPU smoke tests for Metal programmable RHI support.
@NotNullByDefault
class MetalProgrammablePipelineSmokeTest {
    /// MSL 2.1 shader testing dynamic UBO (`buffer(0)`), vertex buffer (`[[stage_in]]` at `24 + slot`),
    /// and direct per-instance buffer (`buffer(1)`).
    private static final String INSTANCED_MSL = """
            #include <metal_stdlib>
            using namespace metal;

            struct FrameUniforms {
                float4 color;
            };

            struct VertexIn {
                float2 pos [[attribute(0)]];
            };

            struct InstanceData {
                packed_float2 offset;
            };

            struct VertexOut {
                float4 position [[position]];
                float4 color;
            };

            vertex VertexOut vs_main(
                VertexIn in [[stage_in]],
                constant FrameUniforms& uniforms [[buffer(0)]],
                const device InstanceData* instances [[buffer(1)]],
                uint iid [[instance_id]]
            ) {
                VertexOut out;
                float2 shifted = in.pos + float2(instances[iid].offset);
                out.position = float4(shifted, 0.0, 1.0);
                out.color = uniforms.color;
                return out;
            }

            fragment float4 fs_main(VertexOut in [[stage_in]]) {
                return in.color;
            }
            """;

    /// MSL 2.1 shader for depth-only pass writing a constant NDC depth from a fullscreen triangle.
    private static final String DEPTH_ONLY_MSL = """
            #include <metal_stdlib>
            using namespace metal;

            struct DepthUniforms {
                float4 depthParam;
            };

            vertex float4 vs_depth(
                constant DepthUniforms& u [[buffer(0)]],
                uint vid [[vertex_id]]
            ) {
                float2 p = float2((vid << 1) & 2, vid & 2);
                return float4(p * 2.0 - 1.0, u.depthParam.x, 1.0);
            }
            """;

    /// MSL 2.1 shader sampling a {@code depth2d} shadow map with a hardware comparison sampler.
    private static final String SHADOW_SAMPLE_MSL = """
            #include <metal_stdlib>
            using namespace metal;

            struct SampleOut {
                float4 position [[position]];
                float2 uv;
            };

            vertex SampleOut vs_sample(uint vid [[vertex_id]]) {
                float2 p = float2((vid << 1) & 2, vid & 2);
                SampleOut out;
                out.position = float4(p * 2.0 - 1.0, 0.0, 1.0);
                out.uv = float2(p.x, 1.0 - p.y);
                return out;
            }

            fragment float4 fs_sample(
                SampleOut in [[stage_in]],
                depth2d<float> shadowMap [[texture(0)]],
                sampler shadowSampler [[sampler(0)]]
            ) {
                float lit = shadowMap.sample_compare(shadowSampler, in.uv, 0.25);
                return float4(lit, 0.0, 1.0 - lit, 1.0);
            }
            """;

    /// Minimal test-only layout handle used to exercise {@link MetalProgrammableMappings#computeSlotLayout}.
    @NotNullByDefault
    private record StubBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) implements GPUBindGroupLayout {
        /// No-op for pure unit tests.
        @Override public void close() {}
    }

    /// Verifies exact {@code MTLVertexFormat} values for every {@link GPUVertexFormat}.
    @Test void vertexFormatMappings() {
        assertEquals(28, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.FLOAT32));
        assertEquals(29, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.FLOAT32X2));
        assertEquals(30, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.FLOAT32X3));
        assertEquals(31, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.FLOAT32X4));
        assertEquals(36, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.UINT32));
        assertEquals(9, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.UNORM8X4));
        assertEquals(35, MetalProgrammableMappings.vertexFormat(GPUVertexFormat.SINT32X4));
    }

    /// Verifies step functions and non-colliding vertex buffer indices {@code 24..30}.
    @Test void vertexStepAndSlotBounds() {
        assertEquals(1L, MetalProgrammableMappings.vertexStepFunction(GPUVertexStepMode.VERTEX));
        assertEquals(2L, MetalProgrammableMappings.vertexStepFunction(GPUVertexStepMode.INSTANCE));
        assertEquals(24, MetalProgrammableMappings.vertexBufferIndex(0));
        assertEquals(30, MetalProgrammableMappings.vertexBufferIndex(6));
        assertThrows(IllegalArgumentException.class, () -> MetalProgrammableMappings.vertexBufferIndex(-1));
        assertThrows(IllegalArgumentException.class, () -> MetalProgrammableMappings.vertexBufferIndex(7));
    }

    /// Verifies buffer slot mapping skips reserved {@code buffer(1)} and rejects collision with vertex slots.
    @Test void bufferSlotSkipsReservedInstanceSlot() {
        assertEquals(0, MetalProgrammableMappings.bufferSlotIndex(0));
        assertEquals(2, MetalProgrammableMappings.bufferSlotIndex(1));
        assertEquals(3, MetalProgrammableMappings.bufferSlotIndex(2));
        assertEquals(23, MetalProgrammableMappings.bufferSlotIndex(22));
        assertThrows(IllegalArgumentException.class, () -> MetalProgrammableMappings.bufferSlotIndex(-1));
        assertThrows(IllegalArgumentException.class, () -> MetalProgrammableMappings.bufferSlotIndex(23));
    }

    /// Verifies sampler filter, mip filter, address mode, compare function, and anisotropy mappings.
    @Test void samplerMappings() {
        assertEquals(0L, MetalProgrammableMappings.minMagFilter(GPUFilterMode.NEAREST));
        assertEquals(1L, MetalProgrammableMappings.minMagFilter(GPUFilterMode.LINEAR));
        assertEquals(0L, MetalProgrammableMappings.mipFilter(null));
        assertEquals(1L, MetalProgrammableMappings.mipFilter(GPUFilterMode.NEAREST));
        assertEquals(2L, MetalProgrammableMappings.mipFilter(GPUFilterMode.LINEAR));
        assertEquals(0L, MetalProgrammableMappings.addressMode(GPUAddressMode.CLAMP_TO_EDGE));
        assertEquals(2L, MetalProgrammableMappings.addressMode(GPUAddressMode.REPEAT));
        assertEquals(3L, MetalProgrammableMappings.addressMode(GPUAddressMode.MIRRORED_REPEAT));
        assertEquals(0L, MetalProgrammableMappings.samplerCompareFunction(null));
        assertEquals(1L, MetalProgrammableMappings.samplerCompareFunction(GPUCompareOp.LESS));
        assertEquals(3L, MetalProgrammableMappings.samplerCompareFunction(GPUCompareOp.LESS_EQUAL));
        assertEquals(4L, MetalProgrammableMappings.samplerCompareFunction(GPUCompareOp.GREATER));
        assertEquals(6L, MetalProgrammableMappings.samplerCompareFunction(GPUCompareOp.GREATER_EQUAL));
        assertEquals(7L, MetalProgrammableMappings.samplerCompareFunction(GPUCompareOp.ALWAYS));
        assertEquals(1L, MetalProgrammableMappings.maxAnisotropy(1.0f));
        assertEquals(4L, MetalProgrammableMappings.maxAnisotropy(4.0f));
        assertEquals(16L, MetalProgrammableMappings.maxAnisotropy(64.0f));
        assertThrows(IllegalArgumentException.class, () -> MetalProgrammableMappings.maxAnisotropy(0.5f));
        assertThrows(IllegalArgumentException.class, () -> MetalProgrammableMappings.maxAnisotropy(Float.NaN));
    }

    /// Verifies pass load/store actions, culling, primitive topology, and depth format constants.
    @Test void passAndPipelineMappings() {
        assertEquals(0L, MetalProgrammableMappings.loadAction(GPULoadAction.DONT_CARE));
        assertEquals(1L, MetalProgrammableMappings.loadAction(GPULoadAction.LOAD));
        assertEquals(2L, MetalProgrammableMappings.loadAction(GPULoadAction.CLEAR));
        assertEquals(0L, MetalProgrammableMappings.storeAction(GPUStoreOp.DISCARD));
        assertEquals(1L, MetalProgrammableMappings.storeAction(GPUStoreOp.STORE));
        assertEquals(0L, MetalProgrammableMappings.cullMode(GPUCullMode.NONE));
        assertEquals(1L, MetalProgrammableMappings.cullMode(GPUCullMode.FRONT));
        assertEquals(2L, MetalProgrammableMappings.cullMode(GPUCullMode.BACK));
        assertEquals(1L, MetalProgrammableMappings.primitiveType(GPUTopology.LINES));
        assertEquals(3L, MetalProgrammableMappings.primitiveType(GPUTopology.TRIANGLES));
        assertEquals(252, MetalProgrammableMappings.PIXEL_FORMAT_DEPTH32_FLOAT);
    }

    /// Verifies sequential slot allocation matches {@code MSLEmitter} across multiple bind groups.
    @Test void slotLayoutMatchesMSLEmitter() {
        int vf = GPUShaderStage.VERTEX.mask() | GPUShaderStage.FRAGMENT.mask();
        var group0 = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("g0", List.of(
                new GPUBindGroupLayoutEntry(3, vf, GPUBindingType.UNIFORM_BUFFER, "u1"),
                new GPUBindGroupLayoutEntry(0, vf, GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "u0"),
                new GPUBindGroupLayoutEntry(2, GPUShaderStage.FRAGMENT.mask(), GPUBindingType.SAMPLER, "s0"),
                new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT.mask(), GPUBindingType.SAMPLED_TEXTURE, "t0")
        )));
        var group1 = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("g1", List.of(
                new GPUBindGroupLayoutEntry(0, vf, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "ssbo0"),
                new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT.mask(), GPUBindingType.DEPTH_TEXTURE, "shadow"),
                new GPUBindGroupLayoutEntry(2, GPUShaderStage.FRAGMENT.mask(), GPUBindingType.COMPARISON_SAMPLER, "pcf"),
                new GPUBindGroupLayoutEntry(3, vf, GPUBindingType.UNIFORM_BUFFER, "u2")
        )));

        var layout = MetalProgrammableMappings.computeSlotLayout(List.of(group0, group1));
        assertEquals(4, layout.bufferCount());
        assertEquals(2, layout.textureCount());
        assertEquals(2, layout.samplerCount());

        var u0 = Objects.requireNonNull(layout.find(0, 0));
        assertEquals(SlotKind.BUFFER, u0.kind());
        assertEquals(0, u0.metalIndex());
        assertEquals(0, u0.dynamicOffsetIndex());

        var u1 = Objects.requireNonNull(layout.find(0, 3));
        assertEquals(SlotKind.BUFFER, u1.kind());
        assertEquals(2, u1.metalIndex());
        assertEquals(-1, u1.dynamicOffsetIndex());

        var u2 = Objects.requireNonNull(layout.find(1, 3));
        assertEquals(SlotKind.BUFFER, u2.kind());
        assertEquals(3, u2.metalIndex());

        var ssbo0 = Objects.requireNonNull(layout.find(1, 0));
        assertEquals(SlotKind.BUFFER, ssbo0.kind());
        assertEquals(4, ssbo0.metalIndex());

        var t0 = Objects.requireNonNull(layout.find(0, 1));
        assertEquals(SlotKind.TEXTURE, t0.kind());
        assertEquals(0, t0.metalIndex());

        var shadow = Objects.requireNonNull(layout.find(1, 1));
        assertEquals(SlotKind.TEXTURE, shadow.kind());
        assertEquals(1, shadow.metalIndex());

        var s0 = Objects.requireNonNull(layout.find(0, 2));
        assertEquals(SlotKind.SAMPLER, s0.kind());
        assertEquals(0, s0.metalIndex());

        var pcf = Objects.requireNonNull(layout.find(1, 2));
        assertEquals(SlotKind.SAMPLER, pcf.kind());
        assertEquals(1, pcf.metalIndex());

        // Uniforms take priority over storage buffers even when storage appears at a lower binding index.
        var mixed = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("mixed", List.of(
                new GPUBindGroupLayoutEntry(0, vf, GPUBindingType.STORAGE_BUFFER, "sb"),
                new GPUBindGroupLayoutEntry(1, vf, GPUBindingType.UNIFORM_BUFFER, "ub")
        )));
        var mixedLayout = MetalProgrammableMappings.computeSlotLayout(List.of(mixed));
        assertEquals(0, Objects.requireNonNull(mixedLayout.find(0, 1)).metalIndex());
        assertEquals(2, Objects.requireNonNull(mixedLayout.find(0, 0)).metalIndex());

        // Overflow past Metal buffer slot 23 must fail fast before colliding with vertex slot 24.
        var overflowEntries = new ArrayList<GPUBindGroupLayoutEntry>(24);
        for (int i = 0; i < 24; i++) {
            overflowEntries.add(new GPUBindGroupLayoutEntry(i, vf, GPUBindingType.UNIFORM_BUFFER, "u" + i));
        }
        var overflow = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("overflow", overflowEntries));
        assertThrows(IllegalArgumentException.class,
                () -> MetalProgrammableMappings.computeSlotLayout(List.of(overflow)));
    }

    /// Verifies native-image reachability metadata includes the new programmable draw signatures.
    @Test void metadataIncludesProgrammableDrawOpcodes() {
        String json = MetalObjc.metadata();
        assertTrue(json.contains("[\"void*\", \"void*\", \"long long\", \"long long\", \"long long\", "
                + "\"long long\", \"long long\"]"), "Missing vlllll signature");
        assertTrue(json.contains("[\"void*\", \"void*\", \"long long\", \"long long\", \"long long\", "
                + "\"void*\", \"long long\", \"long long\", \"long long\"]"), "Missing vlllplll signature");
    }

    /// Live macOS test: programmable render pass with {@link MappableRingBuffer} dynamic UBO and instanced draw.
    @Test void liveProgrammableInstancedAndRingBuffer() {
        Assumptions.assumeTrue(new MetalGPUBackendProvider().isAvailable());
        try (var device = MetalGPUBackend.createDefault()) {
            var caps = device.capabilities();
            assertTrue(caps.supportsProgrammablePipelines());
            assertFalse(caps.supportsCompute());
            assertTrue(caps.supportsStorageBuffers());
            assertEquals(256, caps.minUniformBufferOffsetAlignment());
            assertEquals(4, caps.maxColorAttachments());
            assertEquals(4, caps.maxBindGroups());

            var prog = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));

            byte[] mslBytes = INSTANCED_MSL.getBytes(StandardCharsets.UTF_8);
            var vs = new GPUShaderProgram("instanced-vs", "instanced-msl", GPUShaderStage.VERTEX,
                    "vs_main", Map.of(GPUShaderFormat.MSL_2_1, mslBytes));
            var fs = new GPUShaderProgram("instanced-fs", "instanced-msl", GPUShaderStage.FRAGMENT,
                    "fs_main", Map.of(GPUShaderFormat.MSL_2_1, mslBytes));

            var layoutDesc = new GPUBindGroupLayoutDescriptor("frame", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.VERTEX.mask() | GPUShaderStage.FRAGMENT.mask(),
                            GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "FrameUniforms")
            ));
            var vertexLayouts = List.of(
                    new GPUVertexBufferLayout(8, GPUVertexStepMode.VERTEX, List.of(
                            new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X2, "POSITION", 0))),
                    new GPUVertexBufferLayout(8, GPUVertexStepMode.INSTANCE, List.of(
                            new GPUVertexAttribute(1, 0, GPUVertexFormat.FLOAT32X2, "OFFSET", 0)))
            );

            try (var target = device.createTexture(new GPUTextureDescriptor(
                         8, 8, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(), "rt"));
                 var layout = prog.createBindGroupLayout(layoutDesc);
                 var pipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "instanced", vs, fs, vertexLayouts, List.of(layout),
                         GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.DISABLED,
                         List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));
                 var ring = new MappableRingBuffer(device, GPUBufferUsage.UNIFORM.mask(), 1024, "ubo-ring");
                 var vb = device.createBuffer(new GPUBufferDescriptor(
                         24, GPUBufferUsage.VERTEX.mask(), true, "quad-vb"));
                 var instBuf = device.createBuffer(new GPUBufferDescriptor(
                         16, GPUBufferUsage.INSTANCE.mask(), true, "inst-buf"));
                 var arena = Arena.ofConfined()) {

                float[] tri = {-1f, -1f, 3f, -1f, -1f, 3f};
                vb.upload(MemorySegment.ofArray(tri), 0, 0, 24);
                float[] offsets = {0f, 0f, 2f, 2f};
                instBuf.upload(MemorySegment.ofArray(offsets), 0, 0, 16);

                ring.beginFrame();
                var alloc0 = ring.allocate(16, 256);
                alloc0.mapped().set(ValueLayout.JAVA_FLOAT, 0, 1.0f);
                alloc0.mapped().set(ValueLayout.JAVA_FLOAT, 4, 0.0f);
                alloc0.mapped().set(ValueLayout.JAVA_FLOAT, 8, 0.0f);
                alloc0.mapped().set(ValueLayout.JAVA_FLOAT, 12, 1.0f);
                var alloc1 = ring.allocate(16, 256);
                alloc1.mapped().set(ValueLayout.JAVA_FLOAT, 0, 0.0f);
                alloc1.mapped().set(ValueLayout.JAVA_FLOAT, 4, 1.0f);
                alloc1.mapped().set(ValueLayout.JAVA_FLOAT, 8, 0.0f);
                alloc1.mapped().set(ValueLayout.JAVA_FLOAT, 12, 1.0f);
                ring.flush();

                assertSame(alloc0.buffer(), alloc1.buffer());
                try (var group = prog.createBindGroup(new GPUBindGroupDescriptor("frame-bg", layout,
                             List.of(new GPUBindGroupEntry.BufferBinding(0, alloc0.buffer(), 0, 16))));
                     var encoder = device.beginFrame()) {
                    var penc = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                    penc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "main",
                            List.of(new GPUColorAttachment(target, GPULoadOp.clear(Color.TRANSPARENT), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, 8, 8)));
                    penc.setPipeline(pipeline);
                    penc.setBindGroup(0, group, alloc1.offsetBytes());
                    penc.setVertexBuffer(0, vb, 0);
                    penc.setVertexBuffer(1, instBuf, 0);
                    penc.draw(3, 1, 0, 0);
                    penc.endProgrammableRenderPass();
                    long fence = device.submit(encoder);
                    ring.endFrame(fence);
                }

                var pixels = arena.allocate(8 * 8 * 4);
                readback.readback(target, pixels, 8 * 4);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 0) & 0xFF);
                assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 1) & 0xFF);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 2) & 0xFF);
                assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 3) & 0xFF);
            }
        }
    }

    /// Live macOS test: depth-only pass sampled later through a hardware PCF comparison sampler.
    @Test void liveDepthOnlyPassAndComparisonSampler() {
        Assumptions.assumeTrue(new MetalGPUBackendProvider().isAvailable());
        try (var device = MetalGPUBackend.createDefault()) {
            var prog = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));

            var depthVs = new GPUShaderProgram("depth-vs", "depth-only-msl", GPUShaderStage.VERTEX,
                    "vs_depth", Map.of(GPUShaderFormat.MSL_2_1, DEPTH_ONLY_MSL.getBytes(StandardCharsets.UTF_8)));
            byte[] sampleBytes = SHADOW_SAMPLE_MSL.getBytes(StandardCharsets.UTF_8);
            var sampleVs = new GPUShaderProgram("sample-vs", "shadow-sample-msl", GPUShaderStage.VERTEX,
                    "vs_sample", Map.of(GPUShaderFormat.MSL_2_1, sampleBytes));
            var sampleFs = new GPUShaderProgram("sample-fs", "shadow-sample-msl", GPUShaderStage.FRAGMENT,
                    "fs_sample", Map.of(GPUShaderFormat.MSL_2_1, sampleBytes));

            var depthLayoutDesc = new GPUBindGroupLayoutDescriptor("depth-u", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.VERTEX.mask(),
                            GPUBindingType.UNIFORM_BUFFER, "DepthUniforms")
            ));
            var sampleLayoutDesc = new GPUBindGroupLayoutDescriptor("sample-bg", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.FRAGMENT.mask(),
                            GPUBindingType.DEPTH_TEXTURE, "shadowMap"),
                    new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT.mask(),
                            GPUBindingType.COMPARISON_SAMPLER, "shadowSampler")
            ));

            try (var depthTex = device.createTexture(new GPUTextureDescriptor(
                         8, 8, GPUTextureFormat.DEPTH32_FLOAT,
                         GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(), "shadow"));
                 var colorTex = device.createTexture(new GPUTextureDescriptor(
                         8, 8, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(), "color"));
                 var depthUniforms = device.createBuffer(new GPUBufferDescriptor(
                         16, GPUBufferUsage.UNIFORM.mask(), true, "depth-u-buf"));
                 var depthLayout = prog.createBindGroupLayout(depthLayoutDesc);
                 var sampleLayout = prog.createBindGroupLayout(sampleLayoutDesc);
                 var pcfSampler = prog.createSampler(GPUSamplerDescriptor.SHADOW_PCF);
                 var depthGroup = prog.createBindGroup(new GPUBindGroupDescriptor("depth-g", depthLayout,
                         List.of(new GPUBindGroupEntry.BufferBinding(0, depthUniforms, 0, 16))));
                 var sampleGroup = prog.createBindGroup(new GPUBindGroupDescriptor("sample-g", sampleLayout,
                         List.of(
                                 new GPUBindGroupEntry.TextureBinding(0, depthTex),
                                 new GPUBindGroupEntry.SamplerBinding(1, pcfSampler))));
                 var depthPipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "depth-only", depthVs, null, List.of(), List.of(depthLayout),
                         GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.READ_WRITE_LESS,
                         List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));
                 var samplePipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "shadow-sample", sampleVs, sampleFs, List.of(), List.of(sampleLayout),
                         GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.DISABLED,
                         List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));
                 var arena = Arena.ofConfined()) {

                // Write depth = 0.75; comparing ref=0.25 <= 0.75 succeeds (lit = 1.0 -> red).
                depthUniforms.upload(MemorySegment.ofArray(new float[]{0.75f, 0f, 0f, 0f}), 0, 0, 16);

                try (var encoder = device.beginFrame()) {
                    var penc = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                    penc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "depth-pass",
                            List.of(),
                            new GPUDepthAttachment(depthTex, GPULoadOp.clear(Color.TRANSPARENT), GPUStoreOp.STORE, 1.0f),
                            new GPUViewport(0, 0, 8, 8)));
                    penc.setPipeline(depthPipeline);
                    penc.setBindGroup(0, depthGroup);
                    penc.draw(3, 1, 0, 0);
                    penc.endProgrammableRenderPass();

                    penc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "sample-pass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.TRANSPARENT), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, 8, 8)));
                    penc.setPipeline(samplePipeline);
                    penc.setBindGroup(0, sampleGroup);
                    penc.draw(3, 1, 0, 0);
                    penc.endProgrammableRenderPass();
                    device.submit(encoder);
                }

                var pixels = arena.allocate(8 * 8 * 4);
                readback.readback(colorTex, pixels, 8 * 4);
                assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 0) & 0xFF);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 1) & 0xFF);
                assertEquals(0, pixels.get(ValueLayout.JAVA_BYTE, 2) & 0xFF);
                assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 3) & 0xFF);
            }
        }
    }
}
