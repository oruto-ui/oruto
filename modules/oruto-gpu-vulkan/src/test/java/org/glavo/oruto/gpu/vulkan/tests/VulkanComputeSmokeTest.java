package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Live GPU smoke tests for Vulkan compute pipelines, storage buffers/images, barriers, and compute-to-graphics handoff.
@NotNullByDefault
final class VulkanComputeSmokeTest {
    /// Image dimension used by the compute smoke tests (multiple of workgroup size 4).
    private static final int SIZE = 8;

    /// Builds a compute shader module with a read-only storage buffer, writable storage buffer,
    /// writable {@code RGBA8_UNORM} storage texture, {@code WorkgroupSize(4, 4, 1)}, and {@code WorkgroupBarrier}.
    private static ShaderModule buildComputeWriteModule() {
        var srcBuf = new StorageBufferBinding("srcBuf", 0, 0, 0, VEC4, false);
        var dstBuf = new StorageBufferBinding("dstBuf", 0, 1, 0, VEC4, true);
        var dstTex = new StorageTextureBinding("dstTex", 0, 2, 1, FLOAT);

        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var tidRef = new StageInputRef(tid);

        var idx = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL, new Swizzle(tidRef, "y"), new UintLit(SIZE)),
                new Swizzle(tidRef, "x"));

        var cs = new ShaderFunction(
                "cs_fill",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid),
                List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx),
                        new VarDecl("val", VEC4, new StorageBufferLoad(srcBuf, new VarRef("idx", UINT))),
                        new StorageBufferStore(dstBuf, new VarRef("idx", UINT), new VarRef("val", VEC4)),
                        new WorkgroupBarrier(),
                        new StorageTextureStore(dstTex, new Swizzle(tidRef, "xy"), new VarRef("val", VEC4))),
                new WorkgroupSize(4, 4, 1));

        return ShaderModule.builder("VulkanComputeFill")
                .storageBuffer(srcBuf)
                .storageBuffer(dstBuf)
                .storageTexture(dstTex)
                .function(cs)
                .build();
    }

    /// Builds a second compute shader reading the first pass's storage buffer into a verification storage texture.
    private static ShaderModule buildBufferCopyToTextureModule() {
        var srcBuf = new StorageBufferBinding("inBuf", 0, 0, 0, VEC4, false);
        var dstTex = new StorageTextureBinding("outTex", 0, 1, 0, FLOAT);

        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var tidRef = new StageInputRef(tid);

        var idx = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL, new Swizzle(tidRef, "y"), new UintLit(SIZE)),
                new Swizzle(tidRef, "x"));

        var cs = new ShaderFunction(
                "cs_copy_buf",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid),
                List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx),
                        new VarDecl("val", VEC4, new StorageBufferLoad(srcBuf, new VarRef("idx", UINT))),
                        new StorageTextureStore(dstTex, new Swizzle(tidRef, "xy"), new VarRef("val", VEC4))),
                new WorkgroupSize(4, 4, 1));

        return ShaderModule.builder("VulkanComputeCopyBuf")
                .storageBuffer(srcBuf)
                .storageTexture(dstTex)
                .function(cs)
                .build();
    }

    /// Builds a fullscreen triangle shader module that samples a {@code texture2D} written by compute.
    private static ShaderModule buildSampleComputeTextureModule() {
        var tex = new TextureBinding("srcTex", 0, 0, 0, FLOAT);
        var samp = new SamplerBinding("srcSamp", 0, 1, 0);

        var inPos = new StageInput("pos", VEC4, null, 0, "POSITION", 0, false, false);
        var inUV = new StageInput("uv", VEC2, null, 1, "TEXCOORD", 0, false, false);
        var outClip = new StageOutput("clipPos", VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);
        var outUV = new StageOutput("vUV", VEC2, null, 0, "TEXCOORD", 0, false, false);
        var vs = new ShaderFunction(
                "vs_sample",
                ShaderStage.VERTEX,
                List.of(),
                null,
                List.of(inPos, inUV),
                List.of(outClip, outUV),
                List.of(
                        new StageOutputWrite(outClip, new StageInputRef(inPos)),
                        new StageOutputWrite(outUV, new StageInputRef(inUV))));

        var fragPos = new StageInput("fragPos", VEC4, ShaderBuiltIn.FRAG_COORD, 0, "SV_Position", 0, false, false);
        var fragUV = new StageInput("vUV", VEC2, null, 0, "TEXCOORD", 0, false, false);
        var outColor = new StageOutput("color", VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var fs = new ShaderFunction(
                "fs_sample",
                ShaderStage.FRAGMENT,
                List.of(),
                null,
                List.of(fragPos, fragUV),
                List.of(outColor),
                List.of(new StageOutputWrite(
                        outColor,
                        new TexSampleLod(tex, samp, new StageInputRef(fragUV), new FloatLit(0.0f)))));

        return ShaderModule.builder("VulkanSampleCompute")
                .texture(tex)
                .sampler(samp)
                .function(vs)
                .function(fs)
                .build();
    }

    /// Dispatches a compute shader writing a storage buffer and storage texture, chains a second compute pass
    /// reading the storage buffer after {@link GPUBarrierScope#COMPUTE_TO_COMPUTE}, samples the storage texture
    /// in a graphics pass after {@link GPUBarrierScope#COMPUTE_TO_GRAPHICS}, and verifies exact readback pixels.
    @Test void computeWriteBarrierReadbackAndFragmentSample() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);

        var fillModule = buildComputeWriteModule();
        var fillBundle = ShaderBundle.compile("VulkanComputeFill", fillModule);
        var fillProgram = ShaderPipelineBridge.toShaderProgram(fillBundle, "cs_fill");
        var fillLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(fillModule, Map.of(), "cs_fill");

        var copyModule = buildBufferCopyToTextureModule();
        var copyBundle = ShaderBundle.compile("VulkanComputeCopyBuf", copyModule);
        var copyProgram = ShaderPipelineBridge.toShaderProgram(copyBundle, "cs_copy_buf");
        var copyLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(copyModule, Map.of(), "cs_copy_buf");

        var sampleModule = buildSampleComputeTextureModule();
        var sampleBundle = ShaderBundle.compile("VulkanSampleCompute", sampleModule);
        var vsProgram = ShaderPipelineBridge.toShaderProgram(sampleBundle, "vs_sample");
        var fsProgram = ShaderPipelineBridge.toShaderProgram(sampleBundle, "fs_sample");
        var sampleLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                sampleModule, Map.of(), "vs_sample", "fs_sample");
        var vertexLayouts = List.of(new GPUVertexBufferLayout(24, GPUVertexStepMode.VERTEX, List.of(
                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0),
                new GPUVertexAttribute(1, 16, GPUVertexFormat.FLOAT32X2, "TEXCOORD", 0))));

        int pixelCount = SIZE * SIZE;
        long bufferBytes = (long) pixelCount * 16;

        try (var device = new VulkanGPUBackend().createDevice();
             var arena = Arena.ofConfined()) {
            assertTrue(device.capabilities().supportsCompute());
            var progDevice = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));

            try (var srcBuf = device.createBuffer(new GPUBufferDescriptor(
                    bufferBytes, GPUBufferUsage.STORAGE_READ.mask(), true, "Compute src SSBO"));
                 var dstBuf = device.createBuffer(new GPUBufferDescriptor(
                    bufferBytes, GPUBufferUsage.STORAGE.mask(), true, "Compute dst SSBO"));
                 var storageTex = device.createTexture(new GPUTextureDescriptor(
                    SIZE, SIZE, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "Compute storage tex"));
                 var verifyBufTex = device.createTexture(new GPUTextureDescriptor(
                    SIZE, SIZE, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "Compute verify SSBO tex"));
                 var sampledTarget = device.createTexture(new GPUTextureDescriptor(
                    SIZE, SIZE, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "Fragment sampled target"));
                 var sampler = progDevice.createSampler(GPUSamplerDescriptor.NEAREST_CLAMP);
                 var fillBgl = progDevice.createBindGroupLayout(fillLayoutDescs.getFirst());
                 var copyBgl = progDevice.createBindGroupLayout(copyLayoutDescs.getFirst());
                 var sampleBgl = progDevice.createBindGroupLayout(sampleLayoutDescs.getFirst());
                 var fillPipeline = progDevice.createComputePipeline(new GPUComputePipelineDescriptor(
                    "cs_fill", fillProgram, List.of(fillBgl), 4, 4, 1));
                 var copyPipeline = progDevice.createComputePipeline(new GPUComputePipelineDescriptor(
                    "cs_copy_buf", copyProgram, List.of(copyBgl), 4, 4, 1));
                 var samplePipeline = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "sample_compute", vsProgram, fsProgram, vertexLayouts, List.of(sampleBgl),
                    GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.DISABLED,
                    List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));
                 var quadVbuf = device.createBuffer(new GPUBufferDescriptor(
                    3L * 24, GPUBufferUsage.VERTEX.mask(), true, "Fullscreen tri"));
                 var fillBg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                    "fill_bg", fillBgl, List.of(
                            new GPUBindGroupEntry.BufferBinding(0, srcBuf, 0, bufferBytes),
                            new GPUBindGroupEntry.BufferBinding(1, dstBuf, 0, bufferBytes),
                            new GPUBindGroupEntry.TextureBinding(2, storageTex))));
                 var copyBg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                    "copy_bg", copyBgl, List.of(
                            new GPUBindGroupEntry.BufferBinding(0, dstBuf, 0, bufferBytes),
                            new GPUBindGroupEntry.TextureBinding(1, verifyBufTex))));
                 var sampleBg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                    "sample_bg", sampleBgl, List.of(
                            new GPUBindGroupEntry.TextureBinding(0, storageTex),
                            new GPUBindGroupEntry.SamplerBinding(1, sampler))))) {

                // Populate each pixel with a deterministic distinct color (exact multiples of 1/255 or simple ramps).
                var srcData = arena.allocate(bufferBytes, 16);
                for (int y = 0; y < SIZE; y++) {
                    for (int x = 0; x < SIZE; x++) {
                        int idx = y * SIZE + x;
                        float r = (x * 32) / 255.0f;
                        float g = (y * 32) / 255.0f;
                        float b = ((x + y) % 2 == 0) ? 1.0f : 0.0f;
                        long off = idx * 16L;
                        srcData.set(ValueLayout.JAVA_FLOAT, off, r);
                        srcData.set(ValueLayout.JAVA_FLOAT, off + 4, g);
                        srcData.set(ValueLayout.JAVA_FLOAT, off + 8, b);
                        srcData.set(ValueLayout.JAVA_FLOAT, off + 12, 1.0f);
                    }
                }
                srcBuf.upload(srcData, 0, 0, bufferBytes);

                // Vulkan's negative-height viewport puts y_ndc = +1 at the top row (v = 0) and y_ndc = -1 at bottom (v = 1).
                float[] tri = {
                        -1f, -1f, 0f, 1f,  0f, 1f,
                         3f, -1f, 0f, 1f,  2f, 1f,
                        -1f,  3f, 0f, 1f,  0f, -1f
                };
                quadVbuf.upload(MemorySegment.ofArray(tri), 0, 0, tri.length * 4L);

                try (var enc = device.beginFrame()) {
                    var progEnc = Objects.requireNonNull(enc.queryCapability(GPUProgrammableEncoder.class));

                    // Pass 1: Compute writes dstBuf (SSBO) and storageTex (RGBA8_UNORM image2D).
                    progEnc.beginComputePass("fill_pass");
                    progEnc.setComputePipeline(fillPipeline);
                    progEnc.setComputeBindGroup(0, fillBg);
                    // Zero-dimension dispatch must be a safe no-op.
                    progEnc.dispatchWorkgroups(0, 2, 1);
                    progEnc.dispatchWorkgroups(SIZE / 4, SIZE / 4, 1);
                    assertThrows(IllegalArgumentException.class, () -> progEnc.dispatchWorkgroups(-1, 1, 1));
                    progEnc.endComputePass();

                    // Compute-to-compute barrier makes dstBuf writes visible to Pass 2.
                    progEnc.memoryBarrier(GPUBarrierScope.COMPUTE_TO_COMPUTE);

                    // Pass 2: Compute reads dstBuf into verifyBufTex.
                    progEnc.beginComputePass("copy_buf_pass");
                    progEnc.setComputePipeline(copyPipeline);
                    progEnc.setComputeBindGroup(0, copyBg);
                    progEnc.dispatchWorkgroups(SIZE / 4, SIZE / 4, 1);
                    progEnc.endComputePass();

                    // Compute-to-graphics barrier makes storageTex writes visible to Pass 3.
                    progEnc.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS);

                    // Pass 3: Fragment shader samples storageTex into sampledTarget.
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "sample_pass",
                            List.of(new GPUColorAttachment(sampledTarget, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, SIZE, SIZE)));
                    assertThrows(IllegalStateException.class,
                            () -> progEnc.memoryBarrier(GPUBarrierScope.ALL));
                    progEnc.setPipeline(samplePipeline);
                    progEnc.setBindGroup(0, sampleBg);
                    progEnc.setVertexBuffer(0, quadVbuf, 0L);
                    progEnc.draw(3, 1, 0, 0);
                    progEnc.endProgrammableRenderPass();

                    device.submit(enc);
                }

                // 1. Verify storageTex written directly by compute pass 1.
                var storagePixels = arena.allocate((long) pixelCount * 4, 4);
                readback.readback(storageTex, storagePixels, SIZE * 4);
                assertExpectedPattern("storageTex", storagePixels);

                // 2. Verify verifyBufTex written by compute pass 2 reading compute pass 1's storage buffer.
                var bufPixels = arena.allocate((long) pixelCount * 4, 4);
                readback.readback(verifyBufTex, bufPixels, SIZE * 4);
                assertExpectedPattern("verifyBufTex", bufPixels);

                // 3. Verify sampledTarget rendered by fragment shader sampling storageTex (allow sRGB tolerance).
                var sampledPixels = arena.allocate((long) pixelCount * 4, 4);
                readback.readback(sampledTarget, sampledPixels, SIZE * 4);
                for (int y = 0; y < SIZE; y++) {
                    for (int x = 0; x < SIZE; x++) {
                        long off = ((long) y * SIZE + x) * 4;
                        int expectedB = ((x + y) % 2 == 0) ? 255 : 0;
                        int actualB = Byte.toUnsignedInt(sampledPixels.get(ValueLayout.JAVA_BYTE, off + 2));
                        int actualA = Byte.toUnsignedInt(sampledPixels.get(ValueLayout.JAVA_BYTE, off + 3));
                        assertEquals(expectedB, actualB, 2,
                                "sampledTarget blue mismatch at (" + x + "," + y + ")");
                        assertEquals(255, actualA, 1,
                                "sampledTarget alpha mismatch at (" + x + "," + y + ")");
                    }
                }
            }
        }
    }

    /// Asserts that an {@code RGBA8_UNORM} readback image matches the exact compute pattern.
    private static void assertExpectedPattern(String label, MemorySegment pixels) {
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                long off = ((long) y * SIZE + x) * 4;
                int expectedR = x * 32;
                int expectedG = y * 32;
                int expectedB = ((x + y) % 2 == 0) ? 255 : 0;
                int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off));
                int g = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 1));
                int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 2));
                int a = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 3));
                assertEquals(expectedR, r, 1, label + " R mismatch at (" + x + "," + y + ")");
                assertEquals(expectedG, g, 1, label + " G mismatch at (" + x + "," + y + ")");
                assertEquals(expectedB, b, 1, label + " B mismatch at (" + x + "," + y + ")");
                assertEquals(255, a, 1, label + " A mismatch at (" + x + "," + y + ")");
            }
        }
    }
}
