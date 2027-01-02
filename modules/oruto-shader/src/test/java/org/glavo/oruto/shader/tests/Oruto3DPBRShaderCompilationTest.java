package org.glavo.oruto.shader.tests;

import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.glavo.oruto.shader.bundle.ResourceKind;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderBundleCodec;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.emit.GLSLEmitter;
import org.glavo.oruto.shader.emit.GLSLProfile;
import org.glavo.oruto.shader.emit.SPIRVVerifier;
import org.glavo.oruto.shader.ir.Expr;
import org.glavo.oruto.shader.ir.SamplerBinding;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderValidator;
import org.glavo.oruto.shader.ir.StageOutput;
import org.glavo.oruto.shader.ir.Stmt;
import org.glavo.oruto.shader.ir.TextureBinding;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies Slice 218 PBR, shadow-depth, and octahedral IBL compute shaders across all targets
/// plus depth-texture and comparison-sampler IR lowering and validation.
@NotNullByDefault
final class Oruto3DPBRShaderCompilationTest {
    /// Verifies legacy 6 entries remain intact alongside the new PBR and IBL bundles.
    @Test void legacyBundleUnchanged() {
        var legacy = Oruto3DShaders.compileBundle();
        assertEquals(6, legacy.entries().size());
        assertEquals(List.of(
                Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT,
                Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT,
                Oruto3DShaders.VS_LIT_INSTANCED, Oruto3DShaders.VS_UNLIT_INSTANCED),
                List.copyOf(legacy.entries().keySet()));
    }

