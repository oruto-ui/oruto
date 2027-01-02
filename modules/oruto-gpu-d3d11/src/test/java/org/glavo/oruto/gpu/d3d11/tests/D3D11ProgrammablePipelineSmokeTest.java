package org.glavo.oruto.gpu.d3d11.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.shader.emit.DXBCEmitter;
import org.glavo.oruto.shader.ir.Expr;
import org.glavo.oruto.shader.ir.SamplerBinding;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.ShaderValidator;
import org.glavo.oruto.shader.ir.StageInput;
import org.glavo.oruto.shader.ir.StageOutput;
import org.glavo.oruto.shader.ir.Stmt;
import org.glavo.oruto.shader.ir.TextureBinding;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Live Direct3D 11 smoke tests for Slice 214 programmable pipelines, bind groups,
/// ring-buffered dynamic UBO offsets, instanced vertex layouts, and depth-only passes.
@NotNullByDefault
final class D3D11ProgrammablePipelineSmokeTest {
    /// Writes one 64-byte vertex compatible with {@link Oruto3DShaders}.
    private static void putMeshVertex(MemorySegment seg, int idx,
                                      float x, float y, float z,
                                      float r, float g, float b, float a) {
        long base = (long) idx * GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
        seg.set(ValueLayout.JAVA_FLOAT, base, x);
        seg.set(ValueLayout.JAVA_FLOAT, base + 4, y);
        seg.set(ValueLayout.JAVA_FLOAT, base + 8, z);
        seg.set(ValueLayout.JAVA_FLOAT, base + 12, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 16, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 20, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 24, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 28, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 32, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 36, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 40, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 44, 0f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 48, r);
        seg.set(ValueLayout.JAVA_FLOAT, base + 52, g);
        seg.set(ValueLayout.JAVA_FLOAT, base + 56, b);
        seg.set(ValueLayout.JAVA_FLOAT, base + 60, a);
    }

    /// Writes an identity-MVP 256-byte uniform block compatible with {@link Oruto3DShaders}.
    private static void putIdentityUniforms(MemorySegment seg) {
        seg.fill((byte) 0);
        // mvp0..mvp3 = identity
        seg.set(ValueLayout.JAVA_FLOAT, 0, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 20, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 40, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 60, 1f);
        // model0..model3 = identity
        seg.set(ValueLayout.JAVA_FLOAT, 64, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 84, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 104, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 124, 1f);
        // normalMat0..normalMat2 = identity
        seg.set(ValueLayout.JAVA_FLOAT, 128, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 148, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, 168, 1f);
    }

