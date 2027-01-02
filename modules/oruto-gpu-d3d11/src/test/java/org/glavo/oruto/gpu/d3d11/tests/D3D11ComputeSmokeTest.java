package org.glavo.oruto.gpu.d3d11.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.shader.emit.DXBCEmitter;
import org.glavo.oruto.shader.ir.BinaryOp;
import org.glavo.oruto.shader.ir.Expr.Binary;
import org.glavo.oruto.shader.ir.Expr.Construct;
import org.glavo.oruto.shader.ir.Expr.FloatLit;
import org.glavo.oruto.shader.ir.Expr.StageInputRef;
import org.glavo.oruto.shader.ir.Expr.StorageBufferLoad;
import org.glavo.oruto.shader.ir.Expr.Swizzle;
import org.glavo.oruto.shader.ir.Expr.UniformFieldRef;
import org.glavo.oruto.shader.ir.Expr.VarRef;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.StageInput;
import org.glavo.oruto.shader.ir.Stmt.StorageBufferStore;
import org.glavo.oruto.shader.ir.Stmt.StorageTextureStore;
import org.glavo.oruto.shader.ir.Stmt.VarDecl;
import org.glavo.oruto.shader.ir.Stmt.WorkgroupBarrier;
import org.glavo.oruto.shader.ir.StorageBufferBinding;
import org.glavo.oruto.shader.ir.StorageTextureBinding;
import org.glavo.oruto.shader.ir.UniformBlock;
import org.glavo.oruto.shader.ir.UniformField;
import org.glavo.oruto.shader.ir.WorkgroupSize;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.FLOAT;
import static org.glavo.oruto.shader.ir.ShaderType.UINT;
import static org.glavo.oruto.shader.ir.ShaderType.UVEC2;
import static org.glavo.oruto.shader.ir.ShaderType.UVEC3;
import static org.glavo.oruto.shader.ir.ShaderType.VEC4;
import static org.junit.jupiter.api.Assertions.*;

/// Live Direct3D 11 smoke tests for Slice 215 Wave 2C compute pipelines, compute passes,
/// structured buffer UAVs/SRVs (including non-default stride mirroring), storage texture UAVs,
/// and memory barriers.
@NotNullByDefault
final class D3D11ComputeSmokeTest {
    /// Compiles a two-pass chained compute workload from {@code oruto-shader} IR to {@code DXBC_5_0}:
    /// Pass 1 reads {@code srcBuf}, scales by a uniform factor, writes {@code midBuf} (UAV) and
    /// {@code stage1Tex} (UAV) with a {@link WorkgroupBarrier}. Pass 2 reads {@code midBuf} back as a
    /// read-only storage buffer after {@link GPUBarrierScope#COMPUTE_TO_COMPUTE}, adds a uniform bias,
    /// writes {@code finalTex}, and verifies exact RGBA8 pixel readback after
    /// {@link GPUBarrierScope#COMPUTE_TO_GRAPHICS}.
    @Test void chainedComputeBuffersStorageTextureAndBarriers() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int width = 8;
        final int height = 8;
        final int pixelCount = width * height;
        final long vec4BufBytes = pixelCount * 16L;

