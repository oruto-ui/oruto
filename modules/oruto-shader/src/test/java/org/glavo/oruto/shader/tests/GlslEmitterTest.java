package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.bundle.ShaderBundleCodec;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.emit.GlslEmitter;
import org.glavo.oruto.shader.emit.GlslProfile;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Checks unified GLSL 330 Core and ESSL 300 emission and bundle round-tripping.
@NotNullByDefault
final class GlslEmitterTest {
    /// Every UI entry emits valid GLSL 330 Core and ESSL 300 with matching interfaces.
    @Test void uiEntries() {
        var bundle = OrutoUiShaders.compileBundle();
        assertEquals(20, bundle.entries().size());
        for (var entry : bundle.entries().values()) {
            String glsl = OrutoUiShaders.glsl330Source(entry.name());
            String essl = OrutoUiShaders.essl300Source(entry.name());
            assertEquals(glsl, GlslEmitter.emit(OrutoUiShaders.module(), entry.name(), GlslProfile.GLSL_330));
            assertEquals(essl, GlslEmitter.emit(OrutoUiShaders.module(), entry.name(), GlslProfile.ESSL_300));
            assertTrue(glsl.startsWith("#version 330 core\n"), entry.name());
            assertTrue(essl.startsWith("#version 300 es\n"), entry.name());
            assertTrue(essl.contains("precision highp float;\nprecision highp int;\n"), entry.name());
            assertFalse(glsl.contains("precision highp"), entry.name());
            assertFalse(glsl.contains("binding ="), entry.name());
            assertFalse(essl.contains("binding ="), entry.name());
            assertTrue(glsl.contains("void main() {"), entry.name());
            assertTrue(essl.contains("void main() {"), entry.name());
            assertTrue(glsl.contains("layout(std140) uniform FrameUniforms"), entry.name());
            assertTrue(essl.contains("layout(std140) uniform FrameUniforms"), entry.name());
            assertFalse(glsl.contains("saturate("), entry.name());
            assertFalse(essl.contains("saturate("), entry.name());
            assertFalse(glsl.contains("#extension GL_EXT_blend_func_extended"), entry.name());

            if (entry.name().equals("ps_glyph_lcd")) {
                assertTrue(essl.contains("#extension GL_EXT_blend_func_extended : require"));
                assertTrue(glsl.contains("layout(location = 0, index = 0) out vec4 fragColor0;"));
                assertTrue(glsl.contains("layout(location = 0, index = 1) out vec4 fragColor1;"));
                assertTrue(essl.contains("layout(location = 0, index = 0) out vec4 fragColor0;"));
                assertTrue(essl.contains("layout(location = 0, index = 1) out vec4 fragColor1;"));
            } else {
                assertFalse(essl.contains("#extension GL_EXT_blend_func_extended"), entry.name());
                if (entry.stage() == ShaderStage.FRAGMENT) {
                    assertTrue(glsl.contains("layout(location = 0) out vec4 fragColor;"), entry.name());
                    assertTrue(essl.contains("layout(location = 0) out vec4 fragColor;"), entry.name());
                }
            }

            if (entry.stage() == ShaderStage.VERTEX) {
                for (int i = 0; i < 4; i++) {
                    assertTrue(glsl.contains("layout(location = " + i + ") in vec4"), entry.name());
                    assertTrue(glsl.contains("flat out vec4 v_loc" + i + ";"), entry.name());
                    assertTrue(essl.contains("flat out vec4 v_loc" + i + ";"), entry.name());
                }
                assertTrue(glsl.contains("out vec2 v_loc4;"), entry.name());
                assertTrue(glsl.contains("gl_Position = vec4(_pos.x, -_pos.y, _pos.z * 2.0 - _pos.w, _pos.w);"), entry.name());
                assertTrue(essl.contains("gl_Position = vec4(_pos.x, -_pos.y, _pos.z * 2.0 - _pos.w, _pos.w);"), entry.name());
                assertTrue(glsl.contains("uint(gl_VertexID)"), entry.name());
            } else {
                for (int i = 0; i < 4; i++) {
                    assertTrue(glsl.contains("flat in vec4 v_loc" + i + ";"), entry.name());
                    assertTrue(essl.contains("flat in vec4 v_loc" + i + ";"), entry.name());
                }
                assertTrue(glsl.contains("in vec2 v_loc4;"), entry.name());
                if (List.of("ps_sdf_box", "ps_sdf_shadow", "ps_sparse_strip", "ps_optical_glass")
                        .contains(entry.name())) {
                    assertTrue(glsl.contains("gl_FragCoord"), entry.name());
                }
            }
        }
    }

