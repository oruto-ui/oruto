package org.glavo.oruto.gpu.web.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.gpu.web.WebGPUDevice;
import org.glavo.oruto.gpu.web.WebGPUTransport;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Smoke and wire-protocol verification tests for programmable pipelines across both WebGPU and WebGL2 backends.
@NotNullByDefault
final class WebGPUProgrammablePipelineSmokeTest {
    /// Sample WGSL vertex shader payload.
    private static final byte[] WGSL_VS = "@vertex fn vs_main() -> @builtin(position) vec4f { return vec4f(0.0); }"
            .getBytes(StandardCharsets.UTF_8);
    /// Sample WGSL fragment shader payload.
    private static final byte[] WGSL_FS = "@fragment fn fs_main() -> @location(0) vec4f { return vec4f(1.0); }"
            .getBytes(StandardCharsets.UTF_8);
    /// Sample ESSL 3.00 vertex shader payload.
    private static final byte[] ESSL_VS = "#version 300 es\nvoid main() { gl_Position = vec4(0.0); }"
            .getBytes(StandardCharsets.UTF_8);
    /// Sample ESSL 3.00 fragment shader payload.
    private static final byte[] ESSL_FS = "#version 300 es\nprecision highp float;\nout vec4 c;\nvoid main() { c = vec4(1.0); }"
            .getBytes(StandardCharsets.UTF_8);

    /// In-memory mock transport capturing emitted GPU_BATCH packets.
    @NotNullByDefault
    private static final class MockCanvas implements WebGPUTransport, Surface {
        /// Captured packets in submission order.
        final List<ByteBuffer> packets = new ArrayList<>();

        /// Owns itself as surface.
        @Override public Surface surface() { return this; }
        /// Fixed routing identifier.
        @Override public long surfaceId() { return 0xCAFEBABE00112233L; }
        /// Fixed surface generation.
        @Override public long surfaceGeneration() { return 1; }
        /// Always active.
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        /// Fixed metrics.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(64, 64), new IntSize(64, 64), 1, new Rect(0, 0, 0, 0));
        }
        /// No-op pacing.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// No-op wakeup.
        @Override public void requestWakeup() {}
        /// No-op close.
        @Override public void close() {}
        /// Always has capacity.
        @Override public boolean acquire(WebGPUDevice device) { return true; }
        /// No-op release.
        @Override public void release(WebGPUDevice device) {}

