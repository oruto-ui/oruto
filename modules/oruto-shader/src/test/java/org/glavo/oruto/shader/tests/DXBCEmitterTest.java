package org.glavo.oruto.shader.tests;

import org.glavo.oruto.shader.emit.DXBCEmitter;
import org.glavo.oruto.shader.emit.DXBCVerifier;
import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import org.glavo.oruto.shader.ui.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.junit.jupiter.api.Assertions.*;

/// SM 5 compiler coverage independent of native drivers.
@NotNullByDefault
final class DXBCEmitterTest {
    /// Both stage profiles, dual-source targets and the fullscreen blit are deterministic.
    @Test void builtIns() {
        int count = 0;
        for (var module : List.of(OrutoUIShaders.module(), Oruto3DShaders.module(), OrutoBlitShaders.module())) {
            for (var function : module.functions()) {
                if (function.stage() == null) continue;
                byte[] bytes = DXBCEmitter.emit(module, function.name());
                DXBCVerifier.verifyEntry(bytes, function.stage());
                assertArrayEquals(bytes, DXBCEmitter.emit(module, function.name()));
                var ops = instructions(bytes);
                assertTrue(ops.get(104) <= 32, function.name());
                count++;
            }
        }
        assertEquals(30, count);
    }

    /// Indexes the first operand of each opcode independently of the verifier.
    private static Map<Integer, Integer> instructions(byte @Unmodifiable [] bytes) {
        var words = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer();
        int start = words.get(10) / 4 + 2;
        var result = new HashMap<Integer, Integer>();
        for (int i = start + 2; i < start + words.get(start + 1); i += words.get(i) >>> 24 & 127) {
            int length = words.get(i) >>> 24 & 127;
            assertTrue(length > 0);
            if ((words.get(i) & 2047) == 45) {
                // ld of a base-level Texture2D must use the zero lane for the mip in w.
                assertEquals(0xa4, words.get(i + 5) >>> 4 & 255, "Expected xyzz load address");
            }
            result.put(words.get(i) & 2047, length > 1 ? words.get(i + 1) : 0);
        }
        return result;
    }

    /// Retains a typed expression as a separate statement.
    private static void evaluate(List<Stmt> body, Expr value) {
        body.add(new VarDecl("v" + body.size(), value.type(), value));
    }

    /// Exercises all arithmetic shapes and all intrinsic arities.
    private static void arithmetic(List<Stmt> body) {
        var f = new FloatLit(-3.5f);
        var i = new IntLit(-7);
        var u = new UintLit(-1);
        var b = new BoolLit(true);
        var vec = new Construct(VEC3, List.of(f));
        var flags = new Construct(BVEC3, List.of(b));
        for (var op : BinaryOp.values()) {
            switch (op) {
                case AND, OR -> evaluate(body, new Binary(op, flags, b));
                default -> {
                    evaluate(body, new Binary(op, i, new Construct(IVEC3, List.of(new IntLit(2)))));
                    evaluate(body, new Binary(op, new Construct(UVEC3, List.of(u)), new UintLit(2)));
                    switch (op) {
                        case BIT_AND, BIT_OR, BIT_XOR, SHR, SHL -> {}
                        default -> evaluate(body, new Binary(op, vec, new FloatLit(2f)));
                    }
                }
            }
        }
        for (var op : Intrinsic.values()) {
            List<Expr> args = switch (op) {
                case ALL, ANY -> List.of(flags);
                case DOT -> List.of(vec, vec);
                case CLAMP, MIX -> List.of(vec, f, f);
                case MIN, MAX, POW, STEP -> List.of(vec, f);
                default -> List.of(vec);
            };
            evaluate(body, new IntrinsicCall(op, args));
        }
        for (var arg : List.<Expr>of(i, u)) evaluate(body, new IntrinsicCall(Intrinsic.CLAMP, List.of(arg, arg, arg)));
        evaluate(body, new IntrinsicCall(Intrinsic.ABS, List.of(i)));
        evaluate(body, new IntrinsicCall(Intrinsic.LENGTH, List.of(f)));
        evaluate(body, new Unary(UnaryOp.NEG, vec));
        evaluate(body, new Unary(UnaryOp.NEG, i));
        evaluate(body, new Unary(UnaryOp.NOT, flags));
        evaluate(body, new Unary(UnaryOp.BIT_NOT, u));
        evaluate(body, new Select(flags, vec, vec));
        evaluate(body, new Bitcast(UINT, new Unary(UnaryOp.NEG, new VarRef("scalar", FLOAT))));
        for (var src : List.<Expr>of(i, u, f)) {
            for (var type : List.of(INT, UINT, FLOAT)) evaluate(body, new Cast(type, src));
        }
    }