    /// Verifies all 6 PBR/shadow/inspection graphics entries compile and verify cleanly across all 7 targets.
    @Test void compilesPBRAndShadowAllSevenTargets() {
        var module = Oruto3DShaders.pbrModule();
        ShaderValidator.validate(module);
        assertEquals(2, module.uniforms().size());
        assertEquals(Oruto3DShaders.PBR_SCENE_UNIFORM_SIZE_BYTES, module.uniforms().get(0).sizeBytes());
        assertEquals(Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES, module.uniforms().get(1).sizeBytes());
        assertEquals(480, Oruto3DShaders.PBR_SCENE_UNIFORM_SIZE_BYTES);
        assertEquals(192, Oruto3DShaders.PBR_DRAW_UNIFORM_SIZE_BYTES);

        var bundle = Oruto3DShaders.compilePBRBundle();
        var entries = List.of(
                Oruto3DShaders.VS_PBR,
                Oruto3DShaders.VS_PBR_INSTANCED,
                Oruto3DShaders.VS_SHADOW_DEPTH,
                Oruto3DShaders.VS_SHADOW_DEPTH_INSTANCED,
                Oruto3DShaders.FS_PBR,
                Oruto3DShaders.FS_NORMALS);
        assertEquals(entries.size(), bundle.entries().size());
        assertTrue(bundle.entries().keySet().containsAll(entries));

        // Reflection exposes DEPTH_IMAGE and COMPARISON_SAMPLER without altering existing ordinals.
        var fsRefl = bundle.entries().get(Oruto3DShaders.FS_PBR);
        assertNotNull(fsRefl);
        assertTrue(fsRefl.bindings().stream().anyMatch(
                b -> b.name().equals("shadowDepthTex") && b.kind() == ResourceKind.DEPTH_IMAGE));
        assertTrue(fsRefl.bindings().stream().anyMatch(
                b -> b.name().equals("shadowSampler") && b.kind() == ResourceKind.COMPARISON_SAMPLER));
        assertEquals(0, ResourceKind.UNIFORM_BUFFER.ordinal());
        assertEquals(6, ResourceKind.DEPTH_IMAGE.ordinal());
        assertEquals(7, ResourceKind.COMPARISON_SAMPLER.ordinal());

        // Vertex input counts: 5 per-vertex attributes, plus 5 per-instance on instanced variants.
        assertEquals(5, bundle.entries().get(Oruto3DShaders.VS_PBR).vertexInputs().size());
        assertEquals(10, bundle.entries().get(Oruto3DShaders.VS_PBR_INSTANCED).vertexInputs().size());
        assertEquals(5, bundle.entries().get(Oruto3DShaders.VS_SHADOW_DEPTH).vertexInputs().size());
        assertEquals(10, bundle.entries().get(Oruto3DShaders.VS_SHADOW_DEPTH_INSTANCED).vertexInputs().size());

        // Shared text targets.
        String hlsl = new String(bundle.payload(Oruto3DShaders.FS_PBR, ShaderTarget.HLSL_SM_5_0),
                StandardCharsets.UTF_8);
        assertTrue(hlsl.contains("Texture2D<float> shadowDepthTex : register(t1);"), hlsl);
        assertTrue(hlsl.contains("SamplerComparisonState shadowSampler : register(s1);"), hlsl);
        assertTrue(hlsl.contains("shadowDepthTex.SampleCmpLevelZero(shadowSampler,"), hlsl);

        String msl = new String(bundle.payload(Oruto3DShaders.FS_PBR, ShaderTarget.MSL_2_1),
                StandardCharsets.UTF_8);
        assertTrue(msl.contains("depth2d<float> shadowDepthTex [[texture(1)]]"), msl);
        assertTrue(msl.contains("shadowDepthTex.sample_compare(shadowSampler,"), msl);
        assertTrue(msl.contains("level(0))"), msl);

        String wgsl = new String(bundle.payload(Oruto3DShaders.FS_PBR, ShaderTarget.WGSL),
                StandardCharsets.UTF_8);
        assertTrue(wgsl.contains("var shadowDepthTex: texture_depth_2d;"), wgsl);
        assertTrue(wgsl.contains("var shadowSampler: sampler_comparison;"), wgsl);
        assertTrue(wgsl.contains("textureSampleCompareLevel(shadowDepthTex, shadowSampler,"), wgsl);

        for (String entry : entries) {
            ShaderStage stage = entry.startsWith("vs_") ? ShaderStage.VERTEX : ShaderStage.FRAGMENT;
            byte[] spirv = bundle.payload(entry, ShaderTarget.SPIRV_1_3);
            byte[] dxbc = bundle.payload(entry, ShaderTarget.DXBC_5_0);
            SPIRVVerifier.verifyEntry(spirv, entry, stage);
            DXBCVerifier.verifyEntry(dxbc, stage);

            String glsl = new String(bundle.payload(entry, ShaderTarget.GLSL_330), StandardCharsets.UTF_8);
            String essl = new String(bundle.payload(entry, ShaderTarget.ESSL_3_0), StandardCharsets.UTF_8);
            assertTrue(glsl.startsWith("#version 330 core\n"));
            assertTrue(essl.startsWith("#version 300 es\n"));
            if (stage == ShaderStage.VERTEX) {
                assertTrue(glsl.contains("_pos.z * 2.0 - _pos.w"));
                assertTrue(essl.contains("_pos.z * 2.0 - _pos.w"));
            } else if (entry.equals(Oruto3DShaders.FS_PBR)) {
                assertTrue(glsl.contains("uniform sampler2DShadow shadowDepthTex;"));
                assertTrue(glsl.contains("texture(shadowDepthTex, vec3("));
                assertTrue(essl.contains("uniform sampler2DShadow shadowDepthTex;"));
                assertTrue(essl.contains("texture(shadowDepthTex, vec3("));
                assertTrue(containsSpirvDepthImage(spirv), "Expected OpTypeImage with depth=1");
                assertTrue(containsSpirvOpcode(spirv, 90), "Expected OpImageSampleDrefExplicitLod (90)");
                assertTrue(containsDxbcComparisonSampler(dxbc), "Expected dcl_sampler mode_comparison");
                assertTrue(containsDxbcOpcode(dxbc, 71), "Expected sample_c_lz (71)");
            }
        }

        // OSHD codec round-trip.
        byte[] encoded = ShaderBundleCodec.encode(bundle);
        var decoded = ShaderBundleCodec.decode(MemorySegment.ofArray(encoded));
        assertEquals(bundle.entries(), decoded.entries());
        assertArrayEquals(bundle.sourceDigestSha256(), decoded.sourceDigestSha256());
        for (String entry : entries) {
            assertArrayEquals(bundle.payload(entry, ShaderTarget.SPIRV_1_3),
                    decoded.payload(entry, ShaderTarget.SPIRV_1_3));
            assertArrayEquals(bundle.payload(entry, ShaderTarget.DXBC_5_0),
                    decoded.payload(entry, ShaderTarget.DXBC_5_0));
        }
    }

