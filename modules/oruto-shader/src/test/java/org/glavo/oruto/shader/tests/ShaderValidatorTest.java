package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portable type, stage, scope, descriptor and layout constraints.
@NotNullByDefault
final class ShaderValidatorTest {
    /// A synthetic entry without externally visible results.
    private static ShaderFunction entry(ShaderStage stage, Stmt... body) {
        return new ShaderFunction("example", stage, List.of(), null, List.of(), List.of(), List.of(body));
    }

    /// Isolates instruction-level diagnostics from resource mapping.
    private static void check(ShaderFunction... functions) {
        ShaderValidator.validate(new ShaderModule("test", List.of(), List.of(), List.of(), List.of(functions)));
    }

    /// Uniform matrices use a full 16-byte column stride.
    @Test void std140() {
        var block = new UniformBlock("Params", 0, 0, 0, List.of(new UniformField("a", FLOAT),
                new UniformField("b", VEC2), new UniformField("c", VEC3),
                new UniformField("d", FLOAT), new UniformField("e", MAT3)));
        assertEquals(0, block.offsetBytes(0));
        assertEquals(8, block.offsetBytes(1));
        assertEquals(16, block.offsetBytes(2));
        assertEquals(28, block.offsetBytes(3));
        assertEquals(32, block.offsetBytes(4));
        assertEquals(80, block.sizeBytes());
        assertEquals(16, VEC3.std140Alignment());
        ShaderValidator.validate(new ShaderModule("t", List.of(block), List.of(), List.of(), List.of()));
    }

    /// Distinct HLSL register spaces do not permit overlapping Vulkan slots.
    @Test void bindings() {
        var source = new TextureBinding("source", 1, 2, 0, FLOAT);
        var other = new TextureBinding("other", 0, 3, 0, FLOAT);
        var sampler = new SamplerBinding("filter", 1, 2, 0);
        assertThrows(IllegalArgumentException.class, () -> ShaderValidator.validate(
                new ShaderModule("t", List.of(), List.of(source), List.of(sampler), List.of())));
        assertThrows(IllegalArgumentException.class, () -> ShaderValidator.validate(
                new ShaderModule("t", List.of(), List.of(source, other), List.of(), List.of())));
    }

    /// Unsupported conversions, branch leakage and invalid operands fail statically.
    @Test void scopesAndTypes() {
        var f = new FloatLit(1);
        var stage = ShaderStage.FRAGMENT;
        var temp = new VarDecl("temp", FLOAT, f);
        assertThrows(IllegalArgumentException.class, () -> check(entry(stage, new VarDecl("x", INT, f))));
        assertThrows(IllegalArgumentException.class, () -> check(entry(stage,
                new VarDecl("x", UVEC2, new Bitcast(UVEC2, f)))));
        assertThrows(IllegalArgumentException.class, () -> check(entry(stage,
                new VarDecl("x", FLOAT, new Binary(BinaryOp.ADD, f, new IntLit(1))))));
        assertThrows(IllegalArgumentException.class, () -> check(entry(stage,
                new If(new BoolLit(false), List.of(temp), List.of()), new Assign("temp", null, f))));
        assertThrows(IllegalArgumentException.class, () -> check(entry(stage, temp,
                new Assign("temp", "x", f))));
        check(entry(stage, new VarDecl("x", UINT, new Bitcast(UINT, f))));
    }

    /// Self-calls and transitive vertex discards are rejected.
    @Test void callsAndStages() {
        var call = new Call("shade", FLOAT, List.of());
        var recursive = new ShaderFunction("shade", null, List.of(), FLOAT, List.of(), List.of(),
                List.of(new Return(call)));
        assertThrows(IllegalArgumentException.class, () -> check(recursive));
        var kill = new ShaderFunction("shade", null, List.of(), FLOAT, List.of(), List.of(),
                List.of(new Discard()));
        var result = new VarDecl("value", FLOAT, call);
        assertThrows(IllegalArgumentException.class, () -> check(entry(ShaderStage.VERTEX, new Discard())));
        assertThrows(IllegalArgumentException.class, () -> check(entry(ShaderStage.VERTEX, result), kill));
        check(entry(ShaderStage.FRAGMENT, result), kill);
    }
}
