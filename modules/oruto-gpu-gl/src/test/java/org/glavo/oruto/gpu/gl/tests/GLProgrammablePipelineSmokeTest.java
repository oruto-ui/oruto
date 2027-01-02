package org.glavo.oruto.gpu.gl.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Live OpenGL verification for Slice 214 programmable pipelines, bind groups, ring buffers, instancing, and PCF depth passes.
@NotNullByDefault
final class GLProgrammablePipelineSmokeTest {
    /// Looks up the OpenGL backend provider and skips when unavailable on the host.
    private static GPUBackend openGLBackend() {
        var provider = ServiceLoader.load(GPUBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("opengl"))
                .findFirst().orElseThrow();
        Assumptions.assumeTrue(provider.isAvailable());
        return provider.create();
    }

    /// Writes one 64-byte vertex matching {@link Oruto3DShaders} layout.
    private static void putVertex3D(MemorySegment seg, int idx,
                                    float x, float y, float z,
                                    float r, float g, float b, float a) {
        long base = (long) idx * GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
        seg.set(ValueLayout.JAVA_FLOAT, base, x);
        seg.set(ValueLayout.JAVA_FLOAT, base + 4, y);
        seg.set(ValueLayout.JAVA_FLOAT, base + 8, z);
        seg.set(ValueLayout.JAVA_FLOAT, base + 12, 1f);
        seg.set(ValueLayout.JAVA_FLOAT, base + 24, 1f); // normal +Z
        seg.set(ValueLayout.JAVA_FLOAT, base + 48, r);
        seg.set(ValueLayout.JAVA_FLOAT, base + 52, g);
        seg.set(ValueLayout.JAVA_FLOAT, base + 56, b);
        seg.set(ValueLayout.JAVA_FLOAT, base + 60, a);
    }

