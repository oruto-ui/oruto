package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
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

import static org.junit.jupiter.api.Assertions.*;

/// Validation and live GPU smoke tests for Vulkan programmable pipelines, bind groups, instancing, and depth-only passes.
@NotNullByDefault
final class VulkanProgrammablePipelineSmokeTest {
    /// Writes one 64-byte vertex compatible with {@link Oruto3DShaders}.
    private static void put3DVertex(
            MemorySegment seg,
            int idx,
            float x,
            float y,
            float z,
            float r,
            float g,
            float b,
            float a
    ) {
        long base = (long) idx * GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
        seg.set(ValueLayout.JAVA_FLOAT, base, x);
        seg.set(ValueLayout.JAVA_FLOAT, base + 4, y);
        seg.set(ValueLayout.JAVA_FLOAT, base + 8, z);
        seg.set(ValueLayout.JAVA_FLOAT, base + 12, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 24, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 48, r);
        seg.set(ValueLayout.JAVA_FLOAT, base + 52, g);
        seg.set(ValueLayout.JAVA_FLOAT, base + 56, b);
        seg.set(ValueLayout.JAVA_FLOAT, base + 60, a);
    }

    /// Writes an identity 256-byte std140 uniform block compatible with {@link Oruto3DShaders}.
    private static void putIdentity3DUniforms(MemorySegment seg) {
        seg.fill((byte) 0);
        seg.set(ValueLayout.JAVA_FLOAT, 0, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 20, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 40, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 60, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 64, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 84, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 104, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 124, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 128, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 148, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 168, 1f);
    }

    /// Builds a minimal instanced shader bundle with per-vertex position and per-instance offset and color.
    private static ShaderBundle buildInstancedBundle() {
        var inPos = new StageInput("pos", ShaderType.VEC4, null, 0, "POSITION", 0, false, false);
        var inOffset = new StageInput("instOffset", ShaderType.VEC4, null, 1, "TEXCOORD", 0, false, true);
        var inColor = new StageInput("instColor", ShaderType.VEC4, null, 2, "COLOR", 0, false, true);
        var outClip = new StageOutput("clipPos", ShaderType.VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);
        var outColor = new StageOutput("vColor", ShaderType.VEC4, null, 0, "COLOR", 0, false, false);
        var vsPos = new Expr.StageInputRef(inPos);
        var vsOff = new Expr.StageInputRef(inOffset);
        var vsCol = new Expr.StageInputRef(inColor);
        var shifted = new Expr.Construct(ShaderType.VEC4, List.of(
                new Expr.Binary(BinaryOp.ADD, new Expr.Swizzle(vsPos, "x"), new Expr.Swizzle(vsOff, "x")),
                new Expr.Binary(BinaryOp.ADD, new Expr.Swizzle(vsPos, "y"), new Expr.Swizzle(vsOff, "y")),
                new Expr.FloatLit(0.5f),
                new Expr.FloatLit(1.0f)));
        var vs = new ShaderFunction(
                "vs_inst",
                ShaderStage.VERTEX,
                List.of(),
                null,
                List.of(inPos, inOffset, inColor),
                List.of(outClip, outColor),
                List.of(
                        new Stmt.StageOutputWrite(outClip, shifted),
                        new Stmt.StageOutputWrite(outColor, vsCol)));

        var inFragPos = new StageInput("fragPos", ShaderType.VEC4, ShaderBuiltIn.FRAG_COORD, 0, "SV_Position", 0, false, false);
        var inFragCol = new StageInput("vColor", ShaderType.VEC4, null, 0, "COLOR", 0, false, false);
        var outFrag = new StageOutput("color", ShaderType.VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var fs = new ShaderFunction(
                "fs_inst",
                ShaderStage.FRAGMENT,
                List.of(),
                null,
                List.of(inFragPos, inFragCol),
                List.of(outFrag),
                List.of(new Stmt.StageOutputWrite(outFrag, new Expr.StageInputRef(inFragCol))));

        var module = new ShaderModule("InstancedSmoke", List.of(), List.of(), List.of(), List.of(vs, fs));
        ShaderValidator.validate(module);
        return ShaderBundle.compile("InstancedSmoke", module);
    }

    /// Validates descriptor contracts and bridge SPIR-V payload generation without requiring a Vulkan adapter.
    @Test void unitValidationWithoutDevice() {
        var bundle = Oruto3DShaders.compileBundle();
        var vsProgram = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_UNLIT);
        var fsProgram = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.FS_UNLIT);
        assertTrue(vsProgram.hasPayload(GPUShaderFormat.SPIRV_1_3));
        assertTrue(fsProgram.hasPayload(GPUShaderFormat.SPIRV_1_3));