    /// Reads the RGB bytes of pixel {@code (x, y)} from an RGBA8 buffer.
    private static int[] readRgb(MemorySegment pixels, int width, int x, int y) {
        long off = ((long) y * width + x) * 4L;
        return new int[]{
                Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off)),
                Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 1)),
                Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 2))
        };
    }

    /// Verifies capability reporting and queries for {@link GPUProgrammableDevice} and {@link GPUProgrammableEncoder}.
    @Test void capabilitiesAndQueries() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var device = D3D11GPUBackend.createWarp()) {
            var caps = device.capabilities();
            assertEquals(GPUBackendKind.D3D11, caps.backendKind());
            assertTrue(caps.supportsProgrammablePipelines());
            assertFalse(caps.supportsCompute());
            assertTrue(caps.supportsStorageBuffers());
            assertEquals(256, caps.minUniformBufferOffsetAlignment());
            assertEquals(4, caps.maxColorAttachments());
            assertEquals(4, caps.maxBindGroups());

            assertNotNull(device.queryCapability(GPUProgrammableDevice.class));
            try (var enc = device.beginFrame()) {
                assertNotNull(enc.queryCapability(GPUProgrammableEncoder.class));
            }
        }
    }

    /// Renders via {@link Oruto3DShaders} DXBC using a {@link MappableRingBuffer} dynamic UBO at offset 256.
    @Test void oruto3dShaderWithDynamicRingOffset() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int size = 32;
        try (var device = D3D11GPUBackend.createWarp();
             var arena = Arena.ofConfined()) {
            var prog = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(prog);
            assertNotNull(readback);

            try (var colorTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(), "prog color"));
                 var depthTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask(), "prog depth"));
                 var dummyTex = device.createTexture(new GPUTextureDescriptor(
                    1, 1, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(), "white"));
                 var sampler = prog.createSampler(GPUSamplerDescriptor.LINEAR_CLAMP);
                 var layout = prog.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("mesh3d", List.of(
                         new GPUBindGroupLayoutEntry(0, GPUShaderStage.ALL_GRAPHICS_BITS,
                                 GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "uniforms"),
                         new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT_BIT,
                                 GPUBindingType.SAMPLED_TEXTURE, "albedoTex"),
                         new GPUBindGroupLayoutEntry(2, GPUShaderStage.FRAGMENT_BIT,
                                 GPUBindingType.SAMPLER, "albedoSampler"))));
                 var ring = new MappableRingBuffer(device, GPUBufferUsage.UNIFORM.mask(), 1024, "uboRing");
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(
                         3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "verts"))) {

                var whitePixel = arena.allocate(4, 4);
                whitePixel.set(ValueLayout.JAVA_INT, 0, 0xFFFFFFFF);
                dummyTex.uploadRegion(0, 0, 1, 1, whitePixel, 4);

                var vdata = arena.allocate(3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
                putMeshVertex(vdata, 0, -1f, -1f, 0.5f, 1f, 0f, 0f, 1f);
                putMeshVertex(vdata, 1,  3f, -1f, 0.5f, 1f, 0f, 0f, 1f);
                putMeshVertex(vdata, 2, -1f,  3f, 0.5f, 1f, 0f, 0f, 1f);
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                ring.beginFrame();
                // First 256 bytes intentionally stay zero so ignoring dynamicOffset fails the assertion.
                var unused = ring.allocate(256, 256);
                unused.mapped().fill((byte) 0);
                var active = ring.allocate(256, 256);
                assertEquals(256, active.offsetBytes());
                putIdentityUniforms(active.mapped());
                ring.flush();

                var vs = new GPUShaderProgram(Oruto3DShaders.VS_UNLIT, "oruto3d_vs_unlit_v1",
                        GPUShaderStage.VERTEX, Oruto3DShaders.VS_UNLIT,
                        Map.of(GPUShaderFormat.DXBC_5_0, Oruto3DShaders.dxbcBytes(Oruto3DShaders.VS_UNLIT)));
                var fs = new GPUShaderProgram(Oruto3DShaders.FS_UNLIT, "oruto3d_fs_unlit_v1",
                        GPUShaderStage.FRAGMENT, Oruto3DShaders.FS_UNLIT,
                        Map.of(GPUShaderFormat.DXBC_5_0, Oruto3DShaders.dxbcBytes(Oruto3DShaders.FS_UNLIT)));
                var vertexLayout = new GPUVertexBufferLayout(
                        GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUVertexStepMode.VERTEX, List.of(
                        new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0),
                        new GPUVertexAttribute(1, 16, GPUVertexFormat.FLOAT32X4, "NORMAL", 0),
                        new GPUVertexAttribute(2, 32, GPUVertexFormat.FLOAT32X4, "TEXCOORD", 0),
                        new GPUVertexAttribute(3, 48, GPUVertexFormat.FLOAT32X4, "COLOR", 0)));

                try (var bindGroup = prog.createBindGroup(new GPUBindGroupDescriptor("mesh3dGroup", layout, List.of(
                        new GPUBindGroupEntry.BufferBinding(0, active.buffer(), 0, 256),
                        new GPUBindGroupEntry.TextureBinding(1, dummyTex),
                        new GPUBindGroupEntry.SamplerBinding(2, sampler))));
                     var pipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                             "unlitProg", vs, fs, List.of(vertexLayout), List.of(layout),
                             GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.READ_WRITE_LESS,
                             List.of(GPUTextureFormat.RGBA8_UNORM), GPUTextureFormat.DEPTH32_FLOAT,
                             GPUBlendState.SRC))) {

                    try (var enc = device.beginFrame()) {
                        var pe = enc.queryCapability(GPUProgrammableEncoder.class);
                        assertNotNull(pe);
                        pe.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                                "unlitPass",
                                List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                                new GPUDepthAttachment(depthTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                                new GPUViewport(0, 0, size, size)));
                        // Intentionally bind vertex buffer BEFORE setPipeline to verify deferred stride resolution.
                        pe.setVertexBuffer(0, vbuf, 0);
                        pe.setPipeline(pipeline);
                        pe.setBindGroup(0, bindGroup, active.offsetBytes());
                        pe.draw(3, 1, 0, 0);
                        pe.endProgrammableRenderPass();
                        long fence = device.submit(enc);
                        ring.endFrame(fence);
                    }
                }

                var pixels = arena.allocate((long) size * size * 4L, 4);
                readback.readback(colorTex, pixels, size * 4);
                int[] center = readRgb(pixels, size, size / 2, size / 2);
                assertTrue(center[0] > 230 && center[1] < 20 && center[2] < 20,
                        "Expected RED center from dynamic UBO offset 256, got RGB("
                                + center[0] + "," + center[1] + "," + center[2] + ")");
            }
        }
    }

    /// Renders 2 instances in one {@code drawIndexed} call using a per-instance vertex buffer layout.
    @Test void instancedIndexedDraw() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int size = 32;

        // Custom SM 5.0 DXBC shader pair: slot 0 = quad position, slot 1 = per-instance offset & color.
        var inPos = new StageInput("pos", ShaderType.VEC4, null, 0, "POSITION", 0, false, false);
        var inOffset = new StageInput("instOffset", ShaderType.VEC4, null, 1, "TEXCOORD", 0, false, false);
        var inColor = new StageInput("instColor", ShaderType.VEC4, null, 2, "COLOR", 0, false, false);
        var outClip = new StageOutput("clipPos", ShaderType.VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);
        var outColor = new StageOutput("vColor", ShaderType.VEC4, null, 0, "COLOR", 0, false, false);
        var fsInPos = new StageInput("pos", ShaderType.VEC4, ShaderBuiltIn.FRAG_COORD, 0, "SV_Position", 0, false, false);
        var fsInColor = new StageInput("vColor", ShaderType.VEC4, null, 0, "COLOR", 0, false, false);
        var fsOutColor = new StageOutput("color", ShaderType.VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);

        var vsFn = new ShaderFunction("vs_inst", ShaderStage.VERTEX, List.of(), null,
                List.of(inPos, inOffset, inColor), List.of(outClip, outColor), List.of(
                new Stmt.StageOutputWrite(outClip,
                        new Expr.Binary(org.glavo.oruto.shader.ir.BinaryOp.ADD,
                                new Expr.StageInputRef(inPos), new Expr.StageInputRef(inOffset))),
                new Stmt.StageOutputWrite(outColor, new Expr.StageInputRef(inColor))));
        var fsFn = new ShaderFunction("fs_inst", ShaderStage.FRAGMENT, List.of(), null,
                List.of(fsInPos, fsInColor), List.of(fsOutColor), List.of(
                new Stmt.StageOutputWrite(fsOutColor, new Expr.StageInputRef(fsInColor))));
        var module = new ShaderModule("InstTest", List.of(), List.of(), List.of(), List.of(vsFn, fsFn));
        ShaderValidator.validate(module);

        var vs = new GPUShaderProgram("vs_inst", "d3d11_test_vs_inst_v1", GPUShaderStage.VERTEX, "vs_inst",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(module, "vs_inst")));
        var fs = new GPUShaderProgram("fs_inst", "d3d11_test_fs_inst_v1", GPUShaderStage.FRAGMENT, "fs_inst",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(module, "fs_inst")));

        var quadLayout = new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0)));
        var instLayout = new GPUVertexBufferLayout(32, GPUVertexStepMode.INSTANCE, List.of(
                new GPUVertexAttribute(1, 0, GPUVertexFormat.FLOAT32X4, "TEXCOORD", 0),
                new GPUVertexAttribute(2, 16, GPUVertexFormat.FLOAT32X4, "COLOR", 0)));

        try (var device = D3D11GPUBackend.createWarp();
             var arena = Arena.ofConfined()) {
            var prog = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(prog);
            assertNotNull(readback);

            try (var colorTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(), "inst color"));
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(64L, GPUBufferUsage.VERTEX.mask(), true, "quad"));
                 var ibuf = device.createBuffer(new GPUBufferDescriptor(24L, GPUBufferUsage.INDEX.mask(), true, "idx"));
                 var instBuf = device.createBuffer(new GPUBufferDescriptor(64L, GPUBufferUsage.INSTANCE.mask(), true, "inst"));
                 var pipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "instPipeline", vs, fs, List.of(quadLayout, instLayout), List.of(),
                         GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.DISABLED,
                         List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC))) {

                // Centered small quad spanning [-0.35, 0.35] x [-0.5, 0.5] at z=0.
                float[] quad = {
                        -0.35f, -0.5f, 0f, 1f,
                         0.35f, -0.5f, 0f, 1f,
                         0.35f,  0.5f, 0f, 1f,
                        -0.35f,  0.5f, 0f, 1f
                };
                var vdata = arena.allocateFrom(ValueLayout.JAVA_FLOAT, quad);
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                int[] indices = {0, 1, 2, 0, 2, 3};
                var idata = arena.allocateFrom(ValueLayout.JAVA_INT, indices);
                ibuf.upload(idata, 0, 0, idata.byteSize());

                // Instance 0: shifted left (x=-0.5), GREEN. Instance 1: shifted right (x=+0.5), BLUE.
                float[] instances = {
                        -0.5f, 0f, 0f, 0f,   0f, 1f, 0f, 1f,
                         0.5f, 0f, 0f, 0f,   0f, 0f, 1f, 1f
                };
                var instData = arena.allocateFrom(ValueLayout.JAVA_FLOAT, instances);
                instBuf.upload(instData, 0, 0, instData.byteSize());

                try (var enc = device.beginFrame()) {
                    var pe = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(pe);
                    pe.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "instPass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, size, size)));
                    pe.setPipeline(pipeline);
                    pe.setVertexBuffer(0, vbuf, 0);
                    pe.setVertexBuffer(1, instBuf, 0);
                    pe.setIndexBuffer(ibuf, 0);
                    pe.drawIndexed(6, 2, 0, 0, 0);
                    pe.endProgrammableRenderPass();
                    device.submit(enc);
                }

                var pixels = arena.allocate((long) size * size * 4L, 4);
                readback.readback(colorTex, pixels, size * 4);
                int[] left = readRgb(pixels, size, 8, 16);
                int[] right = readRgb(pixels, size, 24, 16);
                int[] middle = readRgb(pixels, size, 16, 16);
                assertTrue(left[1] > 230 && left[0] < 20 && left[2] < 20,
                        "Expected GREEN left instance, got RGB(" + left[0] + "," + left[1] + "," + left[2] + ")");
                assertTrue(right[2] > 230 && right[0] < 20 && right[1] < 20,
                        "Expected BLUE right instance, got RGB(" + right[0] + "," + right[1] + "," + right[2] + ")");
                assertTrue(middle[0] < 20 && middle[1] < 20 && middle[2] < 20,
                        "Expected BLACK gap between instances, got RGB(" + middle[0] + "," + middle[1] + "," + middle[2] + ")");
            }
        }
    }

    /// Renders a depth-only pass ({@code fragmentShader == null}) and samples the resulting {@code DEPTH32_FLOAT}
    /// SRV in a second pass; also validates creating a hardware PCF {@link GPUSamplerDescriptor#SHADOW_PCF} sampler.
    @Test void depthOnlyPassAndDepthSampling() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int size = 32;

        // Depth-only VS: passes NDC position directly.
        var dPos = new StageInput("pos", ShaderType.VEC4, null, 0, "POSITION", 0, false, false);
        var dClip = new StageOutput("clipPos", ShaderType.VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);
        var depthOnlyVs = new ShaderFunction("vs_depth", ShaderStage.VERTEX, List.of(), null,
                List.of(dPos), List.of(dClip), List.of(
                new Stmt.StageOutputWrite(dClip, new Expr.StageInputRef(dPos))));
        var depthModule = new ShaderModule("DepthOnly", List.of(), List.of(), List.of(), List.of(depthOnlyVs));
        ShaderValidator.validate(depthModule);

        // Fullscreen depth-visualizer shader pair sampling the R32_FLOAT depth SRV.
        var depthTexBinding = new TextureBinding("depthTex", 0, 0, 0, ShaderType.FLOAT);
        var depthSamplerBinding = new SamplerBinding("depthSampler", 0, 1, 0);
        var sPos = new StageInput("pos", ShaderType.VEC4, null, 0, "POSITION", 0, false, false);
        var sUv = new StageInput("uv", ShaderType.VEC4, null, 1, "TEXCOORD", 0, false, false);
        var sOutClip = new StageOutput("clipPos", ShaderType.VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false);
        var sOutUv = new StageOutput("outUv", ShaderType.VEC4, null, 0, "TEXCOORD", 0, false, false);
        var sfPos = new StageInput("pos", ShaderType.VEC4, ShaderBuiltIn.FRAG_COORD, 0, "SV_Position", 0, false, false);
        var sfUv = new StageInput("uv", ShaderType.VEC4, null, 0, "TEXCOORD", 0, false, false);
        var sfOut = new StageOutput("color", ShaderType.VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var visVs = new ShaderFunction("vs_vis", ShaderStage.VERTEX, List.of(), null,
                List.of(sPos, sUv), List.of(sOutClip, sOutUv), List.of(
                new Stmt.StageOutputWrite(sOutClip, new Expr.StageInputRef(sPos)),
                new Stmt.StageOutputWrite(sOutUv, new Expr.StageInputRef(sUv))));
        var sampleExpr = new Expr.TexSampleLod(
                depthTexBinding, depthSamplerBinding,
                new Expr.Swizzle(new Expr.StageInputRef(sfUv), "xy"),
                new Expr.FloatLit(0f));
        var dScalar = new Expr.Swizzle(sampleExpr, "x");
        var visFs = new ShaderFunction("fs_vis", ShaderStage.FRAGMENT, List.of(), null,
                List.of(sfPos, sfUv), List.of(sfOut), List.of(
                new Stmt.StageOutputWrite(sfOut,
                        new Expr.Construct(ShaderType.VEC4,
                                List.of(dScalar, dScalar, dScalar, new Expr.FloatLit(1f))))));
        var visModule = new ShaderModule("DepthVis", List.of(),
                List.of(depthTexBinding), List.of(depthSamplerBinding), List.of(visVs, visFs));
        ShaderValidator.validate(visModule);

        var vsDepth = new GPUShaderProgram("vs_depth", "d3d11_test_vs_depth_v1", GPUShaderStage.VERTEX, "vs_depth",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(depthModule, "vs_depth")));
        var vsVis = new GPUShaderProgram("vs_vis", "d3d11_test_vs_vis_v1", GPUShaderStage.VERTEX, "vs_vis",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(visModule, "vs_vis")));
        var fsVis = new GPUShaderProgram("fs_vis", "d3d11_test_fs_vis_v1", GPUShaderStage.FRAGMENT, "fs_vis",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(visModule, "fs_vis")));

        var posOnlyLayout = new GPUVertexBufferLayout(16, GPUVertexStepMode.VERTEX, List.of(
                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0)));
        var posUvLayout = new GPUVertexBufferLayout(32, GPUVertexStepMode.VERTEX, List.of(
                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0),
                new GPUVertexAttribute(1, 16, GPUVertexFormat.FLOAT32X4, "TEXCOORD", 0)));

        try (var device = D3D11GPUBackend.createWarp();
             var arena = Arena.ofConfined()) {
            var prog = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(prog);
            assertNotNull(readback);

            try (var depthTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(), "shadowDepth"));
                 var colorTex = device.createTexture(new GPUTextureDescriptor(
                    size, size, GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(), "visColor"));
                 var depthSampler = prog.createSampler(GPUSamplerDescriptor.NEAREST_CLAMP);
                 var pcfSampler = prog.createSampler(GPUSamplerDescriptor.SHADOW_PCF);
                 var layout = prog.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("depthSample", List.of(
                         new GPUBindGroupLayoutEntry(0, GPUShaderStage.FRAGMENT_BIT,
                                 GPUBindingType.DEPTH_TEXTURE, "depthTex"),
                         new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT_BIT,
                                 GPUBindingType.SAMPLER, "depthSampler"))));
                 var bindGroup = prog.createBindGroup(new GPUBindGroupDescriptor("depthSampleGroup", layout, List.of(
                         new GPUBindGroupEntry.TextureBinding(0, depthTex),
                         new GPUBindGroupEntry.SamplerBinding(1, depthSampler))));
                 var depthPipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "depthOnly", vsDepth, null, List.of(posOnlyLayout), List.of(),
                         GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.READ_WRITE_LESS,
                         List.of(), GPUTextureFormat.DEPTH32_FLOAT, GPUBlendState.SRC));
                 var visPipeline = prog.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "depthVis", vsVis, fsVis, List.of(posUvLayout), List.of(layout),
                         GPUTopology.TRIANGLES, GPUCullMode.NONE, GPUDepthState.DISABLED,
                         List.of(GPUTextureFormat.RGBA8_UNORM), null, GPUBlendState.SRC));
                 var leftQuad = device.createBuffer(new GPUBufferDescriptor(
                         6L * 16L, GPUBufferUsage.VERTEX.mask(), true, "leftQuad"));
                 var fullQuad = device.createBuffer(new GPUBufferDescriptor(
                         6L * 32L, GPUBufferUsage.VERTEX.mask(), true, "fullQuad"))) {

                assertNotNull(pcfSampler.descriptor().compareOp());

                // Left half of screen (x in [-1, 0]) at depth z = 0.25.
                float[] leftVerts = {
                        -1f, -1f, 0.25f, 1f,   0f, -1f, 0.25f, 1f,   0f,  1f, 0.25f, 1f,
                        -1f, -1f, 0.25f, 1f,   0f,  1f, 0.25f, 1f,  -1f,  1f, 0.25f, 1f
                };
                var ldata = arena.allocateFrom(ValueLayout.JAVA_FLOAT, leftVerts);
                leftQuad.upload(ldata, 0, 0, ldata.byteSize());

                // Fullscreen quad with UVs in [0, 1].
                float[] fullVerts = {
                        -1f, -1f, 0f, 1f,  0f, 1f, 0f, 0f,
                         1f, -1f, 0f, 1f,  1f, 1f, 0f, 0f,
                         1f,  1f, 0f, 1f,  1f, 0f, 0f, 0f,
                        -1f, -1f, 0f, 1f,  0f, 1f, 0f, 0f,
                         1f,  1f, 0f, 1f,  1f, 0f, 0f, 0f,
                        -1f,  1f, 0f, 1f,  0f, 0f, 0f, 0f
                };
                var fdata = arena.allocateFrom(ValueLayout.JAVA_FLOAT, fullVerts);
                fullQuad.upload(fdata, 0, 0, fdata.byteSize());

                try (var enc = device.beginFrame()) {
                    var pe = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(pe);
                    // Pass 1: depth-only pass writing z = 0.25 to the left half; right half stays cleared to 1.0.
                    pe.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "shadowPass", List.of(),
                            new GPUDepthAttachment(depthTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE, 1.0f),
                            new GPUViewport(0, 0, size, size)));
                    pe.setPipeline(depthPipeline);
                    pe.setVertexBuffer(0, leftQuad, 0);
                    pe.draw(6, 1, 0, 0);
                    pe.endProgrammableRenderPass();

                    // Pass 2: sample the depth SRV into an RGBA8 color target.
                    pe.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "visPass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, size, size)));
                    pe.setPipeline(visPipeline);
                    pe.setBindGroup(0, bindGroup);
                    pe.setVertexBuffer(0, fullQuad, 0);
                    pe.draw(6, 1, 0, 0);
                    pe.endProgrammableRenderPass();
                    device.submit(enc);
                }

                var pixels = arena.allocate((long) size * size * 4L, 4);
                readback.readback(colorTex, pixels, size * 4);
                int[] left = readRgb(pixels, size, 8, 16);
                int[] right = readRgb(pixels, size, 24, 16);
                // D3D11 RGBA8_UNORM render targets use an sRGB RTV view, so linear 0.25 encodes to ~137.
                int expectedSrgb = (int) Math.round((1.055 * Math.pow(0.25, 1.0 / 2.4) - 0.055) * 255.0);
                assertTrue(Math.abs(left[0] - expectedSrgb) <= 2
                                && Math.abs(left[1] - expectedSrgb) <= 2
                                && Math.abs(left[2] - expectedSrgb) <= 2,
                        "Expected sampled linear depth 0.25 (sRGB ~" + expectedSrgb + ") on left, got RGB("
                                + left[0] + "," + left[1] + "," + left[2] + ")");
                assertTrue(right[0] >= 250 && right[1] >= 250 && right[2] >= 250,
                        "Expected cleared depth 1.0 (255) on right, got RGB(" + right[0] + "," + right[1] + "," + right[2] + ")");
            }
        }
    }
}