        // Pass 1 shader: midBuf[idx] = srcBuf[idx] * scale; barrier; stage1Tex[xy] = midBuf[idx]
        var params1 = new UniformBlock("Params1", 0, 0, 0, List.of(
                new UniformField("dims", UVEC2),
                new UniformField("pad", UVEC2),
                new UniformField("scale", VEC4)));
        var srcBufBinding = new StorageBufferBinding("srcBuf", 0, 1, 0, VEC4, false);
        var midBufBinding = new StorageBufferBinding("midBuf", 0, 2, 0, VEC4, true);
        var stage1TexBinding = new StorageTextureBinding("stage1Tex", 0, 3, 1, FLOAT);
        var tid1 = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var idx1 = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL,
                        new Swizzle(new StageInputRef(tid1), "y"),
                        new Swizzle(new UniformFieldRef(params1, params1.fields().get(0)), "x")),
                new Swizzle(new StageInputRef(tid1), "x"));
        var csStage1Fn = new ShaderFunction(
                "cs_stage1", ShaderStage.COMPUTE, List.of(), null, List.of(tid1), List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx1),
                        new VarDecl("loaded", VEC4, new StorageBufferLoad(srcBufBinding, new VarRef("idx", UINT))),
                        new VarDecl("scaled", VEC4, new Binary(BinaryOp.MUL,
                                new VarRef("loaded", VEC4),
                                new UniformFieldRef(params1, params1.fields().get(2)))),
                        new StorageBufferStore(midBufBinding, new VarRef("idx", UINT), new VarRef("scaled", VEC4)),
                        new WorkgroupBarrier(),
                        new StorageTextureStore(stage1TexBinding,
                                new Swizzle(new StageInputRef(tid1), "xy"),
                                new VarRef("scaled", VEC4))),
                new WorkgroupSize(4, 4, 1));
        var module1 = ShaderModule.builder("ComputeStage1")
                .uniform(params1)
                .storageBuffer(srcBufBinding)
                .storageBuffer(midBufBinding)
                .storageTexture(stage1TexBinding)
                .function(csStage1Fn)
                .build();

        // Pass 2 shader: finalTex[xy] = midBuf[idx] + bias (reads Pass 1's writable UAV buffer as RO SRV t0)
        var params2 = new UniformBlock("Params2", 0, 0, 0, List.of(
                new UniformField("dims", UVEC2),
                new UniformField("pad", UVEC2),
                new UniformField("bias", VEC4)));
        var readMidBinding = new StorageBufferBinding("readMid", 0, 1, 0, VEC4, false);
        var finalTexBinding = new StorageTextureBinding("finalTex", 0, 2, 0, FLOAT);
        var tid2 = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var idx2 = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL,
                        new Swizzle(new StageInputRef(tid2), "y"),
                        new Swizzle(new UniformFieldRef(params2, params2.fields().get(0)), "x")),
                new Swizzle(new StageInputRef(tid2), "x"));
        var csStage2Fn = new ShaderFunction(
                "cs_stage2", ShaderStage.COMPUTE, List.of(), null, List.of(tid2), List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx2),
                        new VarDecl("midVal", VEC4, new StorageBufferLoad(readMidBinding, new VarRef("idx", UINT))),
                        new VarDecl("outColor", VEC4, new Binary(BinaryOp.ADD,
                                new VarRef("midVal", VEC4),
                                new UniformFieldRef(params2, params2.fields().get(2)))),
                        new StorageTextureStore(finalTexBinding,
                                new Swizzle(new StageInputRef(tid2), "xy"),
                                new VarRef("outColor", VEC4))),
                new WorkgroupSize(4, 4, 1));
        var module2 = ShaderModule.builder("ComputeStage2")
                .uniform(params2)
                .storageBuffer(readMidBinding)
                .storageTexture(finalTexBinding)
                .function(csStage2Fn)
                .build();

        var prog1 = new GPUShaderProgram("cs_stage1", "d3d11_test_cs_stage1_v1", GPUShaderStage.COMPUTE, "cs_stage1",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(module1, "cs_stage1")));
        var prog2 = new GPUShaderProgram("cs_stage2", "d3d11_test_cs_stage2_v1", GPUShaderStage.COMPUTE, "cs_stage2",
                Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(module2, "cs_stage2")));

        try (var device = D3D11GPUBackend.createWarp();
             var arena = Arena.ofConfined()) {
            assertTrue(device.capabilities().supportsCompute());
            var prog = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(prog);
            assertNotNull(readback);

            try (var ubo1 = device.createBuffer(new GPUBufferDescriptor(32L, GPUBufferUsage.UNIFORM.mask(), true, "ubo1"));
                 var ubo2 = device.createBuffer(new GPUBufferDescriptor(32L, GPUBufferUsage.UNIFORM.mask(), true, "ubo2"));
                 var srcBuf = device.createBuffer(new GPUBufferDescriptor(
                         vec4BufBytes, GPUBufferUsage.STORAGE_READ.mask(), true, "srcBuf"));
                 var midBuf = device.createBuffer(new GPUBufferDescriptor(
                         vec4BufBytes, GPUBufferUsage.STORAGE.mask() | GPUBufferUsage.STORAGE_READ.mask(), true, "midBuf"));
                 var stage1Tex = device.createTexture(new GPUTextureDescriptor(
                         width, height, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.COPY_SRC.mask(), "stage1Tex"));
                 var finalTex = device.createTexture(new GPUTextureDescriptor(
                         width, height, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.COPY_SRC.mask(), "finalTex"));
                 var layout1 = prog.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("cs1", List.of(
                         new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.UNIFORM_BUFFER, "params"),
                         new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE_BIT, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "src"),
                         new GPUBindGroupLayoutEntry(2, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_BUFFER, "mid"),
                         new GPUBindGroupLayoutEntry(3, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_TEXTURE, "tex1"))));
                 var layout2 = prog.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("cs2", List.of(
                         new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.UNIFORM_BUFFER, "params"),
                         new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE_BIT, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "mid"),
                         new GPUBindGroupLayoutEntry(2, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_TEXTURE, "tex2"))));
                 var bg1 = prog.createBindGroup(new GPUBindGroupDescriptor("bg1", layout1, List.of(
                         new GPUBindGroupEntry.BufferBinding(0, ubo1, 0, 32L),
                         new GPUBindGroupEntry.BufferBinding(1, srcBuf, 0, vec4BufBytes),
                         new GPUBindGroupEntry.BufferBinding(2, midBuf, 0, vec4BufBytes),
                         new GPUBindGroupEntry.TextureBinding(3, stage1Tex))));
                 var bg2 = prog.createBindGroup(new GPUBindGroupDescriptor("bg2", layout2, List.of(
                         new GPUBindGroupEntry.BufferBinding(0, ubo2, 0, 32L),
                         new GPUBindGroupEntry.BufferBinding(1, midBuf, 0, vec4BufBytes),
                         new GPUBindGroupEntry.TextureBinding(2, finalTex))));
                 var pipe1 = prog.createComputePipeline(new GPUComputePipelineDescriptor(
                         "stage1", prog1, List.of(layout1), 4, 4, 1));
                 var pipe2 = prog.createComputePipeline(new GPUComputePipelineDescriptor(
                         "stage2", prog2, List.of(layout2), 4, 4, 1))) {

                // Upload uniforms: pass 1 scales by (0.5, 1.0, 0.5, 1.0); pass 2 adds (0.25, 0.1, 0.2, 0.0).
                var u1 = arena.allocate(32, 4);
                u1.set(ValueLayout.JAVA_INT, 0, width);
                u1.set(ValueLayout.JAVA_INT, 4, height);
                u1.set(ValueLayout.JAVA_FLOAT, 16, 0.5f);
                u1.set(ValueLayout.JAVA_FLOAT, 20, 1.0f);
                u1.set(ValueLayout.JAVA_FLOAT, 24, 0.5f);
                u1.set(ValueLayout.JAVA_FLOAT, 28, 1.0f);
                ubo1.upload(u1, 0, 0, 32L);

                var u2 = arena.allocate(32, 4);
                u2.set(ValueLayout.JAVA_INT, 0, width);
                u2.set(ValueLayout.JAVA_INT, 4, height);
                u2.set(ValueLayout.JAVA_FLOAT, 16, 0.25f);
                u2.set(ValueLayout.JAVA_FLOAT, 20, 0.1f);
                u2.set(ValueLayout.JAVA_FLOAT, 24, 0.2f);
                u2.set(ValueLayout.JAVA_FLOAT, 28, 0.0f);
                ubo2.upload(u2, 0, 0, 32L);

                // Upload deterministic per-pixel input colors.
                var srcData = arena.allocate(vec4BufBytes, 16);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        long off = ((long) y * width + x) * 16L;
                        float r = x / (float) (width - 1);
                        float g = y / (float) (height - 1);
                        float b = ((x + y) % 8) / 7.0f;
                        srcData.set(ValueLayout.JAVA_FLOAT, off, r);
                        srcData.set(ValueLayout.JAVA_FLOAT, off + 4, g);
                        srcData.set(ValueLayout.JAVA_FLOAT, off + 8, b);
                        srcData.set(ValueLayout.JAVA_FLOAT, off + 12, 1.0f);
                    }
                }
                srcBuf.upload(srcData, 0, 0, vec4BufBytes);

                try (var enc = device.beginFrame()) {
                    var pe = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(pe);
                    assertThrows(IllegalStateException.class, () -> pe.dispatchWorkgroups(1, 1, 1));

                    pe.beginComputePass("stage1");
                    pe.setComputePipeline(pipe1);
                    pe.setComputeBindGroup(0, bg1);
                    pe.dispatchWorkgroups(width / 4, height / 4, 1);
                    pe.endComputePass();

                    pe.memoryBarrier(GPUBarrierScope.COMPUTE_TO_COMPUTE);

                    pe.beginComputePass("stage2");
                    pe.setComputePipeline(pipe2);
                    pe.setComputeBindGroup(0, bg2);
                    pe.dispatchWorkgroups(width / 4, height / 4, 1);
                    pe.endComputePass();

                    pe.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS);
                    device.submit(enc);
                }

                // Verify Pass 1 storage texture output.
                var pixels1 = arena.allocate((long) pixelCount * 4L, 4);
                readback.readback(stage1Tex, pixels1, width * 4);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        float r = (x / (float) (width - 1)) * 0.5f;
                        float g = (y / (float) (height - 1)) * 1.0f;
                        float b = (((x + y) % 8) / 7.0f) * 0.5f;
                        assertPixelNear(pixels1, width, x, y, r, g, b, 1.0f, "stage1");
                    }
                }

                // Verify Pass 2 storage texture output (proves midBuf UAV writes survived into SRV read).
                var pixels2 = arena.allocate((long) pixelCount * 4L, 4);
                readback.readback(finalTex, pixels2, width * 4);
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        float r = (x / (float) (width - 1)) * 0.5f + 0.25f;
                        float g = Math.min(1.0f, (y / (float) (height - 1)) * 1.0f + 0.1f);
                        float b = (((x + y) % 8) / 7.0f) * 0.5f + 0.2f;
                        assertPixelNear(pixels2, width, x, y, r, g, b, 1.0f, "stage2");
                    }
                }
            }
        }
    }

    /// Exercises a 4-byte {@code FLOAT} structured buffer on a 64-byte allocation (where the default
    /// primary buffer stride is 16 bytes), verifying DXBC {@code SHEX} stride extraction and automatic
    /// structured mirror synchronization.
    @Test void nonDefaultStructuredStrideMirror() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        final int count = 16;
        final long byteSize = count * 4L; // 64 bytes (multiple of 16 -> primaryStride defaults to 16)

        var inScalars = new StorageBufferBinding("inScalars", 0, 0, 0, ShaderType.FLOAT, false);
        var outScalars = new StorageBufferBinding("outScalars", 0, 1, 0, ShaderType.FLOAT, true);
        var readOut = new StorageBufferBinding("readOut", 0, 0, 0, ShaderType.FLOAT, false);
        var outTex = new StorageTextureBinding("outTex", 0, 1, 0, FLOAT);
        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);

        var csWrite = new ShaderFunction(
                "cs_stride4_write", ShaderStage.COMPUTE, List.of(), null, List.of(tid), List.of(),
                List.of(
                        new VarDecl("i", UINT, new Swizzle(new StageInputRef(tid), "x")),
                        new VarDecl("v", FLOAT, new StorageBufferLoad(inScalars, new VarRef("i", UINT))),
                        new StorageBufferStore(outScalars, new VarRef("i", UINT),
                                new Binary(BinaryOp.MUL, new VarRef("v", FLOAT), new FloatLit(0.5f)))),
                new WorkgroupSize(4, 1, 1));
        var csRead = new ShaderFunction(
                "cs_stride4_read", ShaderStage.COMPUTE, List.of(), null, List.of(tid), List.of(),
                List.of(
                        new VarDecl("i", UINT, new Swizzle(new StageInputRef(tid), "x")),
                        new VarDecl("v", FLOAT, new StorageBufferLoad(readOut, new VarRef("i", UINT))),
                        new StorageTextureStore(outTex,
                                new Swizzle(new StageInputRef(tid), "xy"),
                                new Construct(VEC4, List.of(
                                        new VarRef("v", FLOAT),
                                        new VarRef("v", FLOAT),
                                        new VarRef("v", FLOAT),
                                        new FloatLit(1.0f))))),
                new WorkgroupSize(4, 1, 1));

        var modWrite = ShaderModule.builder("Stride4Write")
                .storageBuffer(inScalars)
                .storageBuffer(outScalars)
                .function(csWrite)
                .build();
        var modRead = ShaderModule.builder("Stride4Read")
                .storageBuffer(readOut)
                .storageTexture(outTex)
                .function(csRead)
                .build();

        var pWrite = new GPUShaderProgram("cs_stride4_write", "d3d11_stride4_w_v1", GPUShaderStage.COMPUTE,
                "cs_stride4_write", Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(modWrite, "cs_stride4_write")));
        var pRead = new GPUShaderProgram("cs_stride4_read", "d3d11_stride4_r_v1", GPUShaderStage.COMPUTE,
                "cs_stride4_read", Map.of(GPUShaderFormat.DXBC_5_0, DXBCEmitter.emit(modRead, "cs_stride4_read")));

        try (var device = D3D11GPUBackend.createWarp();
             var arena = Arena.ofConfined()) {
            var prog = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(prog);
            assertNotNull(readback);

            try (var inBuf = device.createBuffer(new GPUBufferDescriptor(
                         byteSize, GPUBufferUsage.STORAGE_READ.mask(), true, "in4"));
                 var outBuf = device.createBuffer(new GPUBufferDescriptor(
                         byteSize, GPUBufferUsage.STORAGE.mask() | GPUBufferUsage.STORAGE_READ.mask(), true, "out4"));
                 var tex = device.createTexture(new GPUTextureDescriptor(
                         count, 1, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.COPY_SRC.mask(), "tex4"));
                 var lWrite = prog.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("lw", List.of(
                         new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "in"),
                         new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_BUFFER, "out"))));
                 var lRead = prog.createBindGroupLayout(new GPUBindGroupLayoutDescriptor("lr", List.of(
                         new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE_BIT, GPUBindingType.READ_ONLY_STORAGE_BUFFER, "in"),
                         new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE_BIT, GPUBindingType.STORAGE_TEXTURE, "tex"))));
                 var bgWrite = prog.createBindGroup(new GPUBindGroupDescriptor("bgw", lWrite, List.of(
                         new GPUBindGroupEntry.BufferBinding(0, inBuf, 0, byteSize),
                         new GPUBindGroupEntry.BufferBinding(1, outBuf, 0, byteSize))));
                 var bgRead = prog.createBindGroup(new GPUBindGroupDescriptor("bgr", lRead, List.of(
                         new GPUBindGroupEntry.BufferBinding(0, outBuf, 0, byteSize),
                         new GPUBindGroupEntry.TextureBinding(1, tex))));
                 var pipeWrite = prog.createComputePipeline(new GPUComputePipelineDescriptor(
                         "pw", pWrite, List.of(lWrite), 4, 1, 1));
                 var pipeRead = prog.createComputePipeline(new GPUComputePipelineDescriptor(
                         "pr", pRead, List.of(lRead), 4, 1, 1))) {

                var data = arena.allocate(byteSize, 4);
                for (int i = 0; i < count; i++) {
                    data.set(ValueLayout.JAVA_FLOAT, i * 4L, i / (float) (count - 1));
                }
                inBuf.upload(data, 0, 0, byteSize);

                try (var enc = device.beginFrame()) {
                    var pe = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(pe);
                    pe.beginComputePass("write4");
                    pe.setComputePipeline(pipeWrite);
                    pe.setComputeBindGroup(0, bgWrite);
                    pe.dispatchWorkgroups(count / 4, 1, 1);
                    pe.endComputePass();

                    pe.memoryBarrier(GPUBarrierScope.COMPUTE_TO_COMPUTE);

                    pe.beginComputePass("read4");
                    pe.setComputePipeline(pipeRead);
                    pe.setComputeBindGroup(0, bgRead);
                    pe.dispatchWorkgroups(count / 4, 1, 1);
                    pe.endComputePass();
                    device.submit(enc);
                }

                var pixels = arena.allocate(count * 4L, 4);
                readback.readback(tex, pixels, count * 4);
                var sb = new StringBuilder();
                for (int i = 0; i < count; i++) {
                    sb.append(Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, i * 4L))).append(',');
                }
                for (int i = 0; i < count; i++) {
                    float expected = (i / (float) (count - 1)) * 0.5f;
                    assertPixelNear(pixels, count, i, 0, expected, expected, expected, 1.0f, "stride4 [" + sb + "]");
                }
            }
        }
    }

    /// Asserts that RGBA8 pixel {@code (x, y)} matches the expected linear UNORM channels within +/-1 LSB.
    private static void assertPixelNear(
            MemorySegment pixels, int width, int x, int y,
            float er, float eg, float eb, float ea, String label
    ) {
        long off = ((long) y * width + x) * 4L;
        int r = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off));
        int g = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 1));
        int b = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 2));
        int a = Byte.toUnsignedInt(pixels.get(ValueLayout.JAVA_BYTE, off + 3));
        int xr = Math.round(er * 255.0f);
        int xg = Math.round(eg * 255.0f);
        int xb = Math.round(eb * 255.0f);
        int xa = Math.round(ea * 255.0f);
        assertTrue(Math.abs(r - xr) <= 1 && Math.abs(g - xg) <= 1
                        && Math.abs(b - xb) <= 1 && Math.abs(a - xa) <= 1,
                label + " pixel (" + x + "," + y + ") expected RGBA("
                        + xr + "," + xg + "," + xb + "," + xa + ") got RGBA("
                        + r + "," + g + "," + b + "," + a + ")");
    }
}
