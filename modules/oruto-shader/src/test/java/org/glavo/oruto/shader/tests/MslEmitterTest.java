package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.MslEmitter;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies Metal translation and stage bindings without a native runtime.
@NotNullByDefault
final class MslEmitterTest {
    /// Shared and isolated translations retain the reflected entry names.
    @Test void uiModule() {
        var module = OrutoUiShaders.module();
        var source = OrutoUiShaders.mslSource();
        assertEquals(source, MslEmitter.emit(module));
        assertTrue(source.startsWith("#include <metal_stdlib>\nusing namespace metal;\n"));
        var entries = OrutoUiShaders.compileBundle().entries();
        assertEquals(20, entries.size());
        for (var entry : entries.values()) {
            String prefix = entry.stage() == ShaderStage.VERTEX ? "vertex VertexOut " : "fragment float4 ";
            if (entry.name().equals("ps_glyph_lcd")) prefix = "fragment FragmentOut ";
            var signature = prefix + entry.name() + "(";
            assertTrue(source.contains(signature), signature);
            assertTrue(MslEmitter.emit(module, entry.name()).contains(signature));
        }
        for (int i = 0; i < 3; i++) assertTrue(source.contains("[[texture(" + i + ")]]"));
        for (int i = 0; i < 4; i++) assertTrue(source.contains("[[user(loc" + i + ")]] [[flat]]"));
        for (var part : List.of("constant FrameUniforms& frameUniforms [[buffer(0)]]",
                "const device Instance* instances [[buffer(1)]]", "const Instance a = instances[iid];",
                "uint id [[vertex_id]]", "uint iid [[instance_id]]", "VertexOut v [[stage_in]]",
                "[[sampler(0)]]", "[[sampler(1)]]", "as_type<uint>(", ".get_width()", ".get_height()",
                ".read(uint2(v_texel), 0)", ".sample(sampler0,", "level(0.0f)", "discard_fragment();")) {
            assertTrue(source.contains(part), part);
        }
    }

    /// Helper arguments include transitive dependencies in declaration order.
    @Test void helperResources() {
        var source = OrutoUiShaders.mslSource();
        assertTrue(source.contains("imageTap(int2 v_texel, uint v_flags, constant FrameUniforms& frameUniforms, texture2d<float> texture0)"));
        assertTrue(source.lines().anyMatch(line -> line.startsWith("inline float4 sampleImage(")
                && line.endsWith("constant FrameUniforms& frameUniforms, texture2d<float> texture0) {")));
        assertTrue(source.lines().anyMatch(line -> line.contains("imageTap(") && line.contains(", frameUniforms, texture0)")));
        assertTrue(source.lines().anyMatch(line -> line.startsWith("inline float4 evaluatePaint(")
                && line.endsWith("texture2d<float> texture1, sampler sampler1) {")));
        assertTrue(source.lines().anyMatch(line -> line.startsWith("inline float4 blurTap(")
                && line.endsWith("texture2d<float> texture0, sampler sampler0) {")));
        assertFalse(source.lines().anyMatch(line -> line.startsWith("texture2d") || line.startsWith("sampler ")
                || line.startsWith("constant FrameUniforms&")));
    }

    /// Scalar conditionals preserve branch order. Metal's lane select takes the false value first.
    @Test void selectOrder() {
        var condition = new BoolLit(true);
        var yes = new UintLit(5);
        var no = new UintLit(2);
        var scalar = new Select(condition, yes, no);
        var vector = new Select(new Construct(BVEC2, List.of(condition)),
                new Construct(UVEC2, List.of(yes)), new Construct(UVEC2, List.of(no)));
        var function = new ShaderFunction("choose", null, List.of(), UVEC2, List.of(), List.of(),
                List.of(new Stmt.VarDecl("word", UINT, scalar), new Stmt.Return(vector)));
        String source = MslEmitter.emit(new ShaderModule("Test", List.of(), List.of(), List.of(), List.of(function)));
        assertTrue(source.contains("(true) ? (5u) : (2u)"));
        assertTrue(source.contains("select(uint2(2u), uint2(5u), bool2(true))"));
    }

    /// Covers packed per-instance vector structs, disambiguated colliding resource names, and MRT color outputs.
    @Test void packedInstanceCollisionAndMrt() {
        var block = new UniformBlock("Params", 0, 0, 0, List.of(new UniformField("tint", VEC4)));
        var tex = new TextureBinding("params", 0, 1, 0, FLOAT);
        var vsIn = List.of(
                new StageInput("pos", VEC3, null, 0, "TEXCOORD", 0, false, true),
                new StageInput("uv", VEC2, null, 1, "TEXCOORD", 1, false, true));
        var vsOut = List.of(new StageOutput("pos", VEC4, ShaderBuiltIn.POSITION, 0, "SV_Position", 0, false, false));
        var vs = new ShaderFunction("vs_main", ShaderStage.VERTEX, List.of(), null, vsIn, vsOut,
                List.of(new Stmt.StageOutputWrite(vsOut.getFirst(),
                        new Construct(VEC4, List.of(new StageInputRef(vsIn.get(0)), new FloatLit(1f))))));
        var fsOut = List.of(
                new StageOutput("c0", VEC4, null, 0, "SV_Target", 0, false, false),
                new StageOutput("c1", VEC4, null, 1, "SV_Target", 1, false, false));
        var fs = new ShaderFunction("fs_main", ShaderStage.FRAGMENT, List.of(), null, List.of(), fsOut,
                List.of(new Stmt.StageOutputWrite(fsOut.get(0), new UniformFieldRef(block, block.fields().getFirst())),
                        new Stmt.StageOutputWrite(fsOut.get(1), new TexLoad(tex, new Construct(IVEC2, List.of(new IntLit(0)))))));
        String code = MslEmitter.emit(new ShaderModule("Test", List.of(block), List.of(tex), List.of(), List.of(vs, fs)));
        assertTrue(code.contains("packed_float3 pos;"), code);
        assertTrue(code.contains("packed_float2 uv;"), code);
        assertTrue(code.contains("float3(a.pos)"), code);
        assertTrue(code.contains("[[color(0)]]"), code);
        assertTrue(code.contains("[[color(1)]]"), code);
        assertTrue(code.contains("tex_params"), code);
    }
}