        var layouts = ShaderPipelineBridge.deriveBindGroupLayouts(
                Oruto3DShaders.module(),
                Map.of(new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT);
        assertEquals(1, layouts.size());
        assertEquals(1, layouts.getFirst().dynamicUniformCount());

        var depthOnly = new GPURenderPipelineDescriptor(
                "depth_only_check",
                vsProgram,
                null,
                ShaderPipelineBridge.deriveVertexLayouts(Oruto3DShaders.module(), Oruto3DShaders.VS_UNLIT),
                List.of(),
                GPUTopology.TRIANGLES,
                GPUCullMode.BACK,
                GPUDepthState.READ_WRITE_LESS,
                List.of(),
                GPUTextureFormat.DEPTH32_FLOAT,
                GPUBlendState.SRC);
        assertEquals(64, depthOnly.stateCacheKey().length());

        // Reject missing depthFormat on depth-only pipeline and non-SPIRV payload rejection later.
        assertThrows(IllegalArgumentException.class, () -> new GPURenderPipelineDescriptor(
                "invalid_depth_only",
                vsProgram,
                null,
                List.of(),
                List.of(),
                GPUTopology.TRIANGLES,
                GPUCullMode.NONE,
                GPUDepthState.DISABLED,
                List.of(),
                null,
                GPUBlendState.SRC));

        var caps = new GPUCapabilities(GPUBackendKind.VULKAN, 4096, false, true, "Mock", true,
                true, false, true, 256, 4, 4);
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateDraw(-1, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> GPUProgrammableValidation.validateDrawIndexed(3, 1, -1, 0, 0));
        assertTrue(caps.supportsProgrammablePipelines());
        assertFalse(caps.supportsCompute());
        assertTrue(caps.supportsStorageBuffers());
    }

