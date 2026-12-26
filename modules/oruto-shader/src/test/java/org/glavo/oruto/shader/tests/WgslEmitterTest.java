package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.WgslEmitter;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ui.OrutoUiShaders;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Checks WGSL-specific lowering independently of native driver availability.
@NotNullByDefault
final class WgslEmitterTest {
    /// Checks shared descriptor declarations and every reflected entry name.
    @Test void uiModule() {
        var source = OrutoUiShaders.wgslSource();
        assertEquals(source, WgslEmitter.emit(OrutoUiShaders.module()));
        var entries = OrutoUiShaders.compileBundle().entries();
        assertEquals(20, entries.size());
        for (var entry : entries.values()) {
            if (entry.name().endsWith("_glyph_lcd")) {
                assertTrue(!source.contains(entry.name()));
                continue;
            }
            String prefix = entry.stage() == ShaderStage.VERTEX ? "@vertex fn " : "@fragment fn ";
            assertTrue(source.contains(prefix + entry.name() + "("));
            assertTrue(WgslEmitter.emit(OrutoUiShaders.module(), entry.name()).contains(prefix + entry.name() + "("));
        }
        for (int i = 0; i < 6; i++) assertTrue(source.contains("@group(0) @binding(" + i + ")"));
        for (int i = 0; i < 4; i++) assertTrue(source.contains("@location(" + i + ") @interpolate(flat)"));
        for (var fragment : List.of("@builtin(vertex_index)", "@builtin(position)", "bitcast<u32>(",
                "textureDimensions(", "textureLoad(", "textureSampleLevel(", "discard;")) {
            assertTrue(source.contains(fragment), fragment);
        }
    }

    /// Translates an isolated expression in a typed helper.
    private static String emit(Expr expr) {
        var function = new ShaderFunction("evaluate", null, List.of(), expr.type(), List.of(), List.of(),
                List.of(new Stmt.Return(expr)));
        return WgslEmitter.emit(new ShaderModule("Test", List.of(), List.of(), List.of(), List.of(function)));
    }

    /// WGSL takes the false branch first and the condition last.
    @Test void selectOrder() {
        var code = emit(new Select(new BoolLit(true), new UintLit(42), new UintLit(7)));
        assertTrue(code.contains("return select(7u, 42u, true);"), code);
    }

    /// Both operand orders and all mixed intrinsic operands require explicit widening.
    @Test void broadcast() {
        var scalar = new FloatLit(2);
        var vector = new Construct(VEC2, List.of(new FloatLit(1)));
        assertTrue(emit(new Binary(BinaryOp.ADD, vector, scalar)).contains("vec2<f32>(1.0f) + vec2<f32>(2.0f)"));
        assertTrue(emit(new Binary(BinaryOp.SUB, scalar, vector)).contains("vec2<f32>(2.0f) - vec2<f32>(1.0f)"));
        for (var intrinsic : List.of(Intrinsic.MIN, Intrinsic.MAX, Intrinsic.POW)) {
            var code = emit(new IntrinsicCall(intrinsic, List.of(vector, scalar)));
            assertTrue(code.contains("(vec2<f32>(1.0f), vec2<f32>(2.0f))"), code);
        }
        var clamp = emit(new IntrinsicCall(Intrinsic.CLAMP, List.of(vector, scalar, scalar)));
        assertTrue(clamp.contains("clamp(vec2<f32>(1.0f), vec2<f32>(2.0f), vec2<f32>(2.0f))"));
        var step = emit(new IntrinsicCall(Intrinsic.STEP, List.of(scalar, vector)));
        assertTrue(step.contains("step(vec2<f32>(2.0f), vec2<f32>(1.0f))"));
    }

    /// WGSL discard does not terminate control flow, so typed helpers and fragments emit a fallback return.
    @Test void discardEmitsReturn() {
        var helper = new ShaderFunction("clipOrOne", null, List.of(), FLOAT, List.of(), List.of(),
                List.of(new Stmt.If(new BoolLit(true), List.of(new Stmt.Discard()), List.of(new Stmt.Return(new FloatLit(1f))))));
        var code = WgslEmitter.emit(new ShaderModule("Test", List.of(), List.of(), List.of(), List.of(helper)));
        assertTrue(code.contains("discard;\n        return f32();"), code);
    }
}
