package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.emit.SpirvVerifier;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderValidator;
import org.glavo.oruto.shader.ui.Oruto3dShaders;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Validates single-source 3D shader IR and verifies compilation across all 6 backend targets.
@NotNullByDefault
final class Oruto3dShadersTest {
    /// Verifies IR validation, uniform block layout, and all 6 emitter targets including SPIR-V verification.
    @Test void validatesAndCompilesAllTargets() {
        var module = Oruto3dShaders.module();
        ShaderValidator.validate(module);
        assertEquals(256, module.uniforms().getFirst().sizeBytes());

        ShaderBundle bundle = Oruto3dShaders.compileBundle();
        var entries = List.of(
                Oruto3dShaders.VS_LIT, Oruto3dShaders.FS_LIT,
                Oruto3dShaders.VS_UNLIT, Oruto3dShaders.FS_UNLIT);
        assertEquals(4, bundle.entries().size());

        String hlsl = Oruto3dShaders.hlslSource();
        String msl = Oruto3dShaders.mslSource();
        String wgsl = Oruto3dShaders.wgslSource();
        assertTrue(hlsl.contains("vs_mesh3d_lit") && hlsl.contains("fs_mesh3d_lit"));
        assertTrue(msl.contains("vs_mesh3d_lit") && msl.contains("fs_mesh3d_unlit"));
        assertTrue(wgsl.contains("vs_mesh3d_lit") && wgsl.contains("fs_mesh3d_unlit"));

        for (String entry : entries) {
            ShaderStage stage = entry.startsWith("vs_") ? ShaderStage.VERTEX : ShaderStage.FRAGMENT;
            byte[] spirv = Oruto3dShaders.spirvBytes(entry);
            assertTrue(spirv.length > 0);
            SpirvVerifier.verifyEntry(spirv, entry, stage);

            String glsl = Oruto3dShaders.glsl330Source(entry);
            String essl = Oruto3dShaders.essl300Source(entry);
            assertTrue(glsl.startsWith("#version 330 core\n"));
            assertTrue(essl.startsWith("#version 300 es\n"));
            if (stage == ShaderStage.VERTEX) {
                // Verify canonical [0, 1] -> OpenGL [-1, 1] depth remap is present.
                assertTrue(glsl.contains("_pos.z * 2.0 - _pos.w"));
                assertTrue(essl.contains("_pos.z * 2.0 - _pos.w"));
            }
            assertTrue(bundle.payload(entry, ShaderTarget.GLSL_330).length > 0);
            assertTrue(bundle.payload(entry, ShaderTarget.ESSL_3_0).length > 0);
        }
    }
}
