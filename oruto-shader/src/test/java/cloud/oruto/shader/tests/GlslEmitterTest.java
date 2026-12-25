package cloud.oruto.shader.tests;

import cloud.oruto.shader.bundle.ShaderBundleCodec;
import cloud.oruto.shader.bundle.ShaderTarget;
import cloud.oruto.shader.emit.GlslEmitter;
import cloud.oruto.shader.emit.GlslProfile;
import cloud.oruto.shader.ir.ShaderStage;
import cloud.oruto.shader.ui.OrutoUiShaders;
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
}
