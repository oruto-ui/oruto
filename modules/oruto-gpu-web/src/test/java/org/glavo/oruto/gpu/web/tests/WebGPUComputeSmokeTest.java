package org.glavo.oruto.gpu.web.tests;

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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Smoke and wire-protocol verification tests for compute pipelines and compute passes across WebGPU and WebGL2.
@NotNullByDefault
final class WebGPUComputeSmokeTest {
    /// Sample WGSL compute shader payload.
    private static final byte[] WGSL_CS = """
            @group(0) @binding(0) var<storage, read_write> outputBuf: array<u32>;
            @compute @workgroup_size(8, 1, 1)
            fn cs_main(@builtin(global_invocation_id) id: vec3u) {
                outputBuf[id.x] = id.x;
            }
            """.getBytes(StandardCharsets.UTF_8);

    /// Sample ESSL 3.00 payload used to verify missing-WGSL rejection.
    private static final byte[] ESSL_ONLY = "#version 300 es\nvoid main() {}"
            .getBytes(StandardCharsets.UTF_8);

    /// In-memory mock transport capturing emitted GPU_BATCH packets.
    @NotNullByDefault
    private static final class MockCanvas implements WebGPUTransport, Surface {
        /// Captured packets in submission order.
        final List<ByteBuffer> packets = new ArrayList<>();

        /// Owns itself as surface.
        @Override public Surface surface() { return this; }
        /// Fixed routing identifier.
        @Override public long surfaceId() { return 0xDEADBEEF12345678L; }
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