    /// Writes identity MVP/model/normal matrices into a 256-byte {@code Mesh3dUniforms} block.
    private static void putIdentityUniforms(MemorySegment seg) {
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

    /// Creates a GLSL 330 shader program descriptor for testing.
    private static GPUShaderProgram glslProgram(String label, GPUShaderStage stage, String source) {
        return new GPUShaderProgram(
                label,
                label + "-v1",
                stage,
                "main",
                Map.of(GPUShaderFormat.GLSL_330, source.getBytes(StandardCharsets.UTF_8)));
    }

    /// Verifies programmable capabilities and limits reported by the OpenGL device.
    @Test void reportsProgrammableCapabilities() {
        try (var device = openGLBackend().createDevice()) {
            var caps = device.capabilities();
            assertTrue(caps.supportsProgrammablePipelines());
            assertEquals(caps.supportsCompute(), caps.supportsStorageBuffers());
            if (Boolean.getBoolean("oruto.gl.disableCompute")) {
                assertFalse(caps.supportsCompute());
            }
            assertTrue(caps.minUniformBufferOffsetAlignment() >= 1);
            assertEquals(0, caps.minUniformBufferOffsetAlignment() & (caps.minUniformBufferOffsetAlignment() - 1));
            assertTrue(caps.maxColorAttachments() >= 1 && caps.maxColorAttachments() <= 4);
            assertEquals(4, caps.maxBindGroups());
            assertNotNull(device.queryCapability(GPUProgrammableDevice.class));
            try (var enc = device.beginFrame()) {
                assertNotNull(enc.queryCapability(GPUProgrammableEncoder.class));
            }
        }
    }

    /// Renders via {@link Oruto3DShaders} GLSL 330 with a dynamic UBO allocated at a non-zero aligned offset.
    @Test void dynamicUniformRingBufferAtNonZeroOffset() {
        final int size = 32;
        try (var device = openGLBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var progDev = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(progDev);
            assertNotNull(readback);

            int uboAlign = device.capabilities().minUniformBufferOffsetAlignment();
            int stride = Math.max(uboAlign, GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
            try (var ring = new MappableRingBuffer(device, GPUBufferUsage.UNIFORM.mask(), stride * 4, "prog-ubo");
                 var colorTex = device.createTexture(new GPUTextureDescriptor(size, size,
                         GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask()
                                 | GPUTextureUsage.COPY_SRC.mask(),
                         "prog color"));
                 var depthTex = device.createTexture(new GPUTextureDescriptor(size, size,
                         GPUTextureFormat.DEPTH32_FLOAT,
                         GPUTextureUsage.DEPTH_ATTACHMENT.mask(),
                         "prog depth"));
                 var dummyTex = device.createTexture(new GPUTextureDescriptor(1, 1,
                         GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.COPY_DST.mask(),
                         "prog albedo"));
                 var sampler = progDev.createSampler(GPUSamplerDescriptor.LINEAR_CLAMP);
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(
                         3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, GPUBufferUsage.VERTEX.mask(), true, "prog verts"));
                 var layout = progDev.createBindGroupLayout(new GPUBindGroupLayoutDescriptor(
                         "oruto3d-layout",
                         List.of(
                                 new GPUBindGroupLayoutEntry(0,
                                         GPUShaderStage.VERTEX.mask() | GPUShaderStage.FRAGMENT.mask(),
                                         GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "Mesh3dUniforms"),
                                 new GPUBindGroupLayoutEntry(1,
                                         GPUShaderStage.FRAGMENT.mask(),
                                         GPUBindingType.SAMPLED_TEXTURE, "albedoTex"),
                                 new GPUBindGroupLayoutEntry(2,
                                         GPUShaderStage.FRAGMENT.mask(),
                                         GPUBindingType.SAMPLER, "albedoSampler"))))) {

                var vdata = arena.allocate(3L * GPU3DPipelineKind.VERTEX_STRIDE_BYTES, 16);
                putVertex3D(vdata, 0, -1f, -1f, 0.5f, 0f, 1f, 0f, 1f);
                putVertex3D(vdata, 1,  3f, -1f, 0.5f, 0f, 1f, 0f, 1f);
                putVertex3D(vdata, 2, -1f,  3f, 0.5f, 0f, 1f, 0f, 1f);
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                var white = arena.allocate(4);
                white.fill((byte) 0xFF);
                dummyTex.uploadRegion(0, 0, 1, 1, white, 4);

                var vs = glslProgram(Oruto3DShaders.VS_UNLIT, GPUShaderStage.VERTEX,
                        Oruto3DShaders.glsl330Source(Oruto3DShaders.VS_UNLIT));
                var fs = glslProgram(Oruto3DShaders.FS_UNLIT, GPUShaderStage.FRAGMENT,
                        Oruto3DShaders.glsl330Source(Oruto3DShaders.FS_UNLIT));

                var vertexLayout = new GPUVertexBufferLayout(
                        GPU3DPipelineKind.VERTEX_STRIDE_BYTES,
                        GPUVertexStepMode.VERTEX,
                        List.of(
                                new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X4, "POSITION", 0),
                                new GPUVertexAttribute(1, 16, GPUVertexFormat.FLOAT32X4, "NORMAL", 0),
                                new GPUVertexAttribute(2, 32, GPUVertexFormat.FLOAT32X4, "TEXCOORD", 0),
                                new GPUVertexAttribute(3, 48, GPUVertexFormat.FLOAT32X4, "COLOR", 0)));

                try (var pipeline = progDev.createRenderPipeline(new GPURenderPipelineDescriptor(
                        "prog-unlit-3d",
                        vs, fs,
                        List.of(vertexLayout),
                        List.of(layout),
                        GPUTopology.TRIANGLES,
                        GPUCullMode.NONE,
                        GPUDepthState.READ_WRITE_LESS,
                        List.of(GPUTextureFormat.RGBA8_UNORM),
                        GPUTextureFormat.DEPTH32_FLOAT,
                        GPUBlendState.SRC))) {

                    ring.beginFrame();
                    // First allocation at offset 0 is intentionally zeroed (degenerate MVP).
                    var zeroAlloc = ring.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uboAlign);
                    zeroAlloc.mapped().fill((byte) 0);
                    // Second allocation lives at a non-zero aligned offset and holds identity matrices.
                    var validAlloc = ring.allocate(GPU3DPipelineKind.UNIFORM_SIZE_BYTES, uboAlign);
                    assertTrue(validAlloc.offsetBytes() > 0);
                    assertEquals(0, validAlloc.offsetBytes() % uboAlign);
                    assertSame(zeroAlloc.buffer(), validAlloc.buffer());
                    putIdentityUniforms(validAlloc.mapped());
                    ring.flush();

                    try (var bindGroup = progDev.createBindGroup(new GPUBindGroupDescriptor(
                            "oruto3d-group",
                            layout,
                            List.of(
                                    new GPUBindGroupEntry.BufferBinding(0, validAlloc.buffer(), 0,
                                            GPU3DPipelineKind.UNIFORM_SIZE_BYTES),
                                    new GPUBindGroupEntry.TextureBinding(1, dummyTex),
                                    new GPUBindGroupEntry.SamplerBinding(2, sampler))))) {
                        long fence;
                        try (var enc = device.beginFrame()) {
                            var progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                            assertNotNull(progEnc);
                            progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                                    "dyn-ubo-pass",
                                    List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK),
                                            GPUStoreOp.STORE)),
                                    new GPUDepthAttachment(depthTex, GPULoadOp.clear(Color.BLACK),
                                            GPUStoreOp.STORE, 1f),
                                    new GPUViewport(0, 0, size, size)));
                            progEnc.setPipeline(pipeline);
                            progEnc.setBindGroup(0, bindGroup, validAlloc.offsetBytes());
                            progEnc.setVertexBuffer(0, vbuf, 0);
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
                    assertTrue(g > 200 && r < 30 && b < 30,
                            "Expected GREEN from dynamic UBO offset " + validAlloc.offsetBytes()
                                    + ", got RGB(" + r + "," + g + "," + b + ")");
                }
            }
        }
    }

    /// Renders two instances in one {@code drawIndexed} call using a per-instance vertex buffer slot.
    @Test void instancedIndexedDrawWithPerInstanceVertexSlot() {
        final int size = 64;
        String vsSrc = """
                #version 330 core
                layout(location = 0) in vec2 a_pos;
                layout(location = 1) in vec2 a_offset;
                layout(location = 2) in vec4 a_color;
                out vec4 v_color;
                void main() {
                    vec2 p = a_pos + a_offset;
                    gl_Position = vec4(p.x, -p.y, 0.0, 1.0);
                    v_color = a_color;
                }
                """;
        String fsSrc = """
                #version 330 core
                in vec4 v_color;
                layout(location = 0) out vec4 fragColor;
                void main() {
                    fragColor = v_color;
                }
                """;

        try (var device = openGLBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var progDev = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(progDev);
            assertNotNull(readback);

            try (var colorTex = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.RGBA8_UNORM,
                    GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                    "inst color"));
                 var vbuf = device.createBuffer(new GPUBufferDescriptor(
                         4L * 8, GPUBufferUsage.VERTEX.mask(), true, "quad verts"));
                 var ibuf = device.createBuffer(new GPUBufferDescriptor(
                         6L * 4, GPUBufferUsage.INDEX.mask(), true, "quad indices"));
                 var instBuf = device.createBuffer(new GPUBufferDescriptor(
                         2L * 24, GPUBufferUsage.INSTANCE.mask(), true, "instances"));
                 var pipeline = progDev.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "instanced-quad",
                         glslProgram("vs_inst", GPUShaderStage.VERTEX, vsSrc),
                         glslProgram("fs_inst", GPUShaderStage.FRAGMENT, fsSrc),
                         List.of(
                                 new GPUVertexBufferLayout(8, GPUVertexStepMode.VERTEX, List.of(
                                         new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X2, "POSITION", 0))),
                                 new GPUVertexBufferLayout(24, GPUVertexStepMode.INSTANCE, List.of(
                                         new GPUVertexAttribute(1, 0, GPUVertexFormat.FLOAT32X2, "TEXCOORD", 0),
                                         new GPUVertexAttribute(2, 8, GPUVertexFormat.FLOAT32X4, "COLOR", 0)))),
                         List.of(),
                         GPUTopology.TRIANGLES,
                         GPUCullMode.NONE,
                         GPUDepthState.DISABLED,
                         List.of(GPUTextureFormat.RGBA8_UNORM),
                         null,
                         GPUBlendState.SRC))) {

                // Centered quad of half-size 0.35.
                var vdata = arena.allocate(4L * 8, 4);
                float[] verts = {
                        -0.35f, -0.35f,
                         0.35f, -0.35f,
                         0.35f,  0.35f,
                        -0.35f,  0.35f
                };
                for (int i = 0; i < verts.length; i++) vdata.setAtIndex(ValueLayout.JAVA_FLOAT, i, verts[i]);
                vbuf.upload(vdata, 0, 0, vdata.byteSize());

                var idata = arena.allocate(6L * 4, 4);
                int[] indices = {0, 1, 2, 0, 2, 3};
                for (int i = 0; i < indices.length; i++) idata.setAtIndex(ValueLayout.JAVA_INT, i, indices[i]);
                ibuf.upload(idata, 0, 0, idata.byteSize());

                // Instance 0: left half (-0.5, 0), RED. Instance 1: right half (+0.5, 0), BLUE.
                var instData = arena.allocate(2L * 24, 4);
                float[] instances = {
                        -0.5f, 0f, 1f, 0f, 0f, 1f,
                         0.5f, 0f, 0f, 0f, 1f, 1f
                };
                for (int i = 0; i < instances.length; i++) instData.setAtIndex(ValueLayout.JAVA_FLOAT, i, instances[i]);
                instBuf.upload(instData, 0, 0, instData.byteSize());

                try (var enc = device.beginFrame()) {
                    var progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(progEnc);
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "inst-pass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, size, size)));
                    progEnc.setPipeline(pipeline);
                    progEnc.setVertexBuffer(0, vbuf, 0);
                    progEnc.setVertexBuffer(1, instBuf, 0);
                    progEnc.setIndexBuffer(ibuf, 0);
                    progEnc.drawIndexed(6, 2, 0, 0, 0);
                    progEnc.endProgrammableRenderPass();
                    device.submit(enc);
                }

                var pixels = arena.allocate((long) size * size * 4, 4);
                readback.readback(colorTex, pixels, size * 4);
                long leftOff = ((long) (size / 2) * size + 16) * 4;
                long rightOff = ((long) (size / 2) * size + 48) * 4;
                int lr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff));
                int lg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff + 1));
                int lb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff + 2));
                int rr = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff));
                int rg = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff + 1));
                int rb = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff + 2));
                assertTrue(lr > 200 && lg < 30 && lb < 30,
                        "Left instance must be RED, got RGB(" + lr + "," + lg + "," + lb + ")");
                assertTrue(rb > 200 && rg < 30 && rr < 30,
                        "Right instance must be BLUE, got RGB(" + rr + "," + rg + "," + rb + ")");
            }
        }
    }

    /// Renders a depth-only pass and samples the resulting depth texture with a hardware PCF comparison sampler.
    @Test void depthOnlyPassAndComparisonSamplerPCF() {
        final int size = 64;
        String depthVsSrc = """
                #version 330 core
                layout(location = 0) in vec3 a_pos;
                void main() {
                    gl_Position = vec4(a_pos.x, -a_pos.y, a_pos.z * 2.0 - 1.0, 1.0);
                }
                """;
        String sampleVsSrc = """
                #version 330 core
                layout(location = 0) in vec2 a_pos;
                out vec2 v_uv;
                void main() {
                    gl_Position = vec4(a_pos.x, a_pos.y, 0.0, 1.0);
                    v_uv = a_pos * 0.5 + 0.5;
                }
                """;
        String sampleFsSrc = """
                #version 330 core
                uniform sampler2DShadow shadowTex;
                in vec2 v_uv;
                layout(location = 0) out vec4 fragColor;
                void main() {
                    float lit = texture(shadowTex, vec3(v_uv, 0.5));
                    fragColor = vec4(lit, lit, lit, 1.0);
                }
                """;

        try (var device = openGLBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var progDev = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(progDev);
            assertNotNull(readback);

            try (var shadowDepth = device.createTexture(new GPUTextureDescriptor(size, size,
                    GPUTextureFormat.DEPTH32_FLOAT,
                    GPUTextureUsage.DEPTH_ATTACHMENT.mask() | GPUTextureUsage.SAMPLED.mask(),
                    "shadow depth"));
                 var colorTex = device.createTexture(new GPUTextureDescriptor(size, size,
                         GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask(),
                         "shadow color"));
                 var cmpSampler = progDev.createSampler(GPUSamplerDescriptor.SHADOW_PCF);
                 var shadowLayout = progDev.createBindGroupLayout(new GPUBindGroupLayoutDescriptor(
                         "shadow-layout",
                         List.of(
                                 new GPUBindGroupLayoutEntry(0, GPUShaderStage.FRAGMENT.mask(),
                                         GPUBindingType.DEPTH_TEXTURE, "shadowTex"),
                                 new GPUBindGroupLayoutEntry(1, GPUShaderStage.FRAGMENT.mask(),
                                         GPUBindingType.COMPARISON_SAMPLER, "shadowSampler"))));
                 var occluderVbuf = device.createBuffer(new GPUBufferDescriptor(
                         6L * 12, GPUBufferUsage.VERTEX.mask(), true, "occluder"));
                 var screenVbuf = device.createBuffer(new GPUBufferDescriptor(
                         3L * 8, GPUBufferUsage.VERTEX.mask(), true, "fullscreen"));
                 var depthPipeline = progDev.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "depth-only",
                         glslProgram("vs_depth", GPUShaderStage.VERTEX, depthVsSrc),
                         null,
                         List.of(new GPUVertexBufferLayout(12, GPUVertexStepMode.VERTEX, List.of(
                                 new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X3, "POSITION", 0)))),
                         List.of(),
                         GPUTopology.TRIANGLES,
                         GPUCullMode.NONE,
                         GPUDepthState.READ_WRITE_LESS,
                         List.of(),
                         GPUTextureFormat.DEPTH32_FLOAT,
                         GPUBlendState.SRC));
                 var samplePipeline = progDev.createRenderPipeline(new GPURenderPipelineDescriptor(
                         "shadow-sample",
                         glslProgram("vs_shadow_sample", GPUShaderStage.VERTEX, sampleVsSrc),
                         glslProgram("fs_shadow_sample", GPUShaderStage.FRAGMENT, sampleFsSrc),
                         List.of(new GPUVertexBufferLayout(8, GPUVertexStepMode.VERTEX, List.of(
                                 new GPUVertexAttribute(0, 0, GPUVertexFormat.FLOAT32X2, "POSITION", 0)))),
                         List.of(shadowLayout),
                         GPUTopology.TRIANGLES,
                         GPUCullMode.NONE,
                         GPUDepthState.DISABLED,
                         List.of(GPUTextureFormat.RGBA8_UNORM),
                         null,
                         GPUBlendState.SRC));
                 var shadowGroup = progDev.createBindGroup(new GPUBindGroupDescriptor(
                         "shadow-group",
                         shadowLayout,
                         List.of(
                                 new GPUBindGroupEntry.TextureBinding(0, shadowDepth),
                                 new GPUBindGroupEntry.SamplerBinding(1, cmpSampler))))) {

                // Left-half occluder at canonical depth z = 0.25 (closer than comparison ref 0.5).
                var occData = arena.allocate(6L * 12, 4);
                float[] occ = {
                        -1f, -1f, 0.25f,
                         0f, -1f, 0.25f,
                         0f,  1f, 0.25f,
                        -1f, -1f, 0.25f,
                         0f,  1f, 0.25f,
                        -1f,  1f, 0.25f
                };
                for (int i = 0; i < occ.length; i++) occData.setAtIndex(ValueLayout.JAVA_FLOAT, i, occ[i]);
                occluderVbuf.upload(occData, 0, 0, occData.byteSize());

                var scrData = arena.allocate(3L * 8, 4);
                float[] scr = {-1f, -1f, 3f, -1f, -1f, 3f};
                for (int i = 0; i < scr.length; i++) scrData.setAtIndex(ValueLayout.JAVA_FLOAT, i, scr[i]);
                screenVbuf.upload(scrData, 0, 0, scrData.byteSize());

                try (var enc = device.beginFrame()) {
                    var progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(progEnc);

                    // Pass 1: depth-only occluder pass.
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "shadow-depth-pass",
                            List.of(),
                            new GPUDepthAttachment(shadowDepth, GPULoadOp.clear(Color.BLACK),
                                    GPUStoreOp.STORE, 1f),
                            new GPUViewport(0, 0, size, size)));
                    progEnc.setPipeline(depthPipeline);
                    progEnc.setVertexBuffer(0, occluderVbuf, 0);
                    progEnc.draw(6, 1, 0, 0);
                    progEnc.endProgrammableRenderPass();

                    // Pass 2: sample depth map via hardware PCF comparison sampler.
                    progEnc.beginProgrammableRenderPass(new GPURenderPassDescriptor(
                            "shadow-sample-pass",
                            List.of(new GPUColorAttachment(colorTex, GPULoadOp.clear(Color.BLACK), GPUStoreOp.STORE)),
                            null,
                            new GPUViewport(0, 0, size, size)));
                    progEnc.setPipeline(samplePipeline);
                    progEnc.setBindGroup(0, shadowGroup);
                    progEnc.setVertexBuffer(0, screenVbuf, 0);
                    progEnc.draw(3, 1, 0, 0);
                    progEnc.endProgrammableRenderPass();
                    device.submit(enc);
                }

                var pixels = arena.allocate((long) size * size * 4, 4);
                readback.readback(colorTex, pixels, size * 4);
                long leftOff = ((long) (size / 2) * size + 16) * 4;
                long rightOff = ((long) (size / 2) * size + 48) * 4;
                int leftVal = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, leftOff));
                int rightVal = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, rightOff));
                assertTrue(leftVal < 20, "Left (occluded, 0.5 > 0.25) must be shadowed/dark, got " + leftVal);
                assertTrue(rightVal > 235, "Right (clear depth, 0.5 <= 1.0) must be lit/bright, got " + rightVal);
            }
        }
    }
}
