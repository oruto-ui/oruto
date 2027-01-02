package org.glavo.oruto.gpu.gl.tests;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import org.glavo.oruto.shader.emit.GLSLEmitter;
import org.glavo.oruto.shader.emit.GLSLProfile;
import org.glavo.oruto.shader.ir.BinaryOp;
import org.glavo.oruto.shader.ir.Expr.Binary;
import org.glavo.oruto.shader.ir.Expr.Construct;
import org.glavo.oruto.shader.ir.Expr.FloatLit;
import org.glavo.oruto.shader.ir.Expr.StorageBufferLoad;
import org.glavo.oruto.shader.ir.Expr.StageInputRef;
import org.glavo.oruto.shader.ir.Expr.Swizzle;
import org.glavo.oruto.shader.ir.Expr.UniformFieldRef;
import org.glavo.oruto.shader.ir.Expr.VarRef;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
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
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.GPUBackendProvider;
import org.glavo.oruto.spi.gpu.GPUBarrierScope;
import org.glavo.oruto.spi.gpu.GPUBindGroupDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupEntry;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutDescriptor;
import org.glavo.oruto.spi.gpu.GPUBindGroupLayoutEntry;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUBufferUsage;
import org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor;
import org.glavo.oruto.spi.gpu.GPUProgrammableDevice;
import org.glavo.oruto.spi.gpu.GPUProgrammableEncoder;
import org.glavo.oruto.spi.gpu.GPUReadbackCapability;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.glavo.oruto.spi.gpu.GPUShaderProgram;
import org.glavo.oruto.spi.gpu.GPUShaderStage;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.gpu.GPUTextureUsage;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.FLOAT;
import static org.glavo.oruto.shader.ir.ShaderType.UINT;
import static org.glavo.oruto.shader.ir.ShaderType.UVEC2;
import static org.glavo.oruto.shader.ir.ShaderType.UVEC3;
import static org.glavo.oruto.shader.ir.ShaderType.VEC4;
import static org.junit.jupiter.api.Assertions.*;

/// Live OpenGL 4.3+ compute shader smoke tests and graceful fallback tests when compute is unavailable.
@NotNullByDefault
final class GLComputeSmokeTest {
    /// Width of the test dispatch grid in texels.
    private static final int GRID_WIDTH = 8;
    /// Height of the test dispatch grid in texels.
    private static final int GRID_HEIGHT = 8;
    /// Compute workgroup X dimension.
    private static final int WG_X = 4;
    /// Compute workgroup Y dimension.
    private static final int WG_Y = 4;
    /// System property used to force `supportsCompute() == false` for fallback verification.
    private static final String DISABLE_COMPUTE_PROP = "oruto.gl.disableCompute";

    /// Looks up the OpenGL backend provider and skips when unavailable on the host.
    private static GPUBackend openGLBackend() {
        var provider = ServiceLoader.load(GPUBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .filter(p -> p.id().equals("opengl"))
                .findFirst().orElseThrow();
        Assumptions.assumeTrue(provider.isAvailable());
        return provider.create();
    }

    /// Builds Pass 1 compute shader IR with UBO, RO SSBO, RW SSBO, storage texture, and `WorkgroupBarrier`.
    private static ShaderModule buildPass1Module() {
        var params = new UniformBlock("Params", 0, 0, 0, List.of(
                new UniformField("dims", UVEC2),
                new UniformField("pad", UVEC2),
                new UniformField("scale", VEC4)));
        var srcBuf = new StorageBufferBinding("srcBuf", 0, 1, 0, VEC4, false);
        var dstBuf = new StorageBufferBinding("dstBuf", 0, 2, 0, VEC4, true);
        var dstTex = new StorageTextureBinding("dstTex", 0, 3, 1, FLOAT);

        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var dimsRef = new UniformFieldRef(params, params.fields().get(0));
        var scaleRef = new UniformFieldRef(params, params.fields().get(2));
        var tidRef = new StageInputRef(tid);

        var idx = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL, new Swizzle(tidRef, "y"), new Swizzle(dimsRef, "x")),
                new Swizzle(tidRef, "x"));

