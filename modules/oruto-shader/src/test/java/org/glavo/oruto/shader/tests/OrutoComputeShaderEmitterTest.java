package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.bundle.*;
import org.glavo.oruto.shader.emit.*;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies compute shader IR validation, bundle round-trips, and all six codegen targets.
@NotNullByDefault
final class OrutoComputeShaderEmitterTest {
    /// Builds a compute module exercising all compute built-ins, UBO, RO/RW SSBOs, storage image, and barrier.
    private static ShaderModule buildComputeModule() {
        var params = new UniformBlock("Params", 0, 0, 0, List.of(
                new UniformField("dims", UVEC2),
                new UniformField("pad", UVEC2),
                new UniformField("scale", VEC4)
        ));
        var srcBuf = new StorageBufferBinding("srcBuf", 0, 1, 0, VEC4, false);
        var dstBuf = new StorageBufferBinding("dstBuf", 0, 2, 0, VEC4, true);
        var dstTex = new StorageTextureBinding("dstTex", 0, 3, 1, FLOAT);

        var tid = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var ltid = new StageInput("ltid", UVEC3, ShaderBuiltIn.LOCAL_INVOCATION_ID, -1, "", 0, false, false);
        var gid = new StageInput("gid", UVEC3, ShaderBuiltIn.WORKGROUP_ID, -1, "", 0, false, false);
        var gidx = new StageInput("gidx", UINT, ShaderBuiltIn.LOCAL_INVOCATION_INDEX, -1, "", 0, false, false);

        var dimsRef = new UniformFieldRef(params, params.fields().get(0));
        var scaleRef = new UniformFieldRef(params, params.fields().get(2));
        var tidRef = new StageInputRef(tid);
        var ltidRef = new StageInputRef(ltid);
        var gidRef = new StageInputRef(gid);
        var gidxRef = new StageInputRef(gidx);

        var idx = new Binary(BinaryOp.ADD,
                new Binary(BinaryOp.MUL, new Swizzle(tidRef, "y"), new Swizzle(dimsRef, "x")),
                new Swizzle(tidRef, "x"));

        var main = new ShaderFunction(
                "cs_test",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid, ltid, gid, gidx),
                List.of(),
                List.of(
                        new VarDecl("idx", UINT, idx),
                        new VarDecl("loaded", VEC4, new StorageBufferLoad(srcBuf, new VarRef("idx", UINT))),
                        new VarDecl("scaled", VEC4, new Binary(BinaryOp.MUL, new VarRef("loaded", VEC4), scaleRef)),
                        new StorageBufferStore(dstBuf, new VarRef("idx", UINT), new VarRef("scaled", VEC4)),
                        new WorkgroupBarrier(),
                        new VarDecl("bias", VEC4, new Construct(VEC4, List.of(
                                new Cast(FLOAT, new Swizzle(ltidRef, "x")),
                                new Cast(FLOAT, new Swizzle(gidRef, "x")),
                                new Cast(FLOAT, gidxRef),
                                new FloatLit(1.0f)
                        ))),
                        new VarDecl("outColor", VEC4, new Binary(BinaryOp.ADD,
                                new VarRef("scaled", VEC4), new VarRef("bias", VEC4))),
                        new StorageTextureStore(dstTex, new Swizzle(tidRef, "xy"), new VarRef("outColor", VEC4))
                ),
                new WorkgroupSize(8, 8, 1)
        );

