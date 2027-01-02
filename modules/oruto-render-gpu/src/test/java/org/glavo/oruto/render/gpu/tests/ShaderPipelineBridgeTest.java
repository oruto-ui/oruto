package org.glavo.oruto.render.gpu.tests;

import java.util.EnumSet;
import java.util.Map;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge.BindingSlot;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import org.glavo.oruto.spi.gpu.GPUBindingType;
import org.glavo.oruto.spi.gpu.GPUShaderFormat;
import org.glavo.oruto.spi.gpu.GPUShaderStage;
import org.glavo.oruto.spi.gpu.GPUVertexFormat;
import org.glavo.oruto.spi.gpu.GPUVertexStepMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link ShaderPipelineBridge} against {@link Oruto3DShaders}.
@NotNullByDefault
class ShaderPipelineBridgeTest {
    /// Expected target formats emitted by {@code ShaderBundle.compile}.
    private static final EnumSet<GPUShaderFormat> EXPECTED_FORMATS = EnumSet.of(
            GPUShaderFormat.SPIRV_1_3,
            GPUShaderFormat.DXBC_5_0,
            GPUShaderFormat.HLSL_SM_5_0,
            GPUShaderFormat.MSL_2_1,
            GPUShaderFormat.WGSL,
            GPUShaderFormat.GLSL_330,
            GPUShaderFormat.ESSL_3_0
    );

    /// Verifies shader program conversion across all 7 compiled targets and deterministic cache keys.
    @Test
    void convertsOruto3DShaderPrograms() {
        var bundle = Oruto3DShaders.compileBundle();
        for (String entry : new String[]{
                Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT,
                Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT
        }) {
            var p1 = ShaderPipelineBridge.toShaderProgram(bundle, entry);
            var p2 = ShaderPipelineBridge.toShaderProgram(bundle, entry);
            assertEquals(p1, p2);
            assertEquals(p1.cacheKey(), p2.cacheKey());
            assertTrue(p1.cacheKey().startsWith("Oruto3D:" + entry + ":"));
            assertEquals(entry, p1.entryPoint());
            GPUShaderStage expectedStage = entry.startsWith("vs_")
                    ? GPUShaderStage.VERTEX : GPUShaderStage.FRAGMENT;
            assertEquals(expectedStage, p1.stage());
            assertEquals(EXPECTED_FORMATS, EnumSet.copyOf(p1.payloads().keySet()));
            for (var format : EXPECTED_FORMATS) {
                assertTrue(p1.hasPayload(format));
                byte[] bytes = p1.payload(format);
                assertNotNull(bytes);
                assertTrue(bytes.length > 0);
            }
        }
    }

    /// Verifies bind-group layouts derived from {@code ShaderModule} and {@code ShaderBundle}, including overrides.
    @Test
    void derivesBindGroupLayoutsAndValidatesOverrides() {
        var module = Oruto3DShaders.module();
        var bundle = Oruto3DShaders.compileBundle();

        // Module-level derivation accurately separates per-stage reachable resources.
        var moduleLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(
                module, Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT);
        assertEquals(1, moduleLayouts.size());
        var set0 = moduleLayouts.getFirst();
        assertEquals(3, set0.entries().size());
        assertEquals(0, set0.entries().get(0).binding());
        assertEquals("Mesh3dUniforms", set0.entries().get(0).name());
        assertEquals(GPUBindingType.UNIFORM_BUFFER, set0.entries().get(0).type());
        assertEquals(GPUShaderStage.ALL_GRAPHICS_BITS, set0.entries().get(0).stageMask());

        assertEquals(1, set0.entries().get(1).binding());
        assertEquals("albedoTex", set0.entries().get(1).name());
        assertEquals(GPUBindingType.SAMPLED_TEXTURE, set0.entries().get(1).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set0.entries().get(1).stageMask());

        assertEquals(2, set0.entries().get(2).binding());
        assertEquals("albedoSampler", set0.entries().get(2).name());
        assertEquals(GPUBindingType.SAMPLER, set0.entries().get(2).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set0.entries().get(2).stageMask());

        // Bundle-level derivation reflects module-wide declarations with merged VS+FS masks.
        var bundleLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(
                bundle, Oruto3DShaders.VS_UNLIT, Oruto3DShaders.FS_UNLIT);
        assertEquals(1, bundleLayouts.size());
        var bSet0 = bundleLayouts.getFirst();
        assertEquals(3, bSet0.entries().size());
        for (int i = 0; i < 3; i++) {
            assertEquals(i, bSet0.entries().get(i).binding());
            assertEquals(GPUShaderStage.ALL_GRAPHICS_BITS, bSet0.entries().get(i).stageMask());
        }

        // Compatible override succeeds.
        var overridden = ShaderPipelineBridge.deriveBindGroupLayouts(
                module,
                Map.of(new BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT);
        assertEquals(GPUBindingType.DYNAMIC_UNIFORM_BUFFER, overridden.getFirst().entries().getFirst().type());
        assertEquals(1, overridden.getFirst().dynamicUniformCount());

        // Incompatible override fails fast.
        assertThrows(IllegalArgumentException.class, () -> ShaderPipelineBridge.deriveBindGroupLayouts(
                module,
                Map.of(new BindingSlot(0, 0), GPUBindingType.SAMPLED_TEXTURE),
                Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT));

        // Unknown override slot fails fast.
        assertThrows(IllegalArgumentException.class, () -> ShaderPipelineBridge.deriveBindGroupLayouts(
                module,
                Map.of(new BindingSlot(0, 9), GPUBindingType.DYNAMIC_UNIFORM_BUFFER),
                Oruto3DShaders.VS_LIT, Oruto3DShaders.FS_LIT));
    }

    /// Verifies vertex buffer layout derivation matches Oruto 3D's 64-byte {@code 4 x vec4} layout.
    @Test
    void derivesOruto3DVertexLayout() {
        var layouts = ShaderPipelineBridge.deriveVertexLayouts(Oruto3DShaders.module(), Oruto3DShaders.VS_LIT);
        assertEquals(1, layouts.size());
        var vbo = layouts.getFirst();
        assertEquals(64, vbo.strideBytes());
        assertEquals(GPUVertexStepMode.VERTEX, vbo.stepMode());
        assertEquals(4, vbo.attributes().size());
        for (int i = 0; i < 4; i++) {
            var attr = vbo.attributes().get(i);
            assertEquals(i, attr.location());
            assertEquals(i * 16, attr.offsetBytes());
            assertEquals(GPUVertexFormat.FLOAT32X4, attr.format());
        }
        assertEquals("POSITION", vbo.attributes().get(0).semanticName());
        assertEquals("NORMAL", vbo.attributes().get(1).semanticName());
        assertEquals("TEXCOORD", vbo.attributes().get(2).semanticName());
        assertEquals("COLOR", vbo.attributes().get(3).semanticName());

        // Fragment entry rejected.
        assertThrows(IllegalArgumentException.class,
                () -> ShaderPipelineBridge.deriveVertexLayouts(Oruto3DShaders.module(), Oruto3DShaders.FS_LIT));
    }
}
