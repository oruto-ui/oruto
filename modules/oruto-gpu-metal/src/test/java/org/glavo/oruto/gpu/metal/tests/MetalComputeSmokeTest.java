package org.glavo.oruto.gpu.metal.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.gpu.metal.MetalGPUBackend;
import org.glavo.oruto.gpu.metal.MetalGPUBackendProvider;
import org.glavo.oruto.gpu.metal.internal.MetalBuffer;
import org.glavo.oruto.gpu.metal.internal.MetalObjc;
import org.glavo.oruto.gpu.metal.internal.MetalProgrammableMappings;
import org.glavo.oruto.gpu.metal.internal.MetalProgrammableMappings.SlotKind;
import org.glavo.oruto.gpu.metal.internal.MetalStructs;
import org.glavo.oruto.shader.emit.MSLEmitter;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portable unit tests and gated macOS live GPU smoke tests for Metal compute pipelines and passes.
@NotNullByDefault
class MetalComputeSmokeTest {
    /// Minimal test-only layout handle used to exercise {@link MetalProgrammableMappings#resolveComputeSlots}.
    @NotNullByDefault
    private record StubBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) implements GPUBindGroupLayout {
        /// No-op for pure unit tests.
        @Override public void close() {}
    }

    /// Builds an {@code oruto-shader} compute kernel exercising a uniform block, read-only storage buffer,
    /// writable storage buffer, workgroup barrier, and storage texture write.
    private static ShaderModule buildComputeModule() {
        var params = new UniformBlock("Params", 0, 0, 0, List.of(
                new UniformField("dims", UVEC2),
                new UniformField("pad", UVEC2),
                new UniformField("bias", VEC4)
        ));
        var srcBuf = new StorageBufferBinding("srcBuf", 0, 1, 0, VEC4, false);
        var dstBuf = new StorageBufferBinding("dstBuf", 0, 2, 0, VEC4, true);
        var dstTex = new StorageTextureBinding("dstTex", 0, 3, 1, FLOAT);

        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var dimsRef = new UniformFieldRef(params, params.fields().get(0));
        var biasRef = new UniformFieldRef(params, params.fields().get(2));
        var tidRef = new StageInputRef(tid);

        var idx = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL, new Swizzle(tidRef, "y"), new Swizzle(dimsRef, "x")),
                new Swizzle(tidRef, "x"));

        var main = new ShaderFunction(
                "cs_fill",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid),
                List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx),
                        new VarDecl("loaded", VEC4, new StorageBufferLoad(srcBuf, new VarRef("idx", UINT))),
                        new VarDecl("outColor", VEC4, new Binary(BinaryOp.ADD, new VarRef("loaded", VEC4), biasRef)),
                        new StorageBufferStore(dstBuf, new VarRef("idx", UINT), new VarRef("outColor", VEC4)),
                        new WorkgroupBarrier(),
                        new StorageTextureStore(dstTex, new Swizzle(tidRef, "xy"), new VarRef("outColor", VEC4))
                ),
                new WorkgroupSize(4, 4, 1)
        );

        return ShaderModule.builder("MetalComputeSmoke")
                .uniform(params)
                .storageBuffer(srcBuf)
                .storageBuffer(dstBuf)
                .storageTexture(dstTex)
                .function(main)
                .build();
    }

    /// Verifies {@link MetalProgrammableMappings#resolveComputeSlots} matches {@link MSLEmitter} output
    /// for a multi-resource compute kernel and handles edge cases such as zero uniforms and out-of-order bindings.
    @Test void computeSlotLayoutMatchesMSLEmitter() {
        var module = buildComputeModule();
        String msl = MSLEmitter.emit(module, "cs_fill");
        assertTrue(msl.contains("constant Params& params [[buffer(0)]]"), msl);
        assertTrue(msl.contains("const device float4* srcBuf [[buffer(2)]]"), msl);
        assertTrue(msl.contains("device float4* dstBuf [[buffer(3)]]"), msl);
        assertTrue(msl.contains("texture2d<float, access::write> dstTex [[texture(0)]]"), msl);

        int c = GPUShaderStage.COMPUTE.mask();
        var group0 = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("cs-bg", List.of(
                new GPUBindGroupLayoutEntry(0, c, GPUBindingType.UNIFORM_BUFFER, "params"),
                new GPUBindGroupLayoutEntry(1, c, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "srcBuf"),
                new GPUBindGroupLayoutEntry(2, c, GPUBindingType.STORAGE_BUFFER, "dstBuf"),
                new GPUBindGroupLayoutEntry(3, c, GPUBindingType.STORAGE_TEXTURE, "dstTex")
        )));

        var layout = MetalProgrammableMappings.resolveComputeSlots(List.of(group0));
        assertEquals(3, layout.bufferCount());
        assertEquals(1, layout.textureCount());
        assertEquals(0, layout.samplerCount());

        var params = Objects.requireNonNull(layout.find(0, 0));
        assertEquals(SlotKind.BUFFER, params.kind());
        assertEquals(0, params.metalIndex());
        assertEquals(-1, params.dynamicOffsetIndex());

        var src = Objects.requireNonNull(layout.find(0, 1));
        assertEquals(SlotKind.BUFFER, src.kind());
        assertEquals(2, src.metalIndex());

        var dst = Objects.requireNonNull(layout.find(0, 2));
        assertEquals(SlotKind.BUFFER, dst.kind());
        assertEquals(3, dst.metalIndex());

        var tex = Objects.requireNonNull(layout.find(0, 3));
        assertEquals(SlotKind.TEXTURE, tex.kind());
        assertEquals(0, tex.metalIndex());

        // Zero uniforms: storage buffers still start at buffer(2) matching MSLEmitter.
        var noUniforms = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("no-ubo", List.of(
                new GPUBindGroupLayoutEntry(0, c, GPUBindingType.STORAGE_BUFFER, "out0"),
                new GPUBindGroupLayoutEntry(1, c, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "in0")
        )));
        var noUboLayout = MetalProgrammableMappings.resolveComputeSlots(List.of(noUniforms));
        assertEquals(2, noUboLayout.bufferCount());
        assertEquals(2, Objects.requireNonNull(noUboLayout.find(0, 0)).metalIndex());
        assertEquals(3, Objects.requireNonNull(noUboLayout.find(0, 1)).metalIndex());

        // Out-of-order textures and multi-group uniforms/storage buffers.
        var g0 = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("g0", List.of(
                new GPUBindGroupLayoutEntry(0, c, GPUBindingType.STORAGE_TEXTURE, "uimg"),
                new GPUBindGroupLayoutEntry(1, c, GPUBindingType.STORAGE_BUFFER, "sb"),
                new GPUBindGroupLayoutEntry(2, c, GPUBindingType.DYNAMIC_UNIFORM_BUFFER, "u0")
        )));
        var g1 = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("g1", List.of(
                new GPUBindGroupLayoutEntry(0, c, GPUBindingType.UNIFORM_BUFFER, "u1"),
                new GPUBindGroupLayoutEntry(1, c, GPUBindingType.SAMPLED_TEXTURE, "tex"),
                new GPUBindGroupLayoutEntry(2, c, GPUBindingType.SAMPLER, "smp")
        )));
        var multi = MetalProgrammableMappings.resolveComputeSlots(List.of(g0, g1));
        assertEquals(3, multi.bufferCount());
        assertEquals(2, multi.textureCount());
        assertEquals(1, multi.samplerCount());
        assertEquals(0, Objects.requireNonNull(multi.find(0, 2)).metalIndex());
        assertEquals(0, Objects.requireNonNull(multi.find(0, 2)).dynamicOffsetIndex());
        assertEquals(2, Objects.requireNonNull(multi.find(1, 0)).metalIndex());
        assertEquals(3, Objects.requireNonNull(multi.find(0, 1)).metalIndex());
        assertEquals(0, Objects.requireNonNull(multi.find(1, 1)).metalIndex());
        assertEquals(1, Objects.requireNonNull(multi.find(0, 0)).metalIndex());
        assertEquals(0, Objects.requireNonNull(multi.find(1, 2)).metalIndex());

        // Overflow past Metal compute buffer slot 30 must fail fast.
        var overflowEntries = new ArrayList<GPUBindGroupLayoutEntry>(31);
        for (int i = 0; i < 31; i++) {
            overflowEntries.add(new GPUBindGroupLayoutEntry(i, c, GPUBindingType.UNIFORM_BUFFER, "u" + i));
        }
        var overflow = new StubBindGroupLayout(new GPUBindGroupLayoutDescriptor("overflow", overflowEntries));
        assertThrows(IllegalArgumentException.class,
                () -> MetalProgrammableMappings.resolveComputeSlots(List.of(overflow)));
    }

    /// Verifies {@code MTLTextureUsage} and {@code MTLBarrierScope} bit mappings without linking Metal.
    @Test void textureUsageAndBarrierMappings() {
        assertEquals(1L, MetalProgrammableMappings.textureUsage(GPUTextureUsage.SAMPLED.mask()));
        assertEquals(2L, MetalProgrammableMappings.textureUsage(GPUTextureUsage.STORAGE.mask()));
        assertEquals(4L, MetalProgrammableMappings.textureUsage(GPUTextureUsage.RENDER_TARGET.mask()));
        assertEquals(4L, MetalProgrammableMappings.textureUsage(GPUTextureUsage.DEPTH_ATTACHMENT.mask()));
        assertEquals(3L, MetalProgrammableMappings.textureUsage(
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.STORAGE.mask()));
        assertEquals(7L, MetalProgrammableMappings.textureUsage(
                GPUTextureUsage.SAMPLED.mask() | GPUTextureUsage.STORAGE.mask()
                        | GPUTextureUsage.RENDER_TARGET.mask()));

        for (var scope : GPUBarrierScope.values()) {
            assertEquals(MetalProgrammableMappings.BARRIER_SCOPE_BUFFERS
                            | MetalProgrammableMappings.BARRIER_SCOPE_TEXTURES,
                    MetalProgrammableMappings.barrierScope(scope));
        }
    }

    /// Verifies 3D {@code MTLSize} packing and native-image metadata for {@code dispatchThreadgroups}.
    @Test void sizePackingAndMetadata() {
        try (var arena = Arena.ofConfined()) {
            assertArrayEquals(new long[]{8, 4, 2}, MetalStructs.size(arena, 8, 4, 2).toArray(ValueLayout.JAVA_LONG));
            assertArrayEquals(new long[]{5, 9, 1}, MetalStructs.size(arena, 5, 9).toArray(ValueLayout.JAVA_LONG));
        }
        String json = MetalObjc.metadata();
        assertTrue(json.contains(
                "[\"void*\", \"void*\", \"struct(long long, long long, long long)\", "
                        + "\"struct(long long, long long, long long)\"]"),
                "Missing vOO dispatchThreadgroups signature");
    }

    /// Live macOS test: dispatches a real {@code oruto-shader} compute kernel and verifies storage buffer
    /// and storage texture readback.
    @Test void liveComputeDispatchAndReadback() {
        Assumptions.assumeTrue(new MetalGPUBackendProvider().isAvailable());
        try (var device = MetalGPUBackend.createDefault()) {
            assertTrue(device.capabilities().supportsCompute());
            var prog = Objects.requireNonNull(device.queryCapability(GPUProgrammableDevice.class));
            var readback = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));

            var module = buildComputeModule();
            byte[] mslBytes = MSLEmitter.emit(module, "cs_fill").getBytes(StandardCharsets.UTF_8);
            var cs = new GPUShaderProgram("cs-fill", "metal-compute-smoke", GPUShaderStage.COMPUTE,
                    "cs_fill", Map.of(GPUShaderFormat.MSL_2_1, mslBytes));

            int c = GPUShaderStage.COMPUTE.mask();
            var layoutDesc = new GPUBindGroupLayoutDescriptor("cs-bg", List.of(
                    new GPUBindGroupLayoutEntry(0, c, GPUBindingType.UNIFORM_BUFFER, "params"),
                    new GPUBindGroupLayoutEntry(1, c, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "srcBuf"),
                    new GPUBindGroupLayoutEntry(2, c, GPUBindingType.STORAGE_BUFFER, "dstBuf"),
                    new GPUBindGroupLayoutEntry(3, c, GPUBindingType.STORAGE_TEXTURE, "dstTex")
            ));

            final int width = 8;
            final int height = 8;
            final int pixelCount = width * height;
            final int bufferBytes = pixelCount * 16;

            try (var paramsBuf = device.createBuffer(new GPUBufferDescriptor(
                         32, GPUBufferUsage.UNIFORM.mask(), true, "params"));
                 var srcBuf = device.createBuffer(new GPUBufferDescriptor(
                         bufferBytes, GPUBufferUsage.STORAGE_READ.mask(), true, "src"));
                 var dstBuf = device.createBuffer(new GPUBufferDescriptor(
                         bufferBytes, GPUBufferUsage.STORAGE.mask(), true, "dst"));
                 var dstTex = device.createTexture(new GPUTextureDescriptor(
                         width, height, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.SAMPLED.mask()
                                 | GPUTextureUsage.COPY_SRC.mask(), "dstTex"));
                 var layout = prog.createBindGroupLayout(layoutDesc);
                 var group = prog.createBindGroup(new GPUBindGroupDescriptor("cs-group", layout, List.of(
                         new GPUBindGroupEntry.BufferBinding(0, paramsBuf, 0, 32),
                         new GPUBindGroupEntry.BufferBinding(1, srcBuf, 0, bufferBytes),
                         new GPUBindGroupEntry.BufferBinding(2, dstBuf, 0, bufferBytes),
                         new GPUBindGroupEntry.TextureBinding(3, dstTex))));
                 var pipeline = prog.createComputePipeline(new GPUComputePipelineDescriptor(
                         "cs-fill-pipe", cs, List.of(layout), 4, 4, 1));
                 var arena = Arena.ofConfined()) {

                var uData = arena.allocate(32);
                uData.set(ValueLayout.JAVA_INT, 0, width);
                uData.set(ValueLayout.JAVA_INT, 4, height);
                uData.set(ValueLayout.JAVA_FLOAT, 16, 0.25f);
                uData.set(ValueLayout.JAVA_FLOAT, 20, 0.0f);
                uData.set(ValueLayout.JAVA_FLOAT, 24, 0.5f);
                uData.set(ValueLayout.JAVA_FLOAT, 28, 0.0f);
                paramsBuf.upload(uData, 0, 0, 32);

                float[] src = new float[pixelCount * 4];
                for (int i = 0; i < pixelCount; i++) {
                    src[i * 4] = 0.25f;
                    src[i * 4 + 1] = 0.5f;
                    src[i * 4 + 2] = 0.25f;
                    src[i * 4 + 3] = 1.0f;
                }
                srcBuf.upload(MemorySegment.ofArray(src), 0, 0, bufferBytes);

                try (var encoder = device.beginFrame()) {
                    var penc = Objects.requireNonNull(encoder.queryCapability(GPUProgrammableEncoder.class));
                    penc.beginComputePass("fill-compute");
                    penc.setComputePipeline(pipeline);
                    penc.setComputeBindGroup(0, group);
                    penc.dispatchWorkgroups(width / 4, height / 4, 1);
                    penc.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS);
                    penc.endComputePass();
                    device.submit(encoder);
                }

                // Read back storage texture: expected RGBA = (0.5, 0.5, 0.75, 1.0) -> (128, 128, 191, 255).
                var pixels = arena.allocate((long) width * height * 4);
                readback.readback(dstTex, pixels, width * 4);
                assertEquals(128, pixels.get(ValueLayout.JAVA_BYTE, 0) & 0xFF, 2);
                assertEquals(128, pixels.get(ValueLayout.JAVA_BYTE, 1) & 0xFF, 2);
                assertEquals(191, pixels.get(ValueLayout.JAVA_BYTE, 2) & 0xFF, 2);
                assertEquals(255, pixels.get(ValueLayout.JAVA_BYTE, 3) & 0xFF, 2);

                // Read back writable storage buffer.
                var written = ((MetalBuffer) dstBuf).snapshot();
                var writtenSeg = MemorySegment.ofArray(written);
                assertEquals(0.5f, writtenSeg.get(ValueLayout.JAVA_FLOAT, 0), 1e-4f);
                assertEquals(0.5f, writtenSeg.get(ValueLayout.JAVA_FLOAT, 4), 1e-4f);
                assertEquals(0.75f, writtenSeg.get(ValueLayout.JAVA_FLOAT, 8), 1e-4f);
                assertEquals(1.0f, writtenSeg.get(ValueLayout.JAVA_FLOAT, 12), 1e-4f);
            }
        }
    }
}