    /// Verifies CS_IBL_PREFILTER compiles cleanly across all 6 compute targets and round-trips through OSHD.
    @Test void compilesIBLPrefilterAllSixComputeTargets() {
        var module = Oruto3DShaders.iblComputeModule();
        ShaderValidator.validate(module);
        assertEquals(Oruto3DShaders.IBL_PREFILTER_UNIFORM_SIZE_BYTES, module.uniforms().getFirst().sizeBytes());
        assertEquals(96, Oruto3DShaders.IBL_PREFILTER_UNIFORM_SIZE_BYTES);

        var bundle = Oruto3DShaders.compileIBLComputeBundle();
        assertEquals(1, bundle.entries().size());
        var entry = bundle.entries().get(Oruto3DShaders.CS_IBL_PREFILTER);
        assertNotNull(entry);
        assertEquals(ShaderStage.COMPUTE, entry.stage());

        byte[] spirv = bundle.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.SPIRV_1_3);
        byte[] dxbc = bundle.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.DXBC_5_0);
        SPIRVVerifier.verifyEntry(spirv, Oruto3DShaders.CS_IBL_PREFILTER, ShaderStage.COMPUTE);
        DXBCVerifier.verifyEntry(dxbc, ShaderStage.COMPUTE);

        String hlsl = new String(bundle.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.HLSL_SM_5_0),
                StandardCharsets.UTF_8);
        assertTrue(hlsl.contains("[numthreads(8, 8, 1)]"));
        assertTrue(hlsl.contains("RWTexture2D<float4> iblAtlasOut : register(u0);"));

        String msl = new String(bundle.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.MSL_2_1),
                StandardCharsets.UTF_8);
        assertTrue(msl.contains("kernel void cs_mesh3d_ibl_prefilter("));
        assertTrue(msl.contains("texture2d<float, access::write>"));

        String wgsl = new String(bundle.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.WGSL),
                StandardCharsets.UTF_8);
        assertTrue(wgsl.contains("@compute @workgroup_size(8, 8, 1)"));
        assertTrue(wgsl.contains("texture_storage_2d<rgba8unorm, write>"));

        String glsl = new String(bundle.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.GLSL_430),
                StandardCharsets.UTF_8);
        assertTrue(glsl.contains("#version 430 core"));
        assertTrue(glsl.contains("layout(local_size_x = 8, local_size_y = 8, local_size_z = 1) in;"));
        assertTrue(glsl.contains("imageStore("));

        assertThrows(IllegalArgumentException.class,
                () -> GLSLEmitter.emit(module, Oruto3DShaders.CS_IBL_PREFILTER, GLSLProfile.GLSL_330));

        // OSHD codec round-trip.
        byte[] encoded = ShaderBundleCodec.encode(bundle);
        var decoded = ShaderBundleCodec.decode(MemorySegment.ofArray(encoded));
        assertEquals(bundle.entries(), decoded.entries());
        assertArrayEquals(bundle.sourceDigestSha256(), decoded.sourceDigestSha256());
        assertArrayEquals(spirv, decoded.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.SPIRV_1_3));
        assertArrayEquals(dxbc, decoded.payload(Oruto3DShaders.CS_IBL_PREFILTER, ShaderTarget.DXBC_5_0));
    }

    /// Verifies static validation rejects invalid depth-texture and comparison-sampler combinations.
    @Test void rejectsInvalidDepthAndComparisonSamplerIR() {
        var colorTex = new TextureBinding("colorTex", 0, 0, 0, FLOAT);
        var depthTex = new TextureBinding("depthTex", 0, 1, 1, FLOAT, true);
        var intDepthTex = new TextureBinding("intDepthTex", 0, 2, 2, INT, true);
        var regularSmp = new SamplerBinding("regularSmp", 0, 3, 0);
        var cmpSmp = new SamplerBinding("cmpSmp", 0, 4, 1, true);
        var out = new StageOutput("color", VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        var uv = new Expr.Construct(VEC2, List.of(new Expr.FloatLit(0.5f)));
        var refZ = new Expr.FloatLit(0.5f);

        // Non-FLOAT depth texture rejected.
        assertThrows(IllegalArgumentException.class,
                () -> ShaderModule.builder("bad").texture(intDepthTex).build());

        // TexSampleCompare with non-depth texture rejected.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("bad")
                .texture(colorTex).sampler(cmpSmp)
                .function(frag("fs", out, new Expr.TexSampleCompare(colorTex, cmpSmp, uv, refZ)))
                .build());

        // TexSampleCompare with regular sampler rejected.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("bad")
                .texture(depthTex).sampler(regularSmp)
                .function(frag("fs", out, new Expr.TexSampleCompare(depthTex, regularSmp, uv, refZ)))
                .build());

        // TexSampleLod with depth texture rejected.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("bad")
                .texture(depthTex).sampler(regularSmp)
                .function(frag("fs", out, new Expr.TexSampleLod(depthTex, regularSmp, uv, refZ)))
                .build());

        // TexSampleCompare with wrong refDepth type rejected.
        assertThrows(IllegalArgumentException.class, () -> ShaderModule.builder("bad")
                .texture(depthTex).sampler(cmpSmp)
                .function(frag("fs", out, new Expr.TexSampleCompare(depthTex, cmpSmp, uv, uv)))
                .build());
    }

    /// Helper creating a single-expression fragment shader writing a scalar or vec4 output.
    private static ShaderFunction frag(String name, StageOutput out, Expr sample) {
        Expr val = sample.type() == FLOAT
                ? new Expr.Construct(VEC4, List.of(sample))
                : sample;
        return new ShaderFunction(name, ShaderStage.FRAGMENT, List.of(), null,
                List.of(), List.of(out), List.of(new Stmt.StageOutputWrite(out, val)));
    }

    /// Scans a SPIR-V word stream for an opcode.
    private static boolean containsSpirvOpcode(byte[] spirv, int opcode) {
        var ints = ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int pos = 5;
        while (pos < ints.limit()) {
            int word = ints.get(pos);
            if ((word & 0xffff) == opcode) return true;
            pos += word >>> 16;
        }
        return false;
    }

    /// Scans a SPIR-V word stream for {@code OpTypeImage} with {@code Depth = 1}.
    private static boolean containsSpirvDepthImage(byte[] spirv) {
        var ints = ByteBuffer.wrap(spirv).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int pos = 5;
        while (pos < ints.limit()) {
            int word = ints.get(pos);
            int op = word & 0xffff;
            int len = word >>> 16;
            if (op == 25 && len == 9 && ints.get(pos + 4) == 1) return true;
            pos += len;
        }
        return false;
    }

    /// Scans a DXBC container SHEX chunk for a specific SM 5.0 opcode.
    private static boolean containsDxbcOpcode(byte[] dxbc, int opcode) {
        var buf = ByteBuffer.wrap(dxbc).order(ByteOrder.LITTLE_ENDIAN);
        int chunks = buf.getInt(28);
        for (int c = 0; c < chunks; c++) {
            int off = buf.getInt(32 + c * 4);
            if (buf.getInt(off) != 0x58454853) continue; // SHEX
            int words = buf.getInt(off + 4) / 4;
            int i = 2;
            while (i < words) {
                int token = buf.getInt(off + 8 + i * 4);
                if ((token & 0x7ff) == opcode) return true;
                i += (token >>> 24) & 0x7f;
            }
        }
        return false;
    }

    /// Scans a DXBC container SHEX chunk for {@code dcl_sampler} with {@code mode_comparison} (0x800).
    private static boolean containsDxbcComparisonSampler(byte[] dxbc) {
        var buf = ByteBuffer.wrap(dxbc).order(ByteOrder.LITTLE_ENDIAN);
        int chunks = buf.getInt(28);
        for (int c = 0; c < chunks; c++) {
            int off = buf.getInt(32 + c * 4);
            if (buf.getInt(off) != 0x58454853) continue; // SHEX
            int words = buf.getInt(off + 4) / 4;
            int i = 2;
            while (i < words) {
                int token = buf.getInt(off + 8 + i * 4);
                if ((token & 0x7ff) == 90 && (token & 0x0800) != 0) return true;
                i += (token >>> 24) & 0x7f;
            }
        }
        return false;
    }
}