        var main = new ShaderFunction(
                "cs_pass1",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid),
                List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx),
                        new VarDecl("loaded", VEC4, new StorageBufferLoad(srcBuf, new VarRef("idx", UINT))),
                        new VarDecl("scaled", VEC4, new Binary(BinaryOp.MUL, new VarRef("loaded", VEC4), scaleRef)),
                        new StorageBufferStore(dstBuf, new VarRef("idx", UINT), new VarRef("scaled", VEC4)),
                        new WorkgroupBarrier(),
                        new StorageTextureStore(dstTex, new Swizzle(tidRef, "xy"), new VarRef("scaled", VEC4))),
                new WorkgroupSize(WG_X, WG_Y, 1));

        return ShaderModule.builder("GLComputePass1")
                .uniform(params)
                .storageBuffer(srcBuf)
                .storageBuffer(dstBuf)
                .storageTexture(dstTex)
                .function(main)
                .build();
    }

    /// Builds Pass 2 compute shader IR reading Pass 1's writable SSBO and storing into a second storage texture.
    private static ShaderModule buildPass2Module() {
        var params = new UniformBlock("Params2", 0, 0, 0, List.of(
                new UniformField("dims", UVEC2),
                new UniformField("pad", UVEC2)));
        var inBuf = new StorageBufferBinding("inBuf", 0, 1, 0, VEC4, false);
        var outTex = new StorageTextureBinding("outTex", 0, 2, 0, FLOAT);

        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var dimsRef = new UniformFieldRef(params, params.fields().get(0));
        var tidRef = new StageInputRef(tid);

        var idx = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL, new Swizzle(tidRef, "y"), new Swizzle(dimsRef, "x")),
                new Swizzle(tidRef, "x"));

        // Transform channel values slightly so Pass 2 output cannot accidentally match stale data.
        var swapped = new Construct(VEC4, List.of(
                new Swizzle(new VarRef("val", VEC4), "b"),
                new Swizzle(new VarRef("val", VEC4), "g"),
                new Swizzle(new VarRef("val", VEC4), "r"),
                new FloatLit(1.0f)));

        var main = new ShaderFunction(
                "cs_pass2",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid),
                List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx),
                        new VarDecl("val", VEC4, new StorageBufferLoad(inBuf, new VarRef("idx", UINT))),
                        new StorageTextureStore(outTex, new Swizzle(tidRef, "xy"), swapped)),
                new WorkgroupSize(WG_X, WG_Y, 1));

        return ShaderModule.builder("GLComputePass2")
                .uniform(params)
                .storageBuffer(inBuf)
                .storageTexture(outTex)
                .function(main)
                .build();
    }

    /// Wraps emitted GLSL 430 source into a compute {@link GPUShaderProgram}.
    private static GPUShaderProgram glsl430Program(String label, String source) {
        return new GPUShaderProgram(
                label,
                label + "-v1",
                GPUShaderStage.COMPUTE,
                "main",
                Map.of(GPUShaderFormat.GLSL_430, source.getBytes(StandardCharsets.UTF_8)));
    }

    /// Deterministic CPU reference matching Pass 1 for fallback verification.
    private static byte[] cpuFallbackPass1(float[] input, float[] scale) {
        byte[] pixels = new byte[GRID_WIDTH * GRID_HEIGHT * 4];
        for (int i = 0; i < GRID_WIDTH * GRID_HEIGHT; i++) {
            for (int c = 0; c < 4; c++) {
                float v = Math.clamp(input[i * 4 + c] * scale[c], 0f, 1f);
                pixels[i * 4 + c] = (byte) Math.round(v * 255f);
            }
        }
        return pixels;
    }

    /// Executes two chained compute dispatches when OpenGL 4.3+ compute is available and verifies exact readbacks.
    @Test void dispatchesOrutoShaderComputeAndVerifiesSSBOAndImageReadback() {
        try (var device = openGLBackend().createDevice();
             var arena = Arena.ofConfined()) {
            var caps = device.capabilities();
            Assumptions.assumeTrue(caps.supportsCompute(),
                    "Skipping live compute dispatch: adapter does not report OpenGL 4.3+ compute support");
            assertTrue(caps.supportsStorageBuffers());

            var progDev = device.queryCapability(GPUProgrammableDevice.class);
            var readback = device.queryCapability(GPUReadbackCapability.class);
            assertNotNull(progDev);
            assertNotNull(readback);

            String cs1Source = GLSLEmitter.emit(buildPass1Module(), "cs_pass1", GLSLProfile.GLSL_430);
            String cs2Source = GLSLEmitter.emit(buildPass2Module(), "cs_pass2", GLSLProfile.GLSL_430);
            var cs1 = glsl430Program("gl_cs_pass1", cs1Source);
            var cs2 = glsl430Program("gl_cs_pass2", cs2Source);

            int texelCount = GRID_WIDTH * GRID_HEIGHT;
            long ssboBytes = (long) texelCount * 16L;
            int ubo1Bytes = 32;
            int ubo2Bytes = 16;

            float[] inputData = new float[texelCount * 4];
            float[] scale = {0.5f, 1.0f, 1.0f, 1.0f};
            for (int y = 0; y < GRID_HEIGHT; y++) {
                for (int x = 0; x < GRID_WIDTH; x++) {
                    int base = (y * GRID_WIDTH + x) * 4;
                    // Use exact multiples of 1/255 (or 2/255 for scaled R) so GPU/CPU byte outputs match exactly.
                    inputData[base] = (x * 32) / 255.0f;
                    inputData[base + 1] = (y * 32) / 255.0f;
                    inputData[base + 2] = ((x + y) * 16) / 255.0f;
                    inputData[base + 3] = 1.0f;
                }
            }
            byte[] expectedPass1 = cpuFallbackPass1(inputData, scale);

            try (var ubo1 = device.createBuffer(new GPUBufferDescriptor(
                    ubo1Bytes, GPUBufferUsage.UNIFORM.mask(), true, "cs-ubo-1"));
                 var ubo2 = device.createBuffer(new GPUBufferDescriptor(
                         ubo2Bytes, GPUBufferUsage.UNIFORM.mask(), true, "cs-ubo-2"));
                 var srcBuf = device.createBuffer(new GPUBufferDescriptor(
                         ssboBytes, GPUBufferUsage.STORAGE_READ.mask(), true, "cs-src-ssbo"));
                 var dstBuf = device.createBuffer(new GPUBufferDescriptor(
                         ssboBytes, GPUBufferUsage.STORAGE.mask() | GPUBufferUsage.STORAGE_READ.mask(),
                         false, "cs-dst-ssbo"));
                 var dstTex1 = device.createTexture(new GPUTextureDescriptor(
                         GRID_WIDTH, GRID_HEIGHT, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.SAMPLED.mask()
                                 | GPUTextureUsage.COPY_SRC.mask(),
                         "cs-dst-tex-1"));
                 var dstTex2 = device.createTexture(new GPUTextureDescriptor(
                         GRID_WIDTH, GRID_HEIGHT, GPUTextureFormat.RGBA8_UNORM,
                         GPUTextureUsage.STORAGE.mask() | GPUTextureUsage.SAMPLED.mask()
                                 | GPUTextureUsage.COPY_SRC.mask(),
                         "cs-dst-tex-2"));
                 var layout1 = progDev.createBindGroupLayout(new GPUBindGroupLayoutDescriptor(
                         "cs-layout-1",
                         List.of(
                                 new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.UNIFORM_BUFFER, "Params"),
                                 new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.READ_ONLY_STORAGE_BUFFER, "srcBuf"),
                                 new GPUBindGroupLayoutEntry(2, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.STORAGE_BUFFER, "dstBuf"),
                                 new GPUBindGroupLayoutEntry(3, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.STORAGE_TEXTURE, "dstTex"))));
                 var layout2 = progDev.createBindGroupLayout(new GPUBindGroupLayoutDescriptor(
                         "cs-layout-2",
                         List.of(
                                 new GPUBindGroupLayoutEntry(0, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.UNIFORM_BUFFER, "Params2"),
                                 new GPUBindGroupLayoutEntry(1, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.READ_ONLY_STORAGE_BUFFER, "inBuf"),
                                 new GPUBindGroupLayoutEntry(2, GPUShaderStage.COMPUTE.mask(),
                                         GPUBindingType.STORAGE_TEXTURE, "outTex"))));
                 var pipe1 = progDev.createComputePipeline(new GPUComputePipelineDescriptor(
                         "gl-cs-pipe-1", cs1, List.of(layout1), WG_X, WG_Y, 1));
                 var pipe2 = progDev.createComputePipeline(new GPUComputePipelineDescriptor(
                         "gl-cs-pipe-2", cs2, List.of(layout2), WG_X, WG_Y, 1));
                 var group1 = progDev.createBindGroup(new GPUBindGroupDescriptor(
                         "cs-group-1", layout1,
                         List.of(
                                 new GPUBindGroupEntry.BufferBinding(0, ubo1, 0, ubo1Bytes),
                                 new GPUBindGroupEntry.BufferBinding(1, srcBuf, 0, ssboBytes),
                                 new GPUBindGroupEntry.BufferBinding(2, dstBuf, 0, ssboBytes),
                                 new GPUBindGroupEntry.TextureBinding(3, dstTex1))));
                 var group2 = progDev.createBindGroup(new GPUBindGroupDescriptor(
                         "cs-group-2", layout2,
                         List.of(
                                 new GPUBindGroupEntry.BufferBinding(0, ubo2, 0, ubo2Bytes),
                                 new GPUBindGroupEntry.BufferBinding(1, dstBuf, 0, ssboBytes),
                                 new GPUBindGroupEntry.TextureBinding(2, dstTex2))))) {

                var ubo1Mem = arena.allocate(ubo1Bytes, 16);
                ubo1Mem.set(ValueLayout.JAVA_INT, 0, GRID_WIDTH);
                ubo1Mem.set(ValueLayout.JAVA_INT, 4, GRID_HEIGHT);
                for (int c = 0; c < 4; c++) {
                    ubo1Mem.set(ValueLayout.JAVA_FLOAT, 16 + c * 4L, scale[c]);
                }
                ubo1.upload(ubo1Mem, 0, 0, ubo1Bytes);

                var ubo2Mem = arena.allocate(ubo2Bytes, 16);
                ubo2Mem.set(ValueLayout.JAVA_INT, 0, GRID_WIDTH);
                ubo2Mem.set(ValueLayout.JAVA_INT, 4, GRID_HEIGHT);
                ubo2.upload(ubo2Mem, 0, 0, ubo2Bytes);

                var srcMem = arena.allocate(ssboBytes, 16);
                for (int i = 0; i < inputData.length; i++) {
                    srcMem.setAtIndex(ValueLayout.JAVA_FLOAT, i, inputData[i]);
                }
                srcBuf.upload(srcMem, 0, 0, ssboBytes);

                try (var enc = device.beginFrame()) {
                    var progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                    assertNotNull(progEnc);

                    // Pass 1: UBO + RO SSBO -> RW SSBO + storage texture.
                    progEnc.beginComputePass("pass-1");
                    progEnc.setComputePipeline(pipe1);
                    progEnc.setComputeBindGroup(0, group1);
                    progEnc.dispatchWorkgroups(0, 1, 1); // Zero-workgroup no-op check.
                    progEnc.dispatchWorkgroups(GRID_WIDTH / WG_X, GRID_HEIGHT / WG_Y, 1);
                    progEnc.endComputePass();

                    progEnc.memoryBarrier(GPUBarrierScope.COMPUTE_TO_COMPUTE);

                    // Pass 2: reads Pass 1's writable SSBO and swaps R/B into dstTex2.
                    progEnc.beginComputePass("pass-2");
                    progEnc.setComputePipeline(pipe2);
                    progEnc.setComputeBindGroup(0, group2);
                    progEnc.dispatchWorkgroups(GRID_WIDTH / WG_X, GRID_HEIGHT / WG_Y, 1);
                    progEnc.endComputePass();

                    progEnc.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS);
                    device.submit(enc);
                }

                var out1 = arena.allocate((long) texelCount * 4, 4);
                var out2 = arena.allocate((long) texelCount * 4, 4);
                readback.readback(dstTex1, out1, GRID_WIDTH * 4);
                readback.readback(dstTex2, out2, GRID_WIDTH * 4);

                for (int i = 0; i < texelCount; i++) {
                    int off = i * 4;
                    int r1 = Byte.toUnsignedInt(out1.get(ValueLayout.JAVA_BYTE, off));
                    int g1 = Byte.toUnsignedInt(out1.get(ValueLayout.JAVA_BYTE, off + 1));
                    int b1 = Byte.toUnsignedInt(out1.get(ValueLayout.JAVA_BYTE, off + 2));
                    int a1 = Byte.toUnsignedInt(out1.get(ValueLayout.JAVA_BYTE, off + 3));

                    int er1 = Byte.toUnsignedInt(expectedPass1[off]);
                    int eg1 = Byte.toUnsignedInt(expectedPass1[off + 1]);
                    int eb1 = Byte.toUnsignedInt(expectedPass1[off + 2]);
                    int ea1 = Byte.toUnsignedInt(expectedPass1[off + 3]);
                    assertTrue(Math.abs(r1 - er1) <= 1 && Math.abs(g1 - eg1) <= 1
                                    && Math.abs(b1 - eb1) <= 1 && Math.abs(a1 - ea1) <= 1,
                            "Pass 1 pixel " + i + " mismatch: expected RGBA("
                                    + er1 + "," + eg1 + "," + eb1 + "," + ea1
                                    + ") got RGBA(" + r1 + "," + g1 + "," + b1 + "," + a1 + ")");

                    int r2 = Byte.toUnsignedInt(out2.get(ValueLayout.JAVA_BYTE, off));
                    int g2 = Byte.toUnsignedInt(out2.get(ValueLayout.JAVA_BYTE, off + 1));
                    int b2 = Byte.toUnsignedInt(out2.get(ValueLayout.JAVA_BYTE, off + 2));
                    int a2 = Byte.toUnsignedInt(out2.get(ValueLayout.JAVA_BYTE, off + 3));
                    assertTrue(Math.abs(r2 - eb1) <= 1 && Math.abs(g2 - eg1) <= 1
                                    && Math.abs(b2 - er1) <= 1 && a2 == 255,
                            "Pass 2 SSBO readback pixel " + i + " mismatch: expected RGBA("
                                    + eb1 + "," + eg1 + "," + er1 + ",255) got RGBA("
                                    + r2 + "," + g2 + "," + b2 + "," + a2 + ")");
                }

                // Missing GLSL_430 payload must be rejected cleanly.
                var missingPayload = new GPUShaderProgram(
                        "missing-glsl430", "missing-v1", GPUShaderStage.COMPUTE, "main",
                        Map.of(GPUShaderFormat.WGSL, "fn main() {}".getBytes(StandardCharsets.UTF_8)));
                var badDesc = new GPUComputePipelineDescriptor("bad-cs", missingPayload, List.of());
                assertThrows(IllegalArgumentException.class, () -> progDev.createComputePipeline(badDesc));
            }
        }
    }

    /// Verifies graceful degradation and CPU fallback execution when `supportsCompute()` is false.
    @Test void gracefullyFallsBackWhenComputeDisabled() {
        @Nullable String previous = System.getProperty(DISABLE_COMPUTE_PROP);
        System.setProperty(DISABLE_COMPUTE_PROP, "true");
        try (var device = openGLBackend().createDevice()) {
            var caps = device.capabilities();
            assertFalse(caps.supportsCompute());
            assertFalse(caps.supportsStorageBuffers());

            var progDev = device.queryCapability(GPUProgrammableDevice.class);
            assertNotNull(progDev);

            var dummyProgram = glsl430Program("disabled_cs", "#version 430 core\nvoid main() {}\n");
            var desc = new GPUComputePipelineDescriptor("disabled-cs", dummyProgram, List.of(), 1, 1, 1);
            assertThrows(UnsupportedOperationException.class, () -> progDev.createComputePipeline(desc));

            try (var enc = device.beginFrame()) {
                var progEnc = enc.queryCapability(GPUProgrammableEncoder.class);
                assertNotNull(progEnc);
                assertThrows(UnsupportedOperationException.class, () -> progEnc.beginComputePass("disabled"));
                // Explicit barriers must remain safe no-ops when compute is disabled or GL < 4.3.
                assertDoesNotThrow(() -> progEnc.memoryBarrier(GPUBarrierScope.COMPUTE_TO_GRAPHICS));
                assertDoesNotThrow(() -> progEnc.memoryBarrier(GPUBarrierScope.ALL));
            }

            // Deterministic CPU fallback runs cleanly when GPU compute is unavailable.
            float[] input = new float[GRID_WIDTH * GRID_HEIGHT * 4];
            float[] scale = {0.5f, 1.0f, 1.0f, 1.0f};
            input[0] = 1.0f;
            input[1] = 0.5f;
            input[2] = 0.25f;
            input[3] = 1.0f;
            byte[] fallbackPixels = cpuFallbackPass1(input, scale);
            assertEquals(128, Byte.toUnsignedInt(fallbackPixels[0]));
            assertEquals(128, Byte.toUnsignedInt(fallbackPixels[1]));
            assertEquals(64, Byte.toUnsignedInt(fallbackPixels[2]));
            assertEquals(255, Byte.toUnsignedInt(fallbackPixels[3]));
        } finally {
            if (previous == null) {
                System.clearProperty(DISABLE_COMPUTE_PROP);
            } else {
                System.setProperty(DISABLE_COMPUTE_PROP, previous);
            }
        }
    }
}