        return ShaderModule.builder("TestCompute")
                .uniform(params)
                .storageBuffer(srcBuf)
                .storageBuffer(dstBuf)
                .storageTexture(dstTex)
                .function(main)
                .build();
    }

    /// Compiles and verifies all six compute shader targets plus OSHD bundle reflection and round-trip.
    @Test void compilesAllSixComputeTargets() {
        var module = buildComputeModule();
        var bundle = ShaderBundle.compile("TestCompute", module);

        // Reflection check.
        var entry = bundle.entries().get("cs_test");
        assertNotNull(entry);
        assertEquals(ShaderStage.COMPUTE, entry.stage());
        assertEquals(32, entry.uniformSizeBytes());
        assertTrue(entry.vertexInputs().isEmpty());
        assertEquals(4, entry.bindings().size());
        assertEquals(ResourceKind.UNIFORM_BUFFER, entry.bindings().get(0).kind());
        assertEquals(ResourceKind.READ_ONLY_STORAGE_BUFFER, entry.bindings().get(1).kind());
        assertEquals(ResourceKind.STORAGE_BUFFER, entry.bindings().get(2).kind());
        assertEquals(ResourceKind.STORAGE_IMAGE, entry.bindings().get(3).kind());

        // Graphics-only GLSL targets are omitted for compute entries.
        assertThrows(IllegalArgumentException.class, () -> bundle.payload("cs_test", ShaderTarget.GLSL_330));
        assertThrows(IllegalArgumentException.class, () -> bundle.payload("cs_test", ShaderTarget.ESSL_3_0));

        // 1. SPIR-V 1.3.
        byte[] spirv = bundle.payload("cs_test", ShaderTarget.SPIRV_1_3);
        SPIRVVerifier.verifyEntry(spirv, "cs_test", ShaderStage.COMPUTE);
        assertTrue(containsSpirvOpcode(spirv, 15, 5), "Expected OpEntryPoint GLCompute (5)");
        assertTrue(containsSpirvOpcode(spirv, 16, -1), "Expected OpExecutionMode LocalSize");
        assertTrue(containsSpirvOpcode(spirv, 99, -1), "Expected OpImageWrite (99)");
        assertTrue(containsSpirvOpcode(spirv, 224, -1), "Expected OpControlBarrier (224)");
        assertTrue(containsSpirvStorageClass(spirv, 12), "Expected StorageBuffer storage class (12)");

        // 2. DXBC cs_5_0.
        byte[] dxbc = bundle.payload("cs_test", ShaderTarget.DXBC_5_0);
        DXBCVerifier.verifyEntry(dxbc, ShaderStage.COMPUTE);
        var dxbcBuf = ByteBuffer.wrap(dxbc).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(0x43425844, dxbcBuf.getInt(0));
        int shexOffset = dxbcBuf.getInt(40);
        assertEquals(0x58454853, dxbcBuf.getInt(shexOffset));
        assertEquals(0x00050050, dxbcBuf.getInt(shexOffset + 8));

        // 3. HLSL SM 5.0.
        String hlsl = new String(bundle.payload("cs_test", ShaderTarget.HLSL_SM_5_0), StandardCharsets.UTF_8);
        assertTrue(hlsl.contains("[numthreads(8, 8, 1)]"), hlsl);
        assertTrue(hlsl.contains("StructuredBuffer<float4> srcBuf : register(t0);"), hlsl);
        assertTrue(hlsl.contains("RWStructuredBuffer<float4> dstBuf : register(u0);"), hlsl);
        assertTrue(hlsl.contains("RWTexture2D<float4> dstTex : register(u1);"), hlsl);
        assertTrue(hlsl.contains("SV_DispatchThreadID"), hlsl);
        assertTrue(hlsl.contains("SV_GroupThreadID"), hlsl);
        assertTrue(hlsl.contains("SV_GroupID"), hlsl);
        assertTrue(hlsl.contains("SV_GroupIndex"), hlsl);
        assertTrue(hlsl.contains("GroupMemoryBarrierWithGroupSync();"), hlsl);

        // 4. MSL 2.1.
        String msl = new String(bundle.payload("cs_test", ShaderTarget.MSL_2_1), StandardCharsets.UTF_8);
        assertTrue(msl.contains("kernel void cs_test("), msl);
        assertTrue(msl.contains("[[thread_position_in_grid]]"), msl);
        assertTrue(msl.contains("[[thread_position_in_threadgroup]]"), msl);
        assertTrue(msl.contains("[[threadgroup_position_in_grid]]"), msl);
        assertTrue(msl.contains("[[thread_index_in_threadgroup]]"), msl);
        assertTrue(msl.contains("const device float4*"), msl);
        assertTrue(msl.contains("device float4*"), msl);
        assertTrue(msl.contains("texture2d<float, access::write>"), msl);
        assertTrue(msl.contains("threadgroup_barrier(mem_flags::mem_threadgroup);"), msl);

        // 5. WGSL.
        String wgsl = new String(bundle.payload("cs_test", ShaderTarget.WGSL), StandardCharsets.UTF_8);
        assertTrue(wgsl.contains("@compute @workgroup_size(8, 8, 1)"), wgsl);
        assertTrue(wgsl.contains("@builtin(global_invocation_id)"), wgsl);
        assertTrue(wgsl.contains("@builtin(local_invocation_id)"), wgsl);
        assertTrue(wgsl.contains("@builtin(workgroup_id)"), wgsl);
        assertTrue(wgsl.contains("@builtin(local_invocation_index)"), wgsl);
        assertTrue(wgsl.contains("var<storage, read> srcBuf: array<vec4<f32>>;"), wgsl);
        assertTrue(wgsl.contains("var<storage, read_write> dstBuf: array<vec4<f32>>;"), wgsl);
        assertTrue(wgsl.contains("texture_storage_2d<rgba8unorm, write>"), wgsl);
        assertTrue(wgsl.contains("textureStore("), wgsl);
        assertTrue(wgsl.contains("workgroupBarrier();"), wgsl);

        // 6. GLSL 430.
        String glsl = new String(bundle.payload("cs_test", ShaderTarget.GLSL_430), StandardCharsets.UTF_8);
        assertTrue(glsl.contains("#version 430 core"), glsl);
        assertTrue(glsl.contains("layout(local_size_x = 8, local_size_y = 8, local_size_z = 1) in;"), glsl);
        assertTrue(glsl.contains("gl_GlobalInvocationID"), glsl);
        assertTrue(glsl.contains("gl_LocalInvocationID"), glsl);
        assertTrue(glsl.contains("gl_WorkGroupID"), glsl);
        assertTrue(glsl.contains("gl_LocalInvocationIndex"), glsl);
        assertTrue(glsl.contains("layout(std430, binding = 1) readonly buffer"), glsl);
        assertTrue(glsl.contains("layout(std430, binding = 2) buffer"), glsl);
        assertTrue(glsl.contains("layout(rgba8, binding = 3) writeonly uniform image2D dstTex;"), glsl);
        assertTrue(glsl.contains("imageStore("), glsl);
        assertTrue(glsl.contains("barrier();"), glsl);

        // Bundle codec round-trip preserves all compute metadata and payloads.
        byte[] encoded = ShaderBundleCodec.encode(bundle);
        var decoded = ShaderBundleCodec.decode(MemorySegment.ofArray(encoded));
        assertEquals(bundle.entries(), decoded.entries());
        assertArrayEquals(bundle.sourceDigestSha256(), decoded.sourceDigestSha256());
        assertArrayEquals(spirv, decoded.payload("cs_test", ShaderTarget.SPIRV_1_3));
        assertArrayEquals(dxbc, decoded.payload("cs_test", ShaderTarget.DXBC_5_0));
        assertArrayEquals(bundle.payload("cs_test", ShaderTarget.GLSL_430),
                decoded.payload("cs_test", ShaderTarget.GLSL_430));
    }

    /// Verifies static IR validation rejects malformed compute shaders and cross-stage misuse.
    @Test void rejectsInvalidComputeIR() {
        var ro = new StorageBufferBinding("ro", 0, 0, 0, VEC4, false);
        var rw = new StorageBufferBinding("rw", 0, 1, 0, VEC4, true);

        // Invalid workgroup size.
        assertThrows(IllegalArgumentException.class, () -> new WorkgroupSize(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new WorkgroupSize(1, -1, 1));

        // Missing workgroupSize on compute entry.
        var missingWg = new ShaderFunction("cs_bad", ShaderStage.COMPUTE, List.of(), null,
                List.of(), List.of(), List.of(), null);
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m").function(missingWg).build());

        // Write to read-only storage buffer.
        var roWrite = new ShaderFunction("cs_ro", ShaderStage.COMPUTE, List.of(), null,
                List.of(), List.of(),
                List.of(new StorageBufferStore(ro, new UintLit(0), new Construct(VEC4, List.of(new FloatLit(0))))),
                new WorkgroupSize(1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m")
                .storageBuffer(ro).function(roWrite).build());

        // Discard in compute shader.
        var discard = new ShaderFunction("cs_discard", ShaderStage.COMPUTE, List.of(), null,
                List.of(), List.of(), List.of(new Discard()), new WorkgroupSize(1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m").function(discard).build());

        // Compute built-in in fragment shader.
        var computeInFrag = new StageInput("tid", UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID, -1, "", 0, false, false);
        var badFrag = new ShaderFunction("fs_bad", ShaderStage.FRAGMENT, List.of(), null,
                List.of(computeInFrag), List.of(), List.of());
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m").function(badFrag).build());

        // WorkgroupBarrier in fragment shader.
        var barrierFrag = new ShaderFunction("fs_barrier", ShaderStage.FRAGMENT, List.of(), null,
                List.of(), List.of(), List.of(new WorkgroupBarrier()));
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m").function(barrierFrag).build());

        // Stage output in compute shader.
        var fragOut = new StageOutput("color", VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var outCompute = new ShaderFunction("cs_out", ShaderStage.COMPUTE, List.of(), null,
                List.of(), List.of(fragOut), List.of(), new WorkgroupSize(1, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m").function(outCompute).build());

        // Register collision between writable storage buffer (u0) and storage texture (u0).
        var texAtU0 = new StorageTextureBinding("img", 0, 2, 0, FLOAT);
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("m")
                .storageBuffer(rw).storageTexture(texAtU0).build());

        // GLSL 330 rejects compute shaders.
        var module = buildComputeModule();
        assertThrows(IllegalArgumentException.class, () -> GLSLEmitter.emit(module, "cs_test", GLSLProfile.GLSL_330));
    }

    /// Scans a SPIR-V word stream for an opcode (and optional first operand value when >= 0).
    private static boolean containsSpirvOpcode(byte[] spirv, int opcode, int firstOperand) {
        var ints = ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int pos = 5;
        while (pos < ints.limit()) {
            int word = ints.get(pos);
            int op = word & 0xffff;
            int len = word >>> 16;
            if (op == opcode && (firstOperand < 0 || (len >= 2 && ints.get(pos + 1) == firstOperand))) {
                return true;
            }
            pos += len;
        }
        return false;
    }

    /// Scans a SPIR-V word stream for an OpVariable using the given storage class.
    private static boolean containsSpirvStorageClass(byte[] spirv, int storageClass) {
        var ints = ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int pos = 5;
        while (pos < ints.limit()) {
            int word = ints.get(pos);
            int op = word & 0xffff;
            int len = word >>> 16;
            if (op == 59 && len == 4 && ints.get(pos + 3) == storageClass) {
                return true;
            }
            pos += len;
        }
        return false;
    }
}