    /// Creates a compute shader carrying a WGSL payload.
    private static GPUShaderProgram wgslComputeShader() {
        return new GPUShaderProgram(
                "fill_cs",
                "cs-key-01",
                GPUShaderStage.COMPUTE,
                "cs_main",
                Map.of(GPUShaderFormat.WGSL, WGSL_CS)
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

    /// Verifies WebGPU advertises compute support, creates storage resources and compute pipeline,
    /// encodes opcodes 34..41 with exact binary framing, and emits close opcode 35 idempotently.
    @Test
    void webgpuEncodesAndDecodesComputePipelinePassBarrierAndCleanup() {
        var canvas = new MockCanvas();
        int storageBufId;
        int readOnlyBufId;
        int uboId;
        int storageTexId;
        int layoutId;
        int groupId;
        int pipelineId;
        String expectedCacheKey;

        try (var device = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                GPUBackendKind.WEBGPU, "Browser WebGPU")) {
            var caps = device.capabilities();
            assertTrue(caps.supportsCompute());
            assertTrue(caps.supportsStorageBuffers());
            var programmable = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));

            var storageBuf = device.createBuffer(new GPUBufferDescriptor(
                    256, GPUBufferUsage.STORAGE.mask(), false, "OutputSSBO"));
            var readOnlyBuf = device.createBuffer(new GPUBufferDescriptor(
                    256, GPUBufferUsage.STORAGE_READ.mask(), true, "InputSSBO"));
            var ubo = device.createBuffer(new GPUBufferDescriptor(
                    512, GPUBufferUsage.UNIFORM.mask(), true, "ParamsUBO"));
            var storageTex = device.createTexture(new GPUTextureDescriptor(
                    32, 32, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.SAMPLED.mask(), "OutputUAV"));

            var layoutDesc = new GPUBindGroupLayoutDescriptor("ComputeSet", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT,
                            GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "Params"),
                    new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE_BIT,
                            GPUBindingType.READ_ONLY_STORAGE_BUFFER, "InputData"),
                    new GPUBindGroupLayoutEntry(2, GPUShaderStage.COMPUTE_BIT,
                            GPUBindingType.STORAGE_BUFFER, "OutputData"),
                    new GPUBindGroupLayoutEntry(3, GPUShaderStage.COMPUTE_BIT,
                            GPUBindingType.STORAGE_TEXTURE, "OutputImage")
            ));
            var layout = programmable.createBindGroupLayout(layoutDesc);
            var group = programmable.createBindGroup(new GPUBindGroupDescriptor("ComputeGroup", layout, List.of(
                    new GPUBindGroupEntry.BufferBinding(0, ubo, 0, 64),
                    new GPUBindGroupEntry.BufferBinding(1, readOnlyBuf, 0, 256),
                    new GPUBindGroupEntry.BufferBinding(2, storageBuf, 0, 256),
                    new GPUBindGroupEntry.TextureBinding(3, storageTex)
            )));

            var pipeDesc = new GPUComputePipelineDescriptor("fill_pipe", wgslComputeShader(), List.of(layout), 8, 1, 1);
            expectedCacheKey = pipeDesc.stateCacheKey();
            var pipeline = programmable.createComputePipeline(pipeDesc);

            // Capture expected sequential handle IDs allocated by WebGPUDevice.
            storageBufId = 1;
            readOnlyBufId = 2;
            uboId = 3;
            storageTexId = 4;
            layoutId = 5;
            groupId = 6;
            pipelineId = 7;

            try (var encoder = device.beginFrame()) {
                var pEncoder = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                pEncoder.beginComputePass("fill-pass");
                pEncoder.setComputePipeline(pipeline);
                pEncoder.setComputeBindGroup(0, group, 256);
                pEncoder.dispatchWorkgroups(0, 1, 1); // zero-dimension dispatch must be skipped
                pEncoder.dispatchWorkgroups(4, 2, 1);
                pEncoder.endComputePass();
                pEncoder.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS);
                assertEquals(1, device.submit(encoder));
            }

            pipeline.close();
            pipeline.close(); // idempotent
            group.close();
            layout.close();
            storageTex.close();
            ubo.close();
            readOnlyBuf.close();
            storageBuf.close();

            try (var encoder = device.beginFrame()) {
                assertEquals(2, device.submit(encoder));
            }
        }

        assertEquals(2, canvas.packets.size());

        var p0 = canvas.packets.getFirst();
        int opCount0 = p0.getInt();
        var ops0 = new ArrayList<Integer>();
        int createBufferCount = 0;
        for (int i = 0; i < opCount0; i++) {
            int op = Byte.toUnsignedInt(p0.get());
            ops0.add(op);
            switch (op) {
                case 1 -> {
                    int id = p0.getInt();
                    p0.getInt(); // size
                    int usage = p0.getInt();
                    if (id == storageBufId) assertEquals(GPUBufferUsage.STORAGE.mask(), usage);
                    if (id == readOnlyBufId) assertEquals(GPUBufferUsage.STORAGE_READ.mask(), usage);
                    if (id == uboId) assertEquals(GPUBufferUsage.UNIFORM.mask(), usage);
                    createBufferCount++;
                }
                case 4 -> {
                    assertEquals(storageTexId, p0.getInt());
                    assertEquals(32, p0.getInt());
                    assertEquals(32, p0.getInt());
                    assertEquals(GPUTextureFormat.RGBA8_UNORM.ordinal(), Byte.toUnsignedInt(p0.get()));
                    assertEquals(GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.SAMPLED.mask(), p0.getInt());
                }
                case 20 -> {
                    assertEquals(layoutId, p0.getInt());
                    int count = p0.getInt();
                    assertEquals(4, count);
                    for (int e = 0; e < count; e++) {
                        p0.getInt(); p0.getInt(); p0.get(); readUtf8(p0);
                    }
                }
                case 22 -> {
                    assertEquals(groupId, p0.getInt());
                    assertEquals(layoutId, p0.getInt());
                    int count = p0.getInt();
                    assertEquals(4, count);
                    for (int e = 0; e < count; e++) {
                        p0.getInt();
                        int kind = p0.get();
                        if (kind == 0) { p0.getInt(); p0.getLong(); p0.getLong(); }
                        else if (kind == 1) { p0.getInt(); }
                        else fail("Unexpected bind group entry kind: " + kind);
                    }
                }
                case 34 -> {
                    assertEquals(pipelineId, p0.getInt());
                    assertEquals(expectedCacheKey, readUtf8(p0));
                    assertEquals("cs_main", readUtf8(p0));
                    assertArrayEquals(WGSL_CS, readPayload(p0));
                    assertEquals(1, p0.getInt());
                    assertEquals(layoutId, p0.getInt());
                }
                case 36 -> assertEquals("fill-pass", readUtf8(p0));
                case 37 -> assertEquals(pipelineId, p0.getInt());
                case 38 -> {
                    assertEquals(0, p0.getInt());
                    assertEquals(groupId, p0.getInt());
                    assertEquals(1, p0.getInt());
                    assertEquals(256, p0.getInt());
                }
                case 39 -> {
                    assertEquals(4, p0.getInt());
                    assertEquals(2, p0.getInt());
                    assertEquals(1, p0.getInt());
                }
                case 40 -> {}
                case 41 -> assertEquals(GPUBarrierScope.COMPUTE_TO_GRAPHICS.ordinal(), Byte.toUnsignedInt(p0.get()));
                default -> fail("Unexpected opcode in packet 0: " + op);
            }
        }
        assertFalse(p0.hasRemaining());
        assertEquals(3, createBufferCount);
        assertEquals(List.of(1, 1, 1, 4, 20, 22, 34, 36, 37, 38, 39, 40, 41), ops0);

        var p1 = canvas.packets.get(1);
        int opCount1 = p1.getInt();
        var ops1 = new ArrayList<Integer>();
        for (int i = 0; i < opCount1; i++) {
            int op = Byte.toUnsignedInt(p1.get());
            int id = p1.getInt();
            if (op == 35) assertEquals(pipelineId, id);
            ops1.add(op);
        }
        assertFalse(p1.hasRemaining());
        assertEquals(List.of(35, 23, 21, 6, 3, 3, 3), ops1);
    }

    /// Rejects compute pipeline creation when WGSL payload is absent and enforces cross-pass state guards.
    @Test
    void validatesComputeShaderFormatAndPassGuards() {
        var canvas = new MockCanvas();
        var esslOnly = new GPUShaderProgram("cs_essl", "k-essl", GPUShaderStage.COMPUTE, "main",
                Map.of(GPUShaderFormat.ESSL_3_0, ESSL_ONLY));

        try (var device = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                GPUBackendKind.WEBGPU, "Browser WebGPU")) {
            var programmable = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            assertThrows(IllegalArgumentException.class, () -> programmable.createComputePipeline(
                    new GPUComputePipelineDescriptor("missing_wgsl", esslOnly, List.of())));

            var layout = programmable.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("CL", List.of(
                    new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT,
                            GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "Params"))));
            var ubo = device.createBuffer(new GPUBufferDescriptor(512, GPUBufferUsage.UNIFORM.mask(), true, "UBO"));
            var group = programmable.createBindGroup(new GPUBindGroupDescriptor("CG", layout, List.of(
                    new GPUBindGroupEntry.BufferBinding(0, ubo, 0, 64))));
            var pipeline = programmable.createComputePipeline(
                    new GPUComputePipelineDescriptor("pipe", wgslComputeShader(), List.of(layout)));
            var target = device.createTexture(new GPUTextureDescriptor(
                    32, 32, GPUTextureFormat.RGBA8_UNORM, GPUTextureUsage.RENDER_TARGET.mask(), "Target"));

            try (var encoder = device.beginFrame()) {
                var pEncoder = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                assertThrows(IllegalStateException.class, () -> pEncoder.setComputePipeline(pipeline));
                assertThrows(IllegalStateException.class, () -> pEncoder.dispatchWorkgroups(1, 1, 1));
                assertThrows(IllegalStateException.class, pEncoder::endComputePass);

                pEncoder.beginComputePass("guarded");
                assertThrows(IllegalStateException.class, () -> pEncoder.dispatchWorkgroups(1, 1, 1));
                assertThrows(IllegalStateException.class, () -> pEncoder.setComputeBindGroup(0, group, 0));
                assertThrows(IllegalStateException.class, encoder::endRenderPass);
                assertThrows(IllegalStateException.class, pEncoder::endProgrammableRenderPass);
                assertThrows(IllegalStateException.class, () -> pEncoder.setScissor(0, 0, 8, 8));
                assertThrows(IllegalStateException.class, () -> encoder.beginRenderPass(
                        target, GPULoadOp.load(), new GPUViewport(0, 0, 32, 32)));

                pEncoder.setComputePipeline(pipeline);
                assertThrows(IllegalArgumentException.class, () -> pEncoder.setComputeBindGroup(0, group, 64));
                assertThrows(IllegalArgumentException.class, () -> pEncoder.dispatchWorkgroups(-1, 1, 1));
                pEncoder.setComputeBindGroup(0, group, 256);
                pEncoder.endComputePass();

                device.submit(encoder);
            }
        }
    }

    /// Confirms WebGL2 (GLES3) reports supportsCompute() == false, rejects compute pipeline and pass
    /// creation with UnsupportedOperationException, and still permits barrier no-op markers for CPU fallback.
    @Test
    void webgl2ReportsNoComputeSupportAndAllowsDeterministicCpuFallback() {
        var canvas = new MockCanvas();
        boolean usedCpuFallback = false;

        try (var device = new WebGPUDevice(canvas, 4096, GPUTextureFormat.RGBA8_UNORM, 0,
                GPUBackendKind.GLES3, "WebGL2")) {
            var caps = device.capabilities();
            assertFalse(caps.supportsCompute());
            assertFalse(caps.supportsStorageBuffers());
            var programmable = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var descriptor = new GPUComputePipelineDescriptor("fill_pipe", wgslComputeShader(), List.of());

            assertThrows(UnsupportedOperationException.class, () -> programmable.createComputePipeline(descriptor));

            try (var encoder = device.beginFrame()) {
                var pEncoder = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                assertThrows(UnsupportedOperationException.class, () -> pEncoder.beginComputePass("unsupported"));
                if (!caps.supportsCompute()) {
                    usedCpuFallback = true;
                }
                pEncoder.memoryBarrier(GPUBarrierScope.ALL);
                assertEquals(1, device.submit(encoder));
            }
        }

        assertTrue(usedCpuFallback);
        assertEquals(1, canvas.packets.size());
        var packet = canvas.packets.getFirst();
        assertEquals(1, packet.getInt());
        assertEquals(41, Byte.toUnsignedInt(packet.get()));
        assertEquals(GPUBarrierScope.ALL.ordinal(), Byte.toUnsignedInt(packet.get()));
        assertFalse(packet.hasRemaining());
    }
}
