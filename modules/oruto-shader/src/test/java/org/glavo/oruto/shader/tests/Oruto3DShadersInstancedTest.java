package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.bundle.VertexAttributeReflection;
import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.emit.SPIRVVerifier;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.StageInput;
import org.glavo.oruto.shader.ir.StageOutput;
import org.glavo.oruto.shader.ui.Oruto3DShaders;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Validates instanced 3D vertex entry points across all 7 targets and verifies stage interface parity.
@NotNullByDefault
final class Oruto3DShadersInstancedTest {
    /// All 7 bundle targets required for instanced 3D vertex entry points.
    private static final List<ShaderTarget> ALL_SEVEN_TARGETS = List.of(
            ShaderTarget.SPIRV_1_3,
            ShaderTarget.DXBC_5_0,
            ShaderTarget.HLSL_SM_5_0,
            ShaderTarget.MSL_2_1,
            ShaderTarget.WGSL,
            ShaderTarget.GLSL_330,
            ShaderTarget.ESSL_3_0);

    /// Instanced vertex entry points compile and verify cleanly across all 7 shader targets.
    @Test void compilesAndVerifiesAllSevenTargets() {
        ShaderBundle bundle = Oruto3DShaders.compileBundle();
        var instancedEntries = List.of(
                Oruto3DShaders.VS_LIT_INSTANCED,
                Oruto3DShaders.VS_UNLIT_INSTANCED);

        String hlsl = Oruto3DShaders.hlslSource();
        String msl = Oruto3DShaders.mslSource();
        String wgsl = Oruto3DShaders.wgslSource();

        for (String entry : instancedEntries) {
            for (ShaderTarget target : ALL_SEVEN_TARGETS) {
                byte[] payload = bundle.payload(entry, target);
                assertTrue(payload.length > 0, entry + " payload empty for " + target);
            }

            byte[] spirv = Oruto3DShaders.spirvBytes(entry);
            SPIRVVerifier.verifyEntry(spirv, entry, ShaderStage.VERTEX);

            byte[] dxbc = Oruto3DShaders.dxbcBytes(entry);
            DXBCVerifier.verifyEntry(dxbc, ShaderStage.VERTEX);

            // HLSL: mixed vertex + instance input struct semantics.
            assertTrue(hlsl.contains("struct In_" + entry + " {"));
            assertTrue(hlsl.contains("Out_" + entry + " " + entry + "(In_" + entry + " stageIn)"));
            assertTrue(hlsl.contains("TEXCOORD4;"));
            assertTrue(hlsl.contains("TEXCOORD7;"));
            assertTrue(hlsl.contains("COLOR1;"));

            // MSL: per-vertex attributes in [[stage_in]], per-instance stream at [[buffer(1)]] indexed by [[instance_id]].
            assertTrue(msl.contains("vertex ") && msl.contains(" " + entry + "("));
            int fnStart = msl.indexOf(" " + entry + "(");
            assertTrue(fnStart >= 0, "Missing MSL function " + entry);
            String mslSig = msl.substring(fnStart, msl.indexOf('{', fnStart));
            assertTrue(mslSig.contains("[[stage_in]]"), "Expected [[stage_in]] in " + entry);
            assertTrue(mslSig.contains("[[buffer(1)]]"), "Expected [[buffer(1)]] in " + entry);
            assertTrue(mslSig.contains("[[instance_id]]"), "Expected [[instance_id]] in " + entry);
            assertTrue(msl.contains("packed_float4 instRow0;"));
            assertTrue(msl.contains("packed_float4 instTint;"));
            assertTrue(msl.contains("const Instance a = instances[iid];"));

            // WGSL: all 9 vertex inputs declared at @location(0)..@location(8).
            assertTrue(wgsl.contains("@vertex fn " + entry + "("));
            for (int loc = 0; loc <= 8; loc++) {
                assertTrue(wgsl.contains("@location(" + loc + ") "), "Missing WGSL @location(" + loc + ")");
            }

            // GLSL 330 & ESSL 300: version headers, locations 0..8, and depth remap.
            String glsl = Oruto3DShaders.glsl330Source(entry);
            String essl = Oruto3DShaders.essl300Source(entry);
            assertTrue(glsl.startsWith("#version 330 core\n"));
            assertTrue(essl.startsWith("#version 300 es\n"));
            assertTrue(glsl.contains("_pos.z * 2.0 - _pos.w"));
            assertTrue(essl.contains("_pos.z * 2.0 - _pos.w"));
            for (int loc = 0; loc <= 8; loc++) {
                assertTrue(glsl.contains("layout(location = " + loc + ") in vec4 "),
                        "Missing GLSL 330 input location " + loc + " in " + entry);
                assertTrue(essl.contains("layout(location = " + loc + ") in vec4 "),
                        "Missing ESSL 300 input location " + loc + " in " + entry);
            }
            assertEquals(glsl, new String(bundle.payload(entry, ShaderTarget.GLSL_330), StandardCharsets.UTF_8));
            assertEquals(essl, new String(bundle.payload(entry, ShaderTarget.ESSL_3_0), StandardCharsets.UTF_8));
        }

        // Verify lit instanced shader includes the cofactor normal transform (cross products).
        assertTrue(hlsl.contains("v_c0") && hlsl.contains("v_detSign"));
        assertTrue(msl.contains("v_c0") && msl.contains("v_detSign"));
        assertTrue(wgsl.contains("v_c0") && wgsl.contains("v_detSign"));
    }