    /// Bundle codec preserves both GLSL_330 and ESSL_3_0 payloads verbatim.
    @Test void bundleCodecRoundTrip() {
        var bundle = OrutoUiShaders.compileBundle();
        var decoded = ShaderBundleCodec.decode(ShaderBundleCodec.encode(bundle));
        for (var entry : bundle.entries().values()) {
            for (var target : List.of(ShaderTarget.GLSL_330, ShaderTarget.ESSL_3_0)) {
                assertArrayEquals(bundle.payload(entry.name(), target), decoded.payload(entry.name(), target));
            }
        }
    }

    /// Checks GLSL lowering regressions, scalar MSL length, and CanonicalSource blendIndex hashing.
    @Test void emitterAndDigestRegressions() {
        var bvec2 = org.glavo.oruto.shader.ir.ShaderType.vector(org.glavo.oruto.shader.ir.ShaderType.BOOL, 2);
        var tex = new org.glavo.oruto.shader.ir.TextureBinding("tex", 0, 0, 0, org.glavo.oruto.shader.ir.ShaderType.FLOAT);
        var helper = new org.glavo.oruto.shader.ir.ShaderFunction("pick", null,
                List.of(new org.glavo.oruto.shader.ir.Parameter("a", org.glavo.oruto.shader.ir.ShaderType.FLOAT),
                        new org.glavo.oruto.shader.ir.Parameter("b", org.glavo.oruto.shader.ir.ShaderType.FLOAT)),
                org.glavo.oruto.shader.ir.ShaderType.INT, List.of(), List.of(), List.of(
                        new org.glavo.oruto.shader.ir.Stmt.If(new org.glavo.oruto.shader.ir.Expr.BoolLit(true),
                                List.of(new org.glavo.oruto.shader.ir.Stmt.Discard()), List.of()),
                        new org.glavo.oruto.shader.ir.Stmt.Return(new org.glavo.oruto.shader.ir.Expr.IntLit(1))));
        var out0 = new org.glavo.oruto.shader.ir.StageOutput("c0", org.glavo.oruto.shader.ir.ShaderType.VEC4,
                null, 0, "SV_Target", 0, false, false, 0);
        var out1 = new org.glavo.oruto.shader.ir.StageOutput("c1", org.glavo.oruto.shader.ir.ShaderType.VEC4,
                null, 1, "SV_Target", 1, false, false, 0);
        var entry = new org.glavo.oruto.shader.ir.ShaderFunction("ps_mrt", ShaderStage.FRAGMENT, List.of(), null,
                List.of(), List.of(out0, out1), List.of(
                        new org.glavo.oruto.shader.ir.Stmt.VarDecl("m", org.glavo.oruto.shader.ir.ShaderType.FLOAT,
                                new org.glavo.oruto.shader.ir.Expr.Binary(org.glavo.oruto.shader.ir.BinaryOp.MOD,
                                        new org.glavo.oruto.shader.ir.Expr.FloatLit(5f),
                                        new org.glavo.oruto.shader.ir.Expr.FloatLit(2f))),
                        new org.glavo.oruto.shader.ir.Stmt.VarDecl("l", org.glavo.oruto.shader.ir.ShaderType.FLOAT,
                                new org.glavo.oruto.shader.ir.Expr.IntrinsicCall(org.glavo.oruto.shader.ir.Intrinsic.LENGTH,
                                        List.of(new org.glavo.oruto.shader.ir.Expr.VarRef("m", org.glavo.oruto.shader.ir.ShaderType.FLOAT)))),
                        new org.glavo.oruto.shader.ir.Stmt.VarDecl("nb", bvec2,
                                new org.glavo.oruto.shader.ir.Expr.Unary(org.glavo.oruto.shader.ir.UnaryOp.NOT,
                                        new org.glavo.oruto.shader.ir.Expr.Construct(bvec2, List.of(
                                                new org.glavo.oruto.shader.ir.Expr.BoolLit(true),
                                                new org.glavo.oruto.shader.ir.Expr.BoolLit(false))))),
                        new org.glavo.oruto.shader.ir.Stmt.VarDecl("sz", org.glavo.oruto.shader.ir.ShaderType.UVEC2,
                                new org.glavo.oruto.shader.ir.Expr.TexDimensions(tex)),
                        new org.glavo.oruto.shader.ir.Stmt.VarDecl("h", org.glavo.oruto.shader.ir.ShaderType.INT,
                                new org.glavo.oruto.shader.ir.Expr.Call("pick", org.glavo.oruto.shader.ir.ShaderType.INT,
                                        List.of(new org.glavo.oruto.shader.ir.Expr.VarRef("l", org.glavo.oruto.shader.ir.ShaderType.FLOAT),
                                                new org.glavo.oruto.shader.ir.Expr.FloatLit(1f)))),
                        new org.glavo.oruto.shader.ir.Stmt.StageOutputWrite(out0,
                                new org.glavo.oruto.shader.ir.Expr.Construct(org.glavo.oruto.shader.ir.ShaderType.VEC4,
                                        List.of(new org.glavo.oruto.shader.ir.Expr.FloatLit(1f)))),
                        new org.glavo.oruto.shader.ir.Stmt.StageOutputWrite(out1,
                                new org.glavo.oruto.shader.ir.Expr.Construct(org.glavo.oruto.shader.ir.ShaderType.VEC4,
                                        List.of(new org.glavo.oruto.shader.ir.Expr.FloatLit(0f)))),
                        new org.glavo.oruto.shader.ir.Stmt.Return(null)));
        var mod = new org.glavo.oruto.shader.ir.ShaderModule("RegTest", List.of(), List.of(tex), List.of(),
                List.of(helper, entry));
        String glsl = GlslEmitter.emit(mod, "ps_mrt", GlslProfile.GLSL_330);
        assertTrue(glsl.contains("uvec2(textureSize(tex, 0))"), glsl);
        assertTrue(glsl.contains("trunc("), glsl);
        assertTrue(glsl.contains("not("), glsl);
        assertTrue(glsl.contains("return 0;"), glsl);
        assertTrue(glsl.contains("layout(location = 0) out vec4 fragOut0;"), glsl);
        assertTrue(glsl.contains("layout(location = 1) out vec4 fragOut1;"), glsl);

        String msl = org.glavo.oruto.shader.emit.MslEmitter.emit(mod, "ps_mrt");
        assertTrue(msl.contains("abs(v_m)"), msl);

        var d0 = org.glavo.oruto.shader.bundle.ShaderBundle.sourceDigest(new org.glavo.oruto.shader.ir.ShaderModule("D",
                List.of(), List.of(), List.of(), List.of(new org.glavo.oruto.shader.ir.ShaderFunction("ps",
                        ShaderStage.FRAGMENT, List.of(), null, List.of(),
                        List.of(new org.glavo.oruto.shader.ir.StageOutput("c", org.glavo.oruto.shader.ir.ShaderType.VEC4,
                                org.glavo.oruto.shader.ir.ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false, 0)),
                        List.of(new org.glavo.oruto.shader.ir.Stmt.Return(null))))));
        var d1 = org.glavo.oruto.shader.bundle.ShaderBundle.sourceDigest(new org.glavo.oruto.shader.ir.ShaderModule("D",
                List.of(), List.of(), List.of(), List.of(new org.glavo.oruto.shader.ir.ShaderFunction("ps",
                        ShaderStage.FRAGMENT, List.of(), null, List.of(),
                        List.of(new org.glavo.oruto.shader.ir.StageOutput("c", org.glavo.oruto.shader.ir.ShaderType.VEC4,
                                org.glavo.oruto.shader.ir.ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false, 1)),
                        List.of(new org.glavo.oruto.shader.ir.Stmt.Return(null))))));
        assertFalse(java.util.Arrays.equals(d0, d1), "CanonicalSource digest must include output blendIndex");
    }
}