        /// Verifies header framing and records the immutable packet.
        @Override public void send(WebGPUDevice device, long fence, byte @Unmodifiable [] packet) {
            var buffer = ByteBuffer.wrap(packet).asReadOnlyBuffer();
            assertEquals(2, buffer.get());
            assertEquals(surfaceId(), buffer.getLong());
            assertEquals(fence, buffer.getLong());
            packets.add(buffer);
        }
    }

    /// Creates a vertex shader carrying both WGSL and ESSL 3.00 payloads.
    private static GPUShaderProgram dualVertexShader() {
        return new GPUShaderProgram(
                "instanced_vs",
                "vs-key-01",
                GPUShaderStage.VERTEX,
                "vs_main",
                Map.of(GPUShaderFormat.WGSL, WGSL_VS, GPUShaderFormat.ESSL_3_0, ESSL_VS)
        );
    }

    /// Creates a fragment shader carrying both WGSL and ESSL 3.00 payloads.
    private static GPUShaderProgram dualFragmentShader() {
        return new GPUShaderProgram(
                "instanced_fs",
                "fs-key-01",
                GPUShaderStage.FRAGMENT,
                "fs_main",
                Map.of(GPUShaderFormat.WGSL, WGSL_FS, GPUShaderFormat.ESSL_3_0, ESSL_FS)
        );
    }

    /// Reads a length-prefixed byte array from a big-endian packet buffer.
    private static byte[] readPayload(ByteBuffer buf) {
        int len = buf.getInt();
        byte[] bytes = new byte[len];
        buf.get(bytes);
        return bytes;
    }

    /// Reads a length-prefixed UTF-8 string from a big-endian packet buffer.
    private static String readUtf8(ByteBuffer buf) {
        return new String(readPayload(buf), StandardCharsets.UTF_8);
    }

    /// Verifies capabilities for both WebGPU and WebGL2 (`GLES3`).
    @Test
    void reportsProgrammableCapabilities() {
        verifyProgrammableCapabilities(GPUBackendKind.WEBGPU);
        verifyProgrammableCapabilities(GPUBackendKind.GLES3);
    }

    /// Asserts programmable capability flags and limits for the given browser backend kind.
    private static void verifyProgrammableCapabilities(GPUBackendKind backendKind) {
        var canvas = new MockCanvas();
        try (var device = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                backendKind, "Browser " + backendKind)) {
            var caps = device.capabilities();
            assertEquals(backendKind, caps.backendKind());
            assertTrue(caps.supportsProgrammablePipelines());
            assertEquals(backendKind == GPUBackendKind.WEBGPU, caps.supportsCompute());
            assertEquals(backendKind == GPUBackendKind.WEBGPU, caps.supportsStorageBuffers());
            assertEquals(256, caps.minUniformBufferOffsetAlignment());
            assertEquals(4, caps.maxColorAttachments());
            assertEquals(4, caps.maxBindGroups());
            assertSame(device, device.queryCapability(GPUProgrammableDevice.class));
        }
    }

    /// Rejects render pipeline creation when the required shader payload format for the backend is missing.
    @Test
    void rejectsMissingRequiredShaderFormat() {
        var canvas = new MockCanvas();
        var wgslOnlyVs = new GPUShaderProgram("vs", "k1", GPUShaderStage.VERTEX, "vs_main",
                Map.of(GPUShaderFormat.WGSL, WGSL_VS));
        var esslOnlyVs = new GPUShaderProgram("vs", "k2", GPUShaderStage.VERTEX, "vs_main",
                Map.of(GPUShaderFormat.ESSL_3_0, ESSL_VS));
        var vertexLayouts = List.of(new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0))));

        try (var glDevice = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                GPUBackendKind.GLES3, "WebGL2")) {
            var programmable = Objects.requireNonNull(glDevice.queryCapability(GPUProgrammableDevice.class));
            var depthOnly = new GPURenderPipelineDescriptor(
                    "depth_wgsl_only", wgslOnlyVs, null, vertexLayouts, List.of(),
                    GPUTopology.TRIANGLES, GPUCullMode.BACK,
                    new GPUDepthState(true, true, GPUCompareOp.LESS_EQUAL),
                    List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC);
            assertThrows(IllegalArgumentException.class, () -> programmable.createRenderPipeline(depthOnly));
        }

        try (var webgpuDevice = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                GPUBackendKind.WEBGPU, "WebGPU")) {
            var programmable = Objects.requireNonNull(webgpuDevice.queryCapability(GPUProgrammableDevice.class));
            var depthOnly = new GPURenderPipelineDescriptor(
                    "depth_essl_only", esslOnlyVs, null, vertexLayouts, List.of(),
                    GPUTopology.TRIANGLES, GPUCullMode.BACK,
                    new GPUDepthState(true, true, GPUCompareOp.LESS_EQUAL),
                    List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC);
            assertThrows(IllegalArgumentException.class, () -> programmable.createRenderPipeline(depthOnly));
        }
    }

    /// Encodes samplers, bind group layouts/groups, instanced + depth-only pipelines, ring-buffer dynamic UBO
    /// offsets, passes, draws, and cleanup opcodes 18..33 for both WEBGPU and GLES3, decoding every byte.
    @Test
    void encodesAndDecodesFullProgrammablePassAndCleanup() {
        verifyFullProgrammablePassAndCleanup(GPUBackendKind.WEBGPU);
        verifyFullProgrammablePassAndCleanup(GPUBackendKind.GLES3);
    }

    /// Exercises and decodes every programmable wire opcode for the given browser backend kind.
    private static void verifyFullProgrammablePassAndCleanup(GPUBackendKind backendKind) {
        var canvas = new MockCanvas();
        byte[] expectedVs = backendKind == GPUBackendKind.WEBGPU ? WGSL_VS : ESSL_VS;
        byte[] expectedFs = backendKind == GPUBackendKind.WEBGPU ? WGSL_FS : ESSL_FS;

        try (var device = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                backendKind, "Browser " + backendKind)) {
            var programmable = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));

            var colorTarget = device.createTexture(new GPUTextureDescriptor(
                    64, 64, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(), "Color"));
            var depthTarget = device.createTexture(new GPUTextureDescriptor(
                    64, 64, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(), "Depth"));
            var vertexBuf = device.createBuffer(new GPUBufferDescriptor(
                    256, GPUBufferUsage.VERTEX.mask(), true, "Vertices"));
            var instanceBuf = device.createBuffer(new GPUBufferDescriptor(
                    256, GPUBufferUsage.INSTANCE.mask(), true, "Instances"));
            var indexBuf = device.createBuffer(new GPUBufferDescriptor(
                    64, GPUBufferUsage.INDEX.mask(), true, "Indices"));
            var ring = new MappableRingBuffer(device, GPUBufferUsage.UNIFORM.mask(), 1024, "FrameUBOs");

            ring.beginFrame();
            var alloc0 = ring.allocate(64, 256);
            alloc0.mapped().set(ValueLayout.JAVA_FLOAT, 0, 1.0f);
            var alloc1 = ring.allocate(64, 256);
            assertEquals(256, alloc1.offsetBytes());
            alloc1.mapped().set(ValueLayout.JAVA_FLOAT, 0, 2.0f);
            ring.flush();

            var regularSampler = programmable.createSampler(GPUSamplerDescriptor.LINEAR_REPEAT);
            var pcfSampler = programmable.createSampler(GPUSamplerDescriptor.SHADOW_PCF);

            var layoutDesc = new GPUBindGroupLayoutDescriptor("SceneSet", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.ALL_GRAPHICS_BITS,
                            GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "FrameUniforms"),
                    new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT_BIT,
                            GPUBindingType.SAMPLED_TEXTURE, "albedoTex"),
                    new GPUBindGroupLayoutEntry(2, GPUShaderStage.FRAGMENT_BIT,
                            GPUBindingType.SAMPLER, "albedoSampler"),
                    new GPUBindGroupLayoutEntry(3, GPUShaderStage.FRAGMENT_BIT,
                            GPUBindingType.DEPTH_TEXTURE, "shadowMap"),
                    new GPUBindGroupLayoutEntry(4, GPUShaderStage.FRAGMENT_BIT,
                            GPUBindingType.COMPARISON_SAMPLER, "shadowSampler")
            ));
            var bindGroupLayout = programmable.createBindGroupLayout(layoutDesc);
            var bindGroup = programmable.createBindGroup(new GPUBindGroupDescriptor("SceneGroup", bindGroupLayout, List.of(
                    new GPUBindGroupEntry.BufferBinding(0, alloc0.buffer(), 0, 64),
                    new GPUBindGroupEntry.TextureBinding(1, colorTarget),
                    new GPUBindGroupEntry.SamplerBinding(2, regularSampler),
                    new GPUBindGroupEntry.TextureBinding(3, depthTarget),
                    new GPUBindGroupEntry.SamplerBinding(4, pcfSampler)
            )));

            var vertexLayouts = List.of(
                    new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                            new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0))),
                    new GPUVertexBufferLayout(16, GPUVertexStepMode.INSTANCE, List.of(
                            new GPUVertexAttribute(1, 0, GPUVertexFormat.FLOAT32X4, "TEXCOORD", 1)))
            );
            var instancedPipeline = programmable.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "instanced_color", dualVertexShader(), dualFragmentShader(),
                    vertexLayouts, List.of(bindGroupLayout),
                    GPUTopology.TRIANGLES, GPUCullMode.BACK,
                    new GPUDepthState(true, true, GPUCompareOp.LESS),
                    List.of(GPUTextureFormat.RGBA8_UNORM), GPUTextureFormat.DEPTH32_FLOAT,
                    GPUBlendState.SRC_OVER_PREMULTIPLIED));
            var depthOnlyPipeline = programmable.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "shadow_depth", dualVertexShader(), null,
                    List.of(vertexLayouts.getFirst()), List.of(),
                    GPUTopology.TRIANGLES, GPUCullMode.FRONT,
                    new GPUDepthState(true, true, GPUCompareOp.LESS_EQUAL),
                    List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));

            var vp = new GPUViewport(0, 0, 64, 64);
            try (var encoder = device.beginFrame()) {
                var pEncoder = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));

                // Depth-only pass
                pEncoder.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                        "shadow", List.of(),
                        new GPUDepthAttachment(depthTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                        vp));
                pEncoder.setPipeline(depthOnlyPipeline);
                pEncoder.setVertexBuffer(0, vertexBuf, 0);
                pEncoder.setScissor(4, 4, 32, 32);
                pEncoder.draw(3, 1, 0, 0);
                pEncoder.endProgrammableRenderPass();

                // Color + depth instanced pass with dynamic UBO offset 256
                pEncoder.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                        "main",
                        List.of(new GPUColorAttachment(colorTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                        new GPUDepthAttachment(depthTarget, GPULoadOp.load(), GPUStoreOp.STORE, 1.0f),
                        vp));
                pEncoder.setPipeline(instancedPipeline);
                pEncoder.setBindGroup(0, bindGroup, alloc1.offsetBytes());
                pEncoder.setVertexBuffer(0, vertexBuf, 0);
                pEncoder.setVertexBuffer(1, instanceBuf, 16);
                pEncoder.setIndexBuffer(indexBuf, 4);
                pEncoder.setScissor(0, 0, 64, 64);
                pEncoder.drawIndexed(6, 4, 0, 2, 1);
                pEncoder.endProgrammableRenderPass();

                long fence = device.submit(encoder);
                ring.endFrame(fence);
                assertEquals(1, fence);
            }

            // Close programmable resources in a follow-up batch to verify opcodes 19, 21, 23, 25.
            instancedPipeline.close();
            instancedPipeline.close(); // idempotent
            depthOnlyPipeline.close();
            bindGroup.close();
            bindGroupLayout.close();
            regularSampler.close();
            pcfSampler.close();
            try (var encoder = device.beginFrame()) {
                device.submit(encoder);
            }

            ring.close();
            indexBuf.close();
            instanceBuf.close();
            vertexBuf.close();
            depthTarget.close();
            colorTarget.close();
        }

        assertEquals(2, canvas.packets.size());

        // Decode packet 0 op-by-op and verify programmable opcodes 18, 20, 22, 24, 26..33, and reused 8.
        var p0 = canvas.packets.getFirst();
        int opCount0 = p0.getInt();
        var seenOps0 = new ArrayList<Integer>();
        int sampler18Count = 0;
        int pipeline24Count = 0;
        int pass26Count = 0;
        boolean sawDynamicOffset256 = false;
        boolean sawInstancedDrawIndexed = false;
        for (int i = 0; i < opCount0; i++) {
            int op = Byte.toUnsignedInt(p0.get());
            seenOps0.add(op);
            switch (op) {
                case 1 -> { p0.getInt(); p0.getInt(); p0.getInt(); } // createBuffer
                case 2 -> { p0.getInt(); p0.getInt(); readPayload(p0); } // uploadBuffer
                case 4 -> { p0.getInt(); p0.getInt(); p0.getInt(); p0.get(); p0.getInt(); } // createTexture
                case 8 -> { p0.getInt(); p0.getInt(); p0.getInt(); p0.getInt(); } // setScissor
                case 18 -> {
                    p0.getInt(); // id
                    p0.get(); p0.get(); p0.get(); // min, mag, mip
                    p0.get(); p0.get(); p0.get(); // addrU, V, W
                    int cmp = p0.get();
                    float aniso = p0.getFloat();
                    if (sampler18Count == 0) {
                        assertEquals(-1, cmp);
                    } else {
                        assertEquals(GPUCompareOp.LESS_EQUAL.ordinal(), cmp);
                    }
                    assertEquals(1.0f, aniso);
                    sampler18Count++;
                }
                case 20 -> {
                    p0.getInt(); // id
                    int count = p0.getInt();
                    assertEquals(5, count);
                    for (int e = 0; e < count; e++) {
                        p0.getInt(); p0.getInt(); p0.get();
                        readUtf8(p0);
                    }
                }
                case 22 -> {
                    p0.getInt(); p0.getInt(); // id, layoutId
                    int count = p0.getInt();
                    assertEquals(5, count);
                    for (int e = 0; e < count; e++) {
                        p0.getInt(); // binding
                        int kind = p0.get();
                        if (kind == 0) { p0.getInt(); p0.getLong(); p0.getLong(); }
                        else if (kind == 1 || kind == 2) { p0.getInt(); }
                        else fail("Unexpected bind group entry kind: " + kind);
                    }
                }
                case 24 -> {
                    p0.getInt(); // id
                    assertFalse(readUtf8(p0).isBlank()); // cacheKey
                    assertEquals("vs_main", readUtf8(p0));
                    assertArrayEquals(expectedVs, readPayload(p0));
                    int hasFs = Byte.toUnsignedInt(p0.get());
                    if (pipeline24Count == 0) {
                        assertEquals(1, hasFs);
                        assertEquals("fs_main", readUtf8(p0));
                        assertArrayEquals(expectedFs, readPayload(p0));
                    } else {
                        assertEquals(0, hasFs);
                    }
                    int vlCount = p0.getInt();
                    for (int v = 0; v < vlCount; v++) {
                        p0.getInt(); // stride
                        int stepMode = p0.get();
                        if (v == 1) assertEquals(GPUVertexStepMode.INSTANCE.ordinal(), stepMode);
                        int attrCount = p0.getInt();
                        for (int a = 0; a < attrCount; a++) {
                            p0.getInt(); p0.getInt(); p0.get(); readUtf8(p0); p0.getInt();
                        }
                    }
                    int bglCount = p0.getInt();
                    for (int b = 0; b < bglCount; b++) p0.getInt();
                    p0.get(); p0.get(); p0.get(); p0.get(); p0.get(); // topo, cull, dTest, dWrite, dCmp
                    int cfCount = p0.getInt();
                    for (int c = 0; c < cfCount; c++) p0.get();
                    assertEquals(GPUTextureFormat.DEPTH32_FLOAT.ordinal(), Byte.toUnsignedInt(p0.get()));
                    p0.get(); // blend
                    pipeline24Count++;
                }
                case 26 -> {
                    int colorCount = p0.getInt();
                    for (int c = 0; c < colorCount; c++) {
                        p0.getInt(); p0.get(); p0.get();
                        p0.getFloat(); p0.getFloat(); p0.getFloat(); p0.getFloat();
                    }
                    int hasDepth = p0.get();
                    assertEquals(1, hasDepth);
                    p0.getInt(); p0.get(); p0.get(); p0.getFloat();
                    p0.getInt(); p0.getInt(); p0.getInt(); p0.getInt();
                    if (pass26Count == 0) assertEquals(0, colorCount);
                    else assertEquals(1, colorCount);
                    pass26Count++;
                }
                case 27 -> p0.getInt(); // setPipeline
                case 28 -> {
                    assertEquals(0, p0.getInt()); // groupIndex
                    p0.getInt(); // groupId
                    int dynCount = p0.getInt();
                    assertEquals(1, dynCount);
                    assertEquals(256, p0.getInt());
                    sawDynamicOffset256 = true;
                }
                case 29 -> { p0.getInt(); p0.getInt(); p0.getLong(); } // setVertexBuffer
                case 30 -> { p0.getInt(); assertEquals(4L, p0.getLong()); } // setIndexBuffer
                case 31 -> { p0.getInt(); p0.getInt(); p0.getInt(); p0.getInt(); } // draw
                case 32 -> {
                    assertEquals(6, p0.getInt());
                    assertEquals(4, p0.getInt());
                    assertEquals(0, p0.getInt());
                    assertEquals(2, p0.getInt());
                    assertEquals(1, p0.getInt());
                    sawInstancedDrawIndexed = true;
                }
                case 33 -> {} // endProgrammableRenderPass
                default -> fail("Unexpected opcode in packet 0: " + op);
            }
        }
        assertFalse(p0.hasRemaining());
        assertEquals(2, sampler18Count);
        assertEquals(2, pipeline24Count);
        assertEquals(2, pass26Count);
        assertTrue(sawDynamicOffset256);
        assertTrue(sawInstancedDrawIndexed);
        assertTrue(seenOps0.containsAll(List.of(8, 18, 20, 22, 24, 26, 27, 28, 29, 30, 31, 32, 33)));

        // Decode packet 1 and verify close opcodes 19, 21, 23, 25 (with idempotent duplicate close ignored).
        var p1 = canvas.packets.get(1);
        int opCount1 = p1.getInt();
        var closeOps = new ArrayList<Integer>();
        for (int i = 0; i < opCount1; i++) {
            int op = Byte.toUnsignedInt(p1.get());
            p1.getInt();
            closeOps.add(op);
        }
        assertFalse(p1.hasRemaining());
        assertEquals(List.of(25, 25, 23, 21, 19, 19), closeOps);
    }

    /// Rejects misaligned dynamic uniform buffer offsets and mismatched pass/pipeline attachment formats.
    @Test
    void validatesDynamicOffsetsAndPipelineCompatibility() {
        var canvas = new MockCanvas();
        try (var device = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                GPUBackendKind.WEBGPU, "WebGPU")) {
            var programmable = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var colorTarget = device.createTexture(new GPUTextureDescriptor(
                    32, 32, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.RENDER_TARGET.mask(), "Color"));
            var depthTarget = device.createTexture(new GPUTextureDescriptor(
                    32, 32, GPUTextureFormat.DEPTH32_FLOAT, GPUTextureUsage.DEPTH_ATTACHMENT.mask(), "Depth"));
            var ubo = device.createBuffer(new GPUBufferDescriptor(
                    512, GPUBufferUsage.UNIFORM.mask(), true, "UBO"));
            var layout = programmable.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("L", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.VERTEX_BIT,
                            GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "U"))));
            var group = programmable.createBindGroup(new GPUBindGroupDescriptor("G", layout, List.of(
                    new GPUBindGroupEntry.BufferBinding(0, ubo, 0, 64))));
            var colorPipeline = programmable.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "color_pipe", dualVertexShader(), dualFragmentShader(),
                    List.of(new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                            new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0)))),
                    List.of(layout), GPUTopology.TRIANGLES, GPUCullMode.NONE,
                    new GPUDepthState(false, false, GPUCompareOp.ALWAYS),
                    List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC_OVER_PREMULTIPLIED));
            var bgraPipeline = programmable.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "bgra_pipe", dualVertexShader(), dualFragmentShader(),
                    List.of(new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                            new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0)))),
                    List.of(layout), GPUTopology.TRIANGLES, GPUCullMode.NONE,
                    new GPUDepthState(false, false, GPUCompareOp.ALWAYS),
                    List.of(GPUTextureFormat.BGRA8_UNORM), null, GPUBlendState.SRC_OVER_PREMULTIPLIED));

            try (var encoder = device.beginFrame()) {
                var pEncoder = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                // Calling setPipeline before pass throws.
                assertThrows(IllegalStateException.class, () -> pEncoder.setPipeline(colorPipeline));

                pEncoder.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                        "main",
                        List.of(new GPUColorAttachment(colorTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                        null,
                        new GPUViewport(0, 0, 32, 32)));

                // Mismatched color format fails fast.
                assertThrows(IllegalArgumentException.class, () -> pEncoder.setPipeline(bgraPipeline));

                pEncoder.setPipeline(colorPipeline);
                // Misaligned dynamic offset fails fast (must be 256-byte aligned).
                assertThrows(IllegalArgumentException.class, () -> pEncoder.setBindGroup(0, group, 64));
                // Wrong dynamic offset count fails fast.
                assertThrows(IllegalArgumentException.class, () -> pEncoder.setBindGroup(0, group));

                // Valid binding succeeds.
                pEncoder.setBindGroup(0, group, 256);
                pEncoder.endProgrammableRenderPass();

                // Depth-only pipeline is incompatible with color pass.
                var depthPipe = programmable.createRenderPipeline(new GPURenderPipelineDescriptor(
                        "depth_pipe", dualVertexShader(), null,
                        List.of(new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0)))),
                        List.of(), GPUTopology.TRIANGLES, GPUCullMode.BACK,
                        new GPUDepthState(true, true, GPUCompareOp.LESS),
                        List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));
                pEncoder.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                        "color_only",
                        List.of(new GPUColorAttachment(colorTarget, GPULoadOp.load(), GPUStoreOp.STORE)),
                        new GPUDepthAttachment(depthTarget, GPULoadOp.load(), GPUStoreOp.STORE, 1.0f),
                        new GPUViewport(0, 0, 32, 32)));
                assertThrows(IllegalArgumentException.class, () -> pEncoder.setPipeline(depthPipe));
                pEncoder.endProgrammableRenderPass();

                device.submit(encoder);
            }
        }
    }
}