    /// Verifies input slot layout (0..3 per-vertex, 4..8 per-instance) and reflection metadata.
    @Test void verifiesInstancedInputLayoutAndReflection() {
        ShaderModule module = Oruto3DShaders.module();
        ShaderBundle bundle = Oruto3DShaders.compileBundle();

        for (String entryName : List.of(Oruto3DShaders.VS_LIT_INSTANCED, Oruto3DShaders.VS_UNLIT_INSTANCED)) {
            ShaderFunction fn = findFunction(module, entryName);
            assertEquals(ShaderStage.VERTEX, fn.stage());
            assertEquals(9, fn.inputs().size());

            List<String> expectedNames = List.of(
                    "position", "normal", "uv", "color",
                    "instRow0", "instRow1", "instRow2", "instRow3", "instTint");
            List<String> expectedSemantics = List.of(
                    "POSITION", "NORMAL", "TEXCOORD", "COLOR",
                    "TEXCOORD", "TEXCOORD", "TEXCOORD", "TEXCOORD", "COLOR");
            int[] expectedSemanticIndices = {0, 0, 0, 0, 4, 5, 6, 7, 1};

            for (int i = 0; i < 9; i++) {
                StageInput input = fn.inputs().get(i);
                assertEquals(expectedNames.get(i), input.name());
                assertEquals(ShaderType.VEC4, input.type());
                assertNull(input.builtIn());
                assertEquals(i, input.location());
                assertEquals(expectedSemantics.get(i), input.semanticName());
                assertEquals(expectedSemanticIndices[i], input.semanticIndex());
                assertEquals(i >= 4, input.perInstance(), "perInstance mismatch at location " + i);
            }

            List<VertexAttributeReflection> reflected = bundle.entries().get(entryName).vertexInputs();
            assertEquals(9, reflected.size());
            for (int i = 0; i < 9; i++) {
                VertexAttributeReflection attr = reflected.get(i);
                assertEquals(i, attr.location());
                assertEquals(ShaderType.VEC4, attr.type());
                assertEquals(i * 16, attr.offsetBytes());
                assertEquals(i >= 4, attr.perInstance());
            }
        }
    }

    /// Verifies instanced vertex outputs match non-instanced counterparts and fragment inputs 1:1.
    @Test void verifiesStageOutputParityWithFragmentShaders() {
        ShaderModule module = Oruto3DShaders.module();

        assertVertexOutputParity(
                findFunction(module, Oruto3DShaders.VS_LIT),
                findFunction(module, Oruto3DShaders.VS_LIT_INSTANCED),
                findFunction(module, Oruto3DShaders.FS_LIT));
        assertVertexOutputParity(
                findFunction(module, Oruto3DShaders.VS_UNLIT),
                findFunction(module, Oruto3DShaders.VS_UNLIT_INSTANCED),
                findFunction(module, Oruto3DShaders.FS_UNLIT));
    }

    /// Checks that instanced vertex outputs match the baseline vertex shader and fragment varyings 1:1.
    private static void assertVertexOutputParity(ShaderFunction baseVs, ShaderFunction instVs, ShaderFunction fs) {
        assertEquals(baseVs.outputs(), instVs.outputs(),
                instVs.name() + " outputs must match " + baseVs.name() + " 1:1");

        List<StageOutput> varyings = instVs.outputs().stream()
                .filter(o -> o.builtIn() == null)
                .toList();
        List<StageInput> fragVaryings = fs.inputs().stream()
                .filter(i -> i.builtIn() == null)
                .toList();
        assertEquals(varyings.size(), fragVaryings.size());
        for (int i = 0; i < varyings.size(); i++) {
            StageOutput out = varyings.get(i);
            StageInput in = fragVaryings.get(i);
            assertEquals(out.name(), in.name());
            assertEquals(out.type(), in.type());
            assertEquals(out.location(), in.location());
            assertEquals(out.semanticName(), in.semanticName());
            assertEquals(out.semanticIndex(), in.semanticIndex());
            assertEquals(out.flat(), in.flat());
        }
    }

    /// Finds a function by name in the validated module.
    private static ShaderFunction findFunction(ShaderModule module, String name) {
        return module.functions().stream()
                .filter(f -> f.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing shader function: " + name));
    }
}