    /// Nested returns, mutable arguments, every matrix width and sparse resource files.
    static ShaderModule synthetic() {
        var builder = ShaderModule.builder("Synthetic");
        var fields = List.of(new UniformField("small", MAT2), new UniformField("medium", MAT3),
                new UniformField("large", MAT4), new UniformField("pad", FLOAT), new UniformField("value", FLOAT));
        var block = new UniformBlock("Params", 0, 0, 4, fields);
        builder.uniform(block);
        var body = new ArrayList<Stmt>();
        body.add(new VarDecl("scalar", FLOAT, new UniformFieldRef(block, fields.getLast())));
        arithmetic(body);
        for (var field : fields.subList(0, 3)) {
            var type = field.type();
            var arg = new VarRef("arg", type);
            var cond = new Binary(BinaryOp.LT, new VarRef("i", INT), new IntLit(2));
            var helper = new ShaderFunction(field.name(), null, List.of(new Parameter("arg", type)), type,
                    List.of(), List.of(), List.of(
                    new ForRange("i", 0, 3, List.of(new ForRange("j", 0, 2, List.of(
                            new If(cond, List.of(new Return(arg)), List.of(new Assign("arg", null,
                                    new Construct(type, List.of(new FloatLit(1)))))))))),
                    new Return(new UniformFieldRef(block, field))));
            builder.function(helper);
            var args = new ArrayList<Expr>();
            for (int n = type.componentCount(); n > 0; n -= 4) {
                args.add(new Construct(vector(FLOAT, Math.min(n, 4)), List.of(new FloatLit(n))));
            }
            evaluate(body, new Call(helper.name(), type, List.of(new Construct(type, args))));
        }
        for (var type : List.of(INT, UINT, FLOAT)) {
            var texture = new TextureBinding("tex" + type, 1, type.ordinal(), type.ordinal() + 4, type);
            builder.texture(texture);
            evaluate(body, new TexLoad(texture, new Construct(IVEC2, List.of(new IntLit(1)))));
            evaluate(body, new TexDimensions(texture));
        }
        var out = new StageOutput("color", VEC4, ShaderBuiltIn.FRAG_COLOR, 0, "SV_Target", 0, false, false);
        body.add(new VarDecl("color", VEC4, null));
        body.add(new Assign("color", "yx", new Swizzle(new VarRef("color", VEC4), "rg")));
        body.add(new If(new BoolLit(true), List.of(new StageOutputWrite(out, new VarRef("color", VEC4))),
                List.of(new Discard())));
        return builder.function(new ShaderFunction("pixel", ShaderStage.FRAGMENT, List.of(), null,
                List.of(), List.of(out), body)).build();
    }

    /// Verifies signed division, conversion, control and texture instruction selection.
    @Test void fullSubset() {
        var module = synthetic();
        byte[] bytes = DXBCEmitter.emit(module, "pixel");
        DXBCVerifier.verifyEntry(bytes, ShaderStage.FRAGMENT);
        assertArrayEquals(bytes, DXBCEmitter.emit(module, "pixel"));
        var ops = instructions(bytes);
        assertTrue(ops.keySet().containsAll(List.of(3, 13, 18, 21, 22, 27, 28, 38, 43, 45, 48, 55, 61, 67, 78, 86)));
        assertTrue(ops.get(104) <= 16);
        assertThrows(IllegalArgumentException.class, () -> DXBCEmitter.emit(module, "small"));
    }
}