    /// Queries capabilities and verifies missing SPIR-V payloads are rejected cleanly.
    @Test void capabilitiesAndMissingSpirvRejected() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        try (var device = new VulkanGPUBackend().createDevice()) {
            var caps = device.capabilities();
            assertTrue(caps.supportsProgrammablePipelines());
            assertFalse(caps.supportsCompute());
            assertTrue(caps.supportsStorageBuffers());
            assertTrue(caps.minUniformBufferOffsetAlignment() >= 1);
            assertEquals(0, caps.minUniformBufferOffsetAlignment() & (caps.minUniformBufferOffsetAlignment() - 1));
            assertTrue(caps.maxColorAttachments() >= 1 && caps.maxColorAttachments() <= 4);
            assertTrue(caps.maxBindGroups() >= 1 && caps.maxBindGroups() <= 4);

            var progDevice = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            try (var enc = device.beginFrame()) {
                assertNotNull(enc.queryCapability(GPUProgrammableEncoder.class));
            }

            var wgslOnly = new GPUShaderProgram(
                    "wgsl_only",
                    "wgsl_only_key",
                    GPUShaderStage.VERTEX,
                    "vs_main",
                    Map.of(GPUShaderFormat.WGSL, new byte[] {1, 2, 3, 4}));
            var desc = new GPURenderPipelineDescriptor(
                    "missing_spirv",
                    wgslOnly,
                    null,
                    List.of(),
                    List.of(),
                    GPUTopology.TRIANGLES,
                    GPUCullMode.NONE,
                    GPUDepthState.READ_WRITE_LESS,
                    List.of(),
                    GPUTextureFormat.DEPTH32_FLOAT,
                    GPUBlendState.SRC);
            assertThrows(IllegalArgumentException.class, () -> progDevice.createRenderPipeline(desc));
        }
    }

    /// Draws an unlit 3D triangle using a programmable pipeline, dynamic UBO ring buffer, and verifies readback pixels.
    @Test void programmableVertexFragmentWithRingBuffer() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        final int size = 32;
        var bundle = Oruto3DShaders.compileBundle();
        var vsProgram = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_UNLIT);
        var fsProgram = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.FS_UNLIT);
        var layoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                Oruto3DShaders.module(),
                Map.of(new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT);
        var vertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(Oruto3DShaders.module(), Oruto3DShaders.VS_UNLIT);

        try (var device = new VulkanGPUBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var progDevice = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));
            int align = Math.max(256, device.capabilities().minUniformBufferOffsetAlignment());

            try (var colorTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "Prog color"));
                 var depthTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask(),
                    "Prog depth"));
                 var dummyTex = device.createTexture(new GPUTextureDescriptor(
                    1, 1, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(),
                    "Dummy white"));
                 var sampler = progDevice.createSampler(GPUSamplerDescriptor.NEAREST_CLAMP);
                 var bgl = progDevice.createBindGroupLayout(layoutDescs.getFirst());
                 var pipeline = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "unlit_prog",
                    vsProgram,
                    fsProgram,
                    vertexLayouts,
                    List.of(bgl),
                    GPUTopology.TRIANGLES,
                    GPUCullMode.NONE,
                    GPUDepthState.READ_WRITE_LESS,
                    List.of(GPUTextureFormat.RGBA8_UNORM),
                    GPUTextureFormat.DEPTH32_FLOAT,
                    GPUBlendState.SRC));
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(
                    3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "Prog verts"));
                 var ring = new MappableRingBuffer(device, GPUBufferUsage.UNIFORM.mask(), align * 4, "Prog UBO ring")) {

                var whitePixel = arena.allocateFrom(ValueLayout.JAVA_INT, 0xFFFF_FFFF);
                dummyTex.uploadRegion(0, 0, 1, 1, whitePixel, 4);

                var vdata = arena.allocate(3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
                put3DVertex(vdata, 0, -1f, -1f, 0.5f, 1f, 0f, 0f, 1f);
                put3DVertex(vdata, 1,  3f, -1f, 0.5f, 1f, 0f, 0f, 1f);
                put3DVertex(vdata, 2, -1f,  3f, 0.5f, 1f, 0f, 0f, 1f);
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                ring.beginFrame();
                // Allocate past offset 0 to verify non-zero dynamic offsets bind properly.
                ring.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, align);
                var uAlloc = ring.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, align);
                putIdentity3DUniforms(uAlloc.mapped());
                ring.flush();

                try (var bg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                        "unlit_bg",
                        bgl,
                        List.of(
                                new GPUBindGroupEntry.BufferBinding(0, uAlloc.buffer(), 0, GPU3DPipelineKind.UNIFORM_SIZE_BYTES),
                                new GPUBindGroupEntry.TextureBinding(1, dummyTex),
                                new GPUBindGroupEntry.SamplerBinding(2, sampler))))) {
                    long fence;
                    try (var enc = device.beginFrame()) {
                        var progEnc = Objects.requireNonNull(enc.queryCapability(GPUProgrammableEncoder.class));
                        progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                                "prog_pass",
                                List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                                new GPUDepthAttachment(depthTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                                new GPUViewport(0, 0, size, size)));
                        progEnc.setPipeline(pipeline);
                        progEnc.setBindGroup(0, bg, uAlloc.offsetBytes());
                        progEnc.setVertexBuffer(0, vbuf, 0L);
                        progEnc.draw(3, 1, 0, 0);
                        progEnc.endProgrammableRenderPass();
                        fence = device.submit(enc);
                    }
                    ring.endFrame(fence);
                }

                var pixels = arena.allocate((long) size * size * 4, 4);
                readback.readback(colorTex, pixels, size * 4);
                long centerOff = ((long) (size / 2) * size + (size / 2)) * 4;
                int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff));
                int g = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 1));
                int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 2));
                assertTrue(r > 200 && g < 30 && b < 30,
                        "Expected RED center pixel, got RGB(" + r + "," + g + "," + b + ")");
            }
        }
    }

    /// Draws two distinct colored quads in one indexed instanced draw call using {@link GPUVertexStepMode#INSTANCE}.
    @Test void instancedProgrammablePipeline() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        final int size = 64;
        var bundle = buildInstancedBundle();
        var vsProgram = ShaderPipelineBridge.toShaderProgram(bundle, "vs_inst");
        var fsProgram = ShaderPipelineBridge.toShaderProgram(bundle, "fs_inst");

        var vertexLayouts = List.of(
                new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                        new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0))),
                new GPUVertexBufferLayout(32, GPUVertexStepMode.INSTANCE, List.of(
                        new GPUVertexAttribute(1, 0, GPUVertexFormat.FLOAT32X4, "TEXCOORD", 0),
                        new GPUVertexAttribute(2, 16, GPUVertexFormat.FLOAT32X4, "COLOR", 0))));

        try (var device = new VulkanGPUBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var progDevice = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));

            try (var colorTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "Inst color"));
                 var pipeline = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "inst_prog",
                    vsProgram,
                    fsProgram,
                    vertexLayouts,
                    List.of(),
                    GPUTopology.TRIANGLES,
                    GPUCullMode.NONE,
                    GPUDepthState.DISABLED,
                    List.of(GPUTextureFormat.RGBA8_UNORM),
                    null,
                    GPUBlendState.SRC));
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(
                    4L * 16, GPUBufferUsage.VERTEX.mask(), true, "Quad verts"));
                 var ibuf = device.createBuffer(new GPUBufferDescriptor(
                    6L * 4, GPUBufferUsage.INDEX.mask(), true, "Quad indices"));
                 var instBuf = device.createBuffer(new GPUBufferDescriptor(
                    2L * 32, GPUBufferUsage.INSTANCE.mask(), true, "Instance data"))) {

                var vdata = arena.allocate(4L * 16, 16);
                float[] quadVerts = {
                        -0.3f, -0.3f, 0f, 1f,
                         0.3f, -0.3f, 0f, 1f,
                         0.3f,  0.3f, 0f, 1f,
                        -0.3f,  0.3f, 0f, 1f
                };
                vdata.copyFrom(MemorySegment.ofArray(quadVerts));
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                var idata = arena.allocateFrom(ValueLayout.JAVA_INT, 0, 1, 2, 0, 2, 3);
                ibuf.upload(idata, 0, 0, idata.byteSize());

                var instData = arena.allocate(2L * 32, 16);
                float[] instances = {
                        -0.5f, 0f, 0f, 0f,  1f, 0f, 0f, 1f, // left instance: RED
                         0.5f, 0f, 0f, 0f,  0f, 0f, 1f, 1f  // right instance: BLUE
                };
                instData.copyFrom(MemorySegment.ofArray(instances));
                instBuf.upload(instData, 0, 0, instData.byteSize());

                try (var enc = device.beginFrame()) {
                    var progEnc = Objects.requireNonNull(enc.queryCapability(GPUProgrammableEncoder.class));
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "inst_pass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, size, size)));
                    progEnc.setPipeline(pipeline);
                    progEnc.setVertexBuffer(0, vbuf, 0L);
                    progEnc.setVertexBuffer(1, instBuf, 0L);
                    progEnc.setIndexBuffer(ibuf, 0L);
                    progEnc.drawIndexed(6, 2, 0, 0, 0);
                    progEnc.endProgrammableRenderPass();
                    device.submit(enc);
                }

                var pixels = arena.allocate((long) size * size * 4, 4);
                readback.readback(colorTex, pixels, size * 4);
                long leftOff = ((long) (size / 2) * size + (size / 4)) * 4;
                long rightOff = ((long) (size / 2) * size + (size * 3 / 4)) * 4;
                long centerOff = ((long) (size / 2) * size + (size / 2)) * 4;

                int lr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff));
                int lg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff + 1));
                int lb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff + 2));
                int rr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff));
                int rg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff + 1));
                int rb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff + 2));
                int cr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff));
                int cg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 1));
                int cb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 2));

                assertTrue(lr > 200 && lg < 30 && lb < 30,
                        "Left instance must be RED, got RGB(" + lr + "," + lg + "," + lb + ")");
                assertTrue(rb > 200 && rg < 30 && rr < 30,
                        "Right instance must be BLUE, got RGB(" + rr + "," + rg + "," + rb + ")");
                assertTrue(cr < 30 && cg < 30 && cb < 30,
                        "Gap between instances must remain BLACK, got RGB(" + cr + "," + cg + "," + cb + ")");
            }
        }
    }

    /// Runs a depth-only pass followed by binding the resulting depth texture with a PCF comparison sampler.
    @Test void depthOnlyPassAndComparisonSamplerBinding() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
        final int size = 32;
        var bundle = Oruto3DShaders.compileBundle();
        var vsProgram = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.VS_UNLIT);
        var fsProgram = ShaderPipelineBridge.toShaderProgram(bundle, Oruto3DShaders.FS_UNLIT);
        var vertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(Oruto3DShaders.module(), Oruto3DShaders.VS_UNLIT);
        var depthLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                Oruto3DShaders.module(),
                Map.of(new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_UNLIT);
        var colorLayoutDescs = ShaderPipelineBridge.deriveBindGroupLayouts(
                Oruto3DShaders.module(),
                Map.of(
                        new ShaderPipelineBridge.BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER,
                        new ShaderPipelineBridge.BindingSlot(0, 1), GPUBindingType.DEPTH_TEXTURE,
                        new ShaderPipelineBridge.BindingSlot(0, 2), GPUBindingType.COMPARISON_SAMPLER),
                Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT);

        try (var device = new VulkanGPUBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var progDevice = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));

            try (var shadowDepth = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(),
                    "Shadow map depth"));
                 var colorTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "Shadow consumer color"));
                 var shadowSampler = progDevice.createSampler(GPUSamplerDescriptor.SHADOW_PCF);
                 var depthBgl = progDevice.createBindGroupLayout(depthLayoutDescs.getFirst());
                 var colorBgl = progDevice.createBindGroupLayout(colorLayoutDescs.getFirst());
                 var depthPipeline = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "shadow_depth_only",
                    vsProgram,
                    null,
                    vertexLayouts,
                    List.of(depthBgl),
                    GPUTopology.TRIANGLES,
                    GPUCullMode.BACK,
                    GPUDepthState.READ_WRITE_LESS,
                    List.of(),
                    GPUTextureFormat.DEPTH32_FLOAT,
                    GPUBlendState.SRC));
                 var colorPipeline = progDevice.createRenderPipeline(new GPURenderPipelineDescriptor(
                    "shadow_consumer",
                    vsProgram,
                    fsProgram,
                    vertexLayouts,
                    List.of(colorBgl),
                    GPUTopology.TRIANGLES,
                    GPUCullMode.NONE,
                    GPUDepthState.DISABLED,
                    List.of(GPUTextureFormat.RGBA8_UNORM),
                    null,
                    GPUBlendState.SRC));
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(
                    3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "Shadow tri"));
                 var ubuf = device.createBuffer(new GPUBufferDescriptor(
                    GPU3DPipelineKind.UNIFORM_SIZE_BYTES, GPUBufferUsage.UNIFORM.mask(), true, "Shadow UBO"));
                 var depthBg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                    "depth_only_bg",
                    depthBgl,
                    List.of(new GPUBindGroupEntry.BufferBinding(0, ubuf, 0, GPU3DPipelineKind.UNIFORM_SIZE_BYTES))));
                 var colorBg = progDevice.createBindGroup(new GPUBindGroupDescriptor(
                    "shadow_consumer_bg",
                    colorBgl,
                    List.of(
                            new GPUBindGroupEntry.BufferBinding(0, ubuf, 0, GPU3DPipelineKind.UNIFORM_SIZE_BYTES),
                            new GPUBindGroupEntry.TextureBinding(1, shadowDepth),
                            new GPUBindGroupEntry.SamplerBinding(2, shadowSampler))))) {

                var vdata = arena.allocate(3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
                put3DVertex(vdata, 0, -1f, -1f, 0.4f, 0f, 1f, 0f, 1f);
                put3DVertex(vdata, 1,  3f, -1f, 0.4f, 0f, 1f, 0f, 1f);
                put3DVertex(vdata, 2, -1f,  3f, 0.4f, 0f, 1f, 0f, 1f);
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                var udata = arena.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, 16);
                putIdentity3DUniforms(udata);
                ubuf.upload(udata, 0, 0, udata.byteSize());

                try (var enc = device.beginFrame()) {
                    var progEnc = Objects.requireNonNull(enc.queryCapability(GPUProgrammableEncoder.class));
                    // Pass 1: Depth-only shadow pass.
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "shadow_pass",
                            List.of(),
                            new GPUDepthAttachment(shadowDepth, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                            new GPUViewport(0, 0, size, size)));
                    progEnc.setPipeline(depthPipeline);
                    progEnc.setBindGroup(0, depthBg, 0);
                    progEnc.setVertexBuffer(0, vbuf, 0L);
                    progEnc.draw(3, 1, 0, 0);
                    progEnc.endProgrammableRenderPass();

                    // Pass 2: Color pass binding the rendered depth texture and comparison sampler.
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "color_pass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, size, size)));
                    progEnc.setPipeline(colorPipeline);
                    progEnc.setBindGroup(0, colorBg, 0);
                    progEnc.setVertexBuffer(0, vbuf, 0L);
                    progEnc.draw(3, 1, 0, 0);
                    progEnc.endProgrammableRenderPass();
                    device.submit(enc);
                }

                var pixels = arena.allocate((long) size * size * 4, 4);
                readback.readback(colorTex, pixels, size * 4);
                long centerOff = ((long) (size / 2) * size + (size / 2)) * 4;
                int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff));
                int g = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 1));
                int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, centerOff + 2));
                assertTrue(g > 200 && r < 30 && b < 30,
                        "Expected GREEN center pixel after depth-only pass, got RGB(" + r + "," + g + "," + b + ")");
            }
        }
    }
}
