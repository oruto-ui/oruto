package cloud.oruto.shader.tests;

import cloud.oruto.shader.emit.MslEmitter;
import cloud.oruto.shader.ir.*;
import cloud.oruto.shader.ir.Expr.*;
import cloud.oruto.shader.ui.OrutoUiShaders;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.shader.ir.ShaderType.*;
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
        assertEquals(18, entries.size());
        for (var entry : entries.values()) {
            String prefix = entry.stage() == ShaderStage.VERTEX ? "vertex VertexOut " : "fragment float4 ";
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
        assertTrue(source.contains("imageTap(int2 v_texel, bool v_straight, constant FrameUniforms& frameUniforms, texture2d<float> texture0)"));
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
}
