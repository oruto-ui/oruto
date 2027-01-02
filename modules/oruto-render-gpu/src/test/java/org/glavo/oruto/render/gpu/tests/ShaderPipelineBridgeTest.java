package org.glavo.oruto.render.gpu.tests;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge;
import org.glavo.oruto.render.gpu.ShaderPipelineBridge.BindingSlot;
import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.ir.BinaryOp;
import org.glavo.oruto.shader.ir.Expr;
import org.glavo.oruto.shader.ir.ShaderBuiltIn;
import org.glavo.oruto.shader.ir.ShaderFunction;
import org.glavo.oruto.shader.ir.ShaderModule;
import org.glavo.oruto.shader.ir.ShaderStage;
import org.glavo.oruto.shader.ir.ShaderType;
import org.glavo.oruto.shader.ir.StageInput;
import org.glavo.oruto.shader.ir.Stmt;
import org.glavo.oruto.shader.ir.StorageBufferBinding;
import org.glavo.oruto.shader.ir.StorageTextureBinding;
import org.glavo.oruto.shader.ir.UniformBlock;
import org.glavo.oruto.shader.ir.UniformField;
import org.glavo.oruto.shader.ir.WorkgroupSize;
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

    /// Verifies compute shader bridging for {@code GLSL_430}, storage buffer/texture bindings,
    /// and {@link org.glavo.oruto.spi.gpu.GPUComputePipelineDescriptor} workgroup-size extraction.
    @Test
    void bridgesComputeShaderModuleAndBundle() {
        var params = new UniformBlock("Params", 0, 0, 0, List.of(
                new UniformField("dims", ShaderType.UVEC2),
                new UniformField("pad", ShaderType.UVEC2)
        ));
        var srcBuf = new StorageBufferBinding("srcBuf", 0, 1, 0, ShaderType.VEC4, false);
        var dstBuf = new StorageBufferBinding("dstBuf", 0, 2, 0, ShaderType.VEC4, true);
        var dstTex = new StorageTextureBinding("dstTex", 0, 3, 1, ShaderType.FLOAT);
        var tid = new StageInput("tid", ShaderType.UVEC3, ShaderBuiltIn.GLOBAL_INVOCATION_ID,
                -1, "", 0, false, false);
        var tidRef = new Expr.StageInputRef(tid);
        var idx = new Expr.Binary(BinaryOp.ADD,
                new Expr.Swizzle(tidRef, "x"),
                new Expr.Swizzle(new Expr.UniformFieldRef(params, params.fields().getFirst()), "x"));
        var computeMain = new ShaderFunction(
                "cs_bridge_test",
                ShaderStage.COMPUTE,
                List.of(),
                null,
                List.of(tid),
                List.of(),
                List.of(
                        new Stmt.VarDecl("idx", ShaderType.UINT, idx),
                        new Stmt.VarDecl("val", ShaderType.VEC4,
                                new Expr.StorageBufferLoad(srcBuf, new Expr.VarRef("idx", ShaderType.UINT))),
                        new Stmt.StorageBufferStore(dstBuf,
                                new Expr.VarRef("idx", ShaderType.UINT),
                                new Expr.VarRef("val", ShaderType.VEC4)),
                        new Stmt.WorkgroupBarrier(),
                        new Stmt.StorageTextureStore(dstTex,
                                new Expr.Swizzle(tidRef, "xy"),
                                new Expr.VarRef("val", ShaderType.VEC4))
                ),
                new WorkgroupSize(8, 4, 2)
        );
        var module = ShaderModule.builder("ComputeBridgeTest")
                .uniform(params)
                .storageBuffer(srcBuf)
                .storageBuffer(dstBuf)
                .storageTexture(dstTex)
                .function(computeMain)
                .build();
        var bundle = ShaderBundle.compile("ComputeBridgeTest", module);

        var program = ShaderPipelineBridge.toShaderProgram(bundle, "cs_bridge_test");
        assertEquals(GPUShaderStage.COMPUTE, program.stage());
        assertEquals("cs_bridge_test", program.entryPoint());
        assertTrue(program.hasPayload(GPUShaderFormat.GLSL_430));
        assertTrue(program.hasPayload(GPUShaderFormat.SPIRV_1_3));
        assertTrue(program.hasPayload(GPUShaderFormat.DXBC_5_0));
        assertTrue(program.hasPayload(GPUShaderFormat.HLSL_SM_5_0));
        assertTrue(program.hasPayload(GPUShaderFormat.MSL_2_1));
        assertTrue(program.hasPayload(GPUShaderFormat.WGSL));

        var moduleLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(module, "cs_bridge_test");
        var bundleLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(bundle, "cs_bridge_test");
        assertEquals(1, moduleLayouts.size());
        assertEquals(1, bundleLayouts.size());
        var entries = moduleLayouts.getFirst().entries();
        assertEquals(bundleLayouts.getFirst().entries(), entries);
        assertEquals(4, entries.size());
        assertEquals(GPUBindingType.UNIFORM_BUFFER, entries.get(0).type());
        assertEquals(GPUBindingType.READ_ONLY_STORAGE_BUFFER, entries.get(1).type());
        assertEquals(GPUBindingType.STORAGE_BUFFER, entries.get(2).type());
        assertEquals(GPUBindingType.STORAGE_TEXTURE, entries.get(3).type());
        for (var entry : entries) {
            assertEquals(GPUShaderStage.COMPUTE_BIT, entry.stageMask());
        }

        var descriptor = ShaderPipelineBridge.createComputePipelineDescriptor(
                module, bundle, "cs_bridge_test", List.of());
        assertEquals(8, descriptor.workgroupSizeX());
        assertEquals(4, descriptor.workgroupSizeY());
        assertEquals(2, descriptor.workgroupSizeZ());
        assertEquals(GPUShaderStage.COMPUTE, descriptor.computeShader().stage());
        assertEquals("ComputeBridgeTest:cs_bridge_test", descriptor.label());
    }

    /// Verifies Slice 218 PBR graphics and octahedral IBL compute shader bridging, including
    /// depth texture and comparison sampler binding derivation, 80-byte PBR vertex/instance layouts,
    /// and compute workgroup size extraction.
    @Test
    void bridgesPBRAndIBLComputeShaders() {
        var pbrModule = Oruto3DShaders.pbrModule();
        var pbrBundle = Oruto3DShaders.compilePBRBundle();

        var moduleLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(
                pbrModule,
                Map.of(
                        new BindingSlot(0, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER,
                        new BindingSlot(1, 0), GPUBindingType.DYNAMIC_UNIFORM_BUFFER
                ),
                Oruto3DShaders.VS_PBR, Oruto3DShaders.FS_PBR);
        assertEquals(2, moduleLayouts.size());

        var set0 = moduleLayouts.get(0);
        assertEquals(5, set0.entries().size());
        assertEquals(0, set0.entries().get(0).binding());
        assertEquals("PBRSceneUniforms", set0.entries().get(0).name());
        assertEquals(GPUBindingType.DYNAMIC_UNIFORM_BUFFER, set0.entries().get(0).type());
        assertEquals(GPUShaderStage.ALL_GRAPHICS_BITS, set0.entries().get(0).stageMask());
        assertEquals(1, set0.entries().get(1).binding());
        assertEquals("iblAtlasTex", set0.entries().get(1).name());
        assertEquals(GPUBindingType.SAMPLED_TEXTURE, set0.entries().get(1).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set0.entries().get(1).stageMask());
        assertEquals(2, set0.entries().get(2).binding());
        assertEquals("iblSampler", set0.entries().get(2).name());
        assertEquals(GPUBindingType.SAMPLER, set0.entries().get(2).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set0.entries().get(2).stageMask());
        assertEquals(3, set0.entries().get(3).binding());
        assertEquals("shadowDepthTex", set0.entries().get(3).name());
        assertEquals(GPUBindingType.DEPTH_TEXTURE, set0.entries().get(3).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set0.entries().get(3).stageMask());
        assertEquals(4, set0.entries().get(4).binding());
        assertEquals("shadowSampler", set0.entries().get(4).name());
        assertEquals(GPUBindingType.COMPARISON_SAMPLER, set0.entries().get(4).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set0.entries().get(4).stageMask());

        var set1 = moduleLayouts.get(1);
        assertEquals(7, set1.entries().size());
        assertEquals(0, set1.entries().get(0).binding());
        assertEquals("PBRDrawUniforms", set1.entries().get(0).name());
        assertEquals(GPUBindingType.DYNAMIC_UNIFORM_BUFFER, set1.entries().get(0).type());
        assertEquals(GPUShaderStage.ALL_GRAPHICS_BITS, set1.entries().get(0).stageMask());
        for (int b = 1; b <= 5; b++) {
            assertEquals(b, set1.entries().get(b).binding());
            assertEquals(GPUBindingType.SAMPLED_TEXTURE, set1.entries().get(b).type());
            assertEquals(GPUShaderStage.FRAGMENT_BIT, set1.entries().get(b).stageMask());
        }
        assertEquals(6, set1.entries().get(6).binding());
        assertEquals("pbrSampler", set1.entries().get(6).name());
        assertEquals(GPUBindingType.SAMPLER, set1.entries().get(6).type());
        assertEquals(GPUShaderStage.FRAGMENT_BIT, set1.entries().get(6).stageMask());

        // Bundle-level reflection must preserve DEPTH_TEXTURE and COMPARISON_SAMPLER kinds.
        var bundleLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(
                pbrBundle, Oruto3DShaders.VS_PBR, Oruto3DShaders.FS_PBR);
        assertEquals(2, bundleLayouts.size());
        assertEquals(GPUBindingType.DEPTH_TEXTURE, bundleLayouts.get(0).entries().get(3).type());
        assertEquals(GPUBindingType.COMPARISON_SAMPLER, bundleLayouts.get(0).entries().get(4).type());

        // Non-instanced PBR vertex layout: 80 bytes (5 x FLOAT32X4).
        var pbrVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(pbrModule, Oruto3DShaders.VS_PBR);
        assertEquals(1, pbrVertexLayouts.size());
        assertEquals(80, pbrVertexLayouts.getFirst().strideBytes());
        assertEquals(GPUVertexStepMode.VERTEX, pbrVertexLayouts.getFirst().stepMode());
        assertEquals(5, pbrVertexLayouts.getFirst().attributes().size());
        for (int i = 0; i < 5; i++) {
            var attr = pbrVertexLayouts.getFirst().attributes().get(i);
            assertEquals(i, attr.location());
            assertEquals(i * 16, attr.offsetBytes());
            assertEquals(GPUVertexFormat.FLOAT32X4, attr.format());
        }

        // Instanced PBR vertex layouts: 80-byte VERTEX + 80-byte INSTANCE.
        var instVertexLayouts = ShaderPipelineBridge.deriveVertexLayouts(pbrModule, Oruto3DShaders.VS_PBR_INSTANCED);
        assertEquals(2, instVertexLayouts.size());
        assertEquals(80, instVertexLayouts.get(0).strideBytes());
        assertEquals(GPUVertexStepMode.VERTEX, instVertexLayouts.get(0).stepMode());
        assertEquals(80, instVertexLayouts.get(1).strideBytes());
        assertEquals(GPUVertexStepMode.INSTANCE, instVertexLayouts.get(1).stepMode());
        assertEquals(5, instVertexLayouts.get(1).attributes().size());

        // Compute IBL prefilter pipeline descriptor and workgroup size.
        var iblModule = Oruto3DShaders.iblComputeModule();
        var iblBundle = Oruto3DShaders.compileIBLComputeBundle();
        var iblLayouts = ShaderPipelineBridge.deriveBindGroupLayouts(iblModule, Oruto3DShaders.CS_IBL_PREFILTER);
        assertEquals(1, iblLayouts.size());
        assertEquals(2, iblLayouts.getFirst().entries().size());
        assertEquals(GPUBindingType.UNIFORM_BUFFER, iblLayouts.getFirst().entries().get(0).type());
        assertEquals(GPUBindingType.STORAGE_TEXTURE, iblLayouts.getFirst().entries().get(1).type());
        var iblDesc = ShaderPipelineBridge.createComputePipelineDescriptor(
                iblModule, iblBundle, Oruto3DShaders.CS_IBL_PREFILTER, List.of());
        assertEquals(8, iblDesc.workgroupSizeX());
        assertEquals(8, iblDesc.workgroupSizeY());
        assertEquals(1, iblDesc.workgroupSizeZ());
        assertEquals(GPUShaderStage.COMPUTE, iblDesc.computeShader().stage());
    }
}
