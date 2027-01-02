package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.shader.emit.DXBCOpcode.*;
import static org.glavo.oruto.shader.emit.DXBCOperand.*;
import static org.glavo.oruto.shader.emit.DXBCProgram.*;
import static org.glavo.oruto.shader.ir.ShaderType.*;

/// Lowers a validated entry and its reachable helpers to a standalone SM 5.0 container.
@NotNullByDefault
public final class DXBCEmitter {
    /// Selected stage interface.
    private final ShaderFunction entry;
    /// Inline definitions indexed by source name.
    private final Map<String, ShaderFunction> functions = new HashMap<>();
    /// Token stream for this entry.
    private final DXBCProgram code = new DXBCProgram();

    /// Isolates the call graph and register file for each emission.
    private DXBCEmitter(@Unmodifiable List<ShaderFunction> reachable) {
        entry = reachable.getLast();
        for (var function : reachable) functions.put(function.name(), function);
    }

    /// Emits a fresh little-endian vs_5_0, ps_5_0, or cs_5_0 binary.
    public static byte[] emit(ShaderModule module, String entryName) {
        return new DXBCEmitter(ShaderValidator.reachable(module, entryName)).compile();
    }

    /// Initializes outputs that can be bypassed by a conditional write or early exit.
    private byte[] compile() {
        for (var output : entry.outputs()) {
            boolean written = false;
            for (var stmt : entry.body()) {
                if (stmt instanceof StageOutputWrite w && w.output().equals(output)) {
                    written = true;
                    break;
                }
                if (returns(stmt)) break;
            }
            if (!written) code.emit(MOV, output(output), mask(output.type()), literal(0));
        }
        new Frame(null, null).block(entry.body());
        if (entry.body().isEmpty() || !(entry.body().getLast() instanceof Return)) code.control(RET);
        return code.finish(entry);
    }

    /// Stage outputs are write-only.
    private DXBCOperand output(StageOutput port) {
        return register(OUTPUT, outputRegister(entry, port), 0, 0, width(port.type()));
    }

    /// Reserves a temporary group until its last use.
    private DXBCOperand temp(ShaderType type) { return code.temps.allocate(type); }

    /// Copies columns independently, preserving the IR's column-major layout.
    private void copy(DXBCOperand dst, DXBCOperand src, ShaderType type) {
        for (int i = 0; i < (type.isMatrix() ? width(type) : 1); i++) {
            code.emit(MOV, dst.column(i), mask(type), src.column(i));
        }
    }

    /// Broadcasts the same scalar to every column.
    private void fill(DXBCOperand dst, DXBCOperand scalar, ShaderType type) {
        for (int i = 0; i < (type.isMatrix() ? width(type) : 1); i++) {
            code.emit(MOV, dst.column(i), mask(type), scalar);
        }
    }

    /// Whether a statement may return from the current function.
    private static boolean returns(Stmt stmt) {
        return switch (stmt) {
            case Return _ -> true;
            case If branch -> branch.thenBody().stream().anyMatch(DXBCEmitter::returns)
                    || branch.elseBody().stream().anyMatch(DXBCEmitter::returns);
            case ForRange loop -> loop.body().stream().anyMatch(DXBCEmitter::returns);
            default -> false;
        };
    }

    /// Balanced terminal branches can write directly to the result without an exit flag.
    private static boolean earlyReturn(List<Stmt> body) {
        for (int i = 0; i < body.size(); i++) {
            var stmt = body.get(i);
            if (i + 1 < body.size() || stmt instanceof ForRange) {
                if (returns(stmt)) return true;
            } else if (stmt instanceof If branch && (earlyReturn(branch.thenBody()) || earlyReturn(branch.elseBody()))) {
                return true;
            }
        }
        return false;
    }

    /// One inlined invocation, with private mutable parameter and local storage.
    @NotNullByDefault
    private final class Frame {
        /// Active lexical bindings.
        private final Map<String, DXBCOperand> locals = new HashMap<>();
        /// Return storage, absent for the entry point.
        private final @Nullable DXBCOperand result;
        /// Set on early exit from an inlined helper.
        private final @Nullable DXBCOperand flag;

        /// Shares only the instruction stream with the caller.
        Frame(@Nullable DXBCOperand result, @Nullable DXBCOperand flag) {
            this.result = result;
            this.flag = flag;
        }

        /// Scopes local bindings and guards continuations after possible helper returns.
        private void block(List<Stmt> body) {
            int guards = 0;
            for (int i = 0; i < body.size(); i++) {
                var stmt = body.get(i);
                if (stmt instanceof VarDecl d) {
                    var dst = temp(d.type());
                    if (d.init() == null) fill(dst, literal(0), d.type());
                    else copy(dst, expr(d.init()), d.type());
                    locals.put(d.name(), dst);
                } else {
                    statement(stmt);
                }
                if (flag != null && i + 1 < body.size() && returns(stmt)) {
                    code.test(IF, 0, flag);
                    guards++;
                }
            }
            while (guards-- > 0) code.control(ENDIF);
            for (var stmt : body) if (stmt instanceof VarDecl d) locals.remove(d.name());
        }

        /// Emits structured statements. Entry returns may exit directly.
        private void statement(Stmt stmt) {
            switch (stmt) {
                case VarDecl _ -> throw new AssertionError();
                case Assign a -> {
                    var dst = locals.get(a.targetName());
                    if (a.value() instanceof Construct c && c.type().isMatrix() && c.args().size() == 1
                            && c.args().getFirst().type().isScalar()) {
                        fill(dst, expr(c.args().getFirst()), c.type());
                        break;
                    }
                    var src = expr(a.value());
                    if (a.swizzle() == null) copy(dst, src, a.value().type());
                    else {
                        int mask = 0, lanes = src.lane(0) * 0x55;
                        for (int i = 0; i < a.swizzle().length(); i++) {
                            int lane = "xyzwrgba".indexOf(a.swizzle().charAt(i)) % 4;
                            mask |= 1 << lane;
                            lanes ^= (src.lane(0) ^ src.lane(i)) << (2 * lane);
                        }
                        code.emit(MOV, dst, mask, src.shuffle(lanes));
                    }
                }
                case StageOutputWrite w -> copy(output(w.output()), expr(w.value()), w.output().type());
                case Return r -> {
                    if (result == null) code.control(RET);
                    else {
                        var value = Objects.requireNonNull(r.value());
                        copy(result, expr(value), value.type());
                        if (flag != null) code.emit(MOV, flag, 1, literal(-1));
                    }
                }
                case Discard _ -> code.test(DISCARD, NZ, literal(-1));
                case StorageBufferStore s -> {
                    var idx = expr(s.index());
                    var val = expr(s.value());
                    var type = s.buffer().elementType();
                    int cols = type.isMatrix() ? width(type) : 1;
                    int colStride = s.buffer().columnStrideBytes();
                    int m = mask(type);
                    for (int col = 0; col < cols; col++) {
                        code.storeStructured(s.buffer(), idx, col * colStride, m, val.column(col));
                    }
                }
                case StorageTextureStore s -> code.storeUavTyped(s.texture(), expr(s.coord()), expr(s.value()));
                case WorkgroupBarrier _ -> code.sync();
                case If branch -> {
                    code.test(IF, NZ, expr(branch.condition()));
                    block(branch.thenBody());
                    if (!branch.elseBody().isEmpty()) {
                        code.control(ELSE);
                        block(branch.elseBody());
                    }
                    code.control(ENDIF);
                }
                case ForRange loop -> {
                    var counter = temp(INT);
                    locals.put(loop.loopVar(), counter);
                    code.emit(MOV, counter, 1, literal(loop.startInclusive()));
                    code.control(LOOP);
                    var done = temp(BOOL);
                    code.emit(IGE, done, 1, counter, literal(loop.endExclusive()));
                    code.test(BREAKC, NZ, done);
                    block(loop.body());
                    if (flag != null && returns(loop)) code.test(BREAKC, NZ, flag);
                    code.emit(IADD, counter, 1, counter, literal(1));
                    code.control(ENDLOOP);
                    locals.remove(loop.loopVar());
                }
            }
        }

        /// Determines whether an argument needs private writable storage.
        private boolean assigns(List<Stmt> body, String name) {
            for (var stmt : body) {
                if (switch (stmt) {
                    case Assign a -> a.targetName().equals(name);
                    case If branch -> assigns(branch.thenBody(), name) || assigns(branch.elseBody(), name);
                    case ForRange loop -> assigns(loop.body(), name);
                    default -> false;
                }) return true;
            }
            return false;
        }

        /// Copies mutable arguments before entering the callee so assignments cannot alias the caller.
        private void inline(Call call, DXBCOperand dst) {
            var function = functions.get(call.functionName());
            @Nullable var returned = earlyReturn(function.body()) ? temp(BOOL) : null;
            if (returned != null) code.emit(MOV, returned, 1, literal(0));
            var callee = new Frame(dst, returned);
            for (int i = 0; i < call.args().size(); i++) {
                var param = function.parameters().get(i);
                var value = expr(call.args().get(i));
                if (assigns(function.body(), param.name())) {
                    var storage = temp(param.type());
                    copy(storage, value, param.type());
                    value = storage;
                }
                callee.locals.put(param.name(), value);
            }
            callee.block(function.body());
        }

        /// Direct sources and swizzles need no temporary.
        private DXBCOperand expr(Expr e) {
            switch (e) {
                case BoolLit b -> { return literal(b.value() ? -1 : 0); }
                case IntLit i -> { return literal(i.value()); }
                case UintLit u -> { return literal(u.value()); }
                case FloatLit f -> { return literal(Float.floatToRawIntBits(f.value())); }
                case VarRef v -> { return locals.get(v.name()); }
                case StageInputRef in -> {
                    var builtIn = in.input().builtIn();
                    if (builtIn != null && entry.stage() == ShaderStage.COMPUTE) {
                        code.computeBuiltIns.add(builtIn);
                        int file = switch (builtIn) {
                            case GLOBAL_INVOCATION_ID -> THREAD_ID;
                            case WORKGROUP_ID -> GROUP_ID;
                            case LOCAL_INVOCATION_ID -> LOCAL_THREAD_ID;
                            case LOCAL_INVOCATION_INDEX -> GROUP_INDEX;
                            default -> throw new IllegalArgumentException("Unexpected compute built-in: " + builtIn);
                        };
                        return register(file, 0, 0, 0, width(in.type()));
                    }
                    return register(INPUT, entry.inputs().indexOf(in.input()), 0, 0, width(in.type()));
                }
                case UniformFieldRef u -> {
                    code.buffers.add(u.block());
                    int offset = u.block().offsetBytes(u.block().fields().indexOf(u.field()));
                    var source = register(BUFFER, u.block().hlslRegister(), offset / 16, offset / 4 % 4, width(u.type()));
                    if (!u.type().isBool()) return source;
                    var dst = temp(u.type());
                    code.emit(INE, dst, mask(u.type()), source, literal(0));
                    return dst;
                }
                case Swizzle s -> { return expr(s.value()).select(s.mask()); }
                case Unary u when u.type().isFloat() -> { return expr(u.value()).neg(); }
                case IntrinsicCall c when c.op() == Intrinsic.ABS && c.type().isFloat() -> {
                    return expr(c.args().getFirst()).abs();
                }
                case Bitcast b -> {
                    var src = expr(b.value());
                    if (src.modifier() == 0) return src;
                    // Apply floating modifiers before a consumer interprets the bits as integers.
                    var dst = temp(b.type());
                    code.emit(MOV, dst, mask(b.type()), src);
                    return dst;
                }
                case Cast c when c.type() == c.value().type()
                        || !c.type().isFloat() && !c.value().type().isFloat() -> { return expr(c.value()); }
                case Construct c when !c.type().isMatrix() && c.args().size() == 1 -> {
                    return expr(c.args().getFirst());
                }
                default -> {}
            }
            var dst = temp(e.type());
            int mask = mask(e.type());
            switch (e) {
                case Construct c -> construct(c, dst);
                case Cast c -> {
                    var op = c.type().isFloat() ? c.value().type().isSignedInt() ? ITOF : UTOF
                            : c.type().isSignedInt() ? FTOI : FTOU;
                    code.emit(op, dst, mask, expr(c.value()));
                }
                case Unary u -> code.emit(u.op() == UnaryOp.NEG ? INEG : NOT, dst, mask, expr(u.value()));
                case Binary b -> binary(b, dst, 0);
                case Select s -> code.emit(MOVC, dst, mask, expr(s.condition()), expr(s.whenTrue()), expr(s.whenFalse()));
                case IntrinsicCall c -> intrinsic(c, dst);
                case TexDimensions t -> code.texture(RESINFO, dst, t.texture(), literal(0));
                case TexLoad t -> {
                    var coord = temp(IVEC3);
                    code.emit(MOV, coord, 3, expr(t.coord()));
                    code.emit(MOV, coord, 4, literal(0));
                    // SM 5 ld reads the mip level from w. Use zero for both z and w.
                    code.texture(LD, dst, t.texture(), coord.select("xyzz"));
                }
                case TexSampleLod t -> {
                    code.samplers.add(t.sampler());
                    var sampler = register(SAMPLER, t.sampler().hlslRegister(), 0, 0, 1);
                    code.texture(SAMPLE_L, dst, t.texture(), expr(t.uv()), sampler, expr(t.lod()));
                }
                case TexSampleCompare t -> {
                    code.samplers.add(t.sampler());
                    var sampler = register(SAMPLER, t.sampler().hlslRegister(), 0, 0, 1);
                    code.textureCompare(dst, t.texture(), expr(t.uv()), sampler, expr(t.refDepth()));
                }
                case StorageBufferLoad s -> {
                    var idx = expr(s.index());
                    var type = s.buffer().elementType();
                    int cols = type.isMatrix() ? width(type) : 1;
                    int colStride = s.buffer().columnStrideBytes();
                    for (int col = 0; col < cols; col++) {
                        code.loadStructured(s.buffer(), dst.column(col), idx, col * colStride, mask);
                    }
                }
                case Call c -> inline(c, dst);
                default -> throw new AssertionError(e);
            }
            return dst;
        }

        /// Packs consecutive argument lanes, even when an argument spans two matrix columns.
        private void construct(Construct c, DXBCOperand dst) {
            int width = width(c.type()), cursor = 0;
            if (c.args().size() == 1 && c.args().getFirst().type().isScalar()) {
                fill(dst, expr(c.args().getFirst()), c.type());
                return;
            }
            for (var arg : c.args()) {
                var src = expr(arg);
                for (int i = 0; i < arg.type().componentCount();) {
                    int first = cursor % width;
                    int count = Math.min(width - first, arg.type().componentCount() - i);
                    int lanes = src.lane(0) * 0x55;
                    for (int j = 0; j < count; j++) lanes ^= (src.lane(0) ^ src.lane(i + j)) << (2 * (first + j));
                    code.emit(MOV, dst.column(cursor / width), ((1 << count) - 1) << first, src.shuffle(lanes));
                    cursor += count;
                    i += count;
                }
            }
        }

        /// Selects signed, unsigned or floating operations after implicit scalar expansion.
        private void binary(Binary b, DXBCOperand dst, int flags) {
            int mask = mask(b.type());
            boolean fp = b.left().type().isFloat(), signed = b.left().type().isSignedInt();
            if (fp && b.op() == BinaryOp.ADD && b.left() instanceof Binary product && product.op() == BinaryOp.MUL) {
                code.emit(MAD, flags, dst, mask, expr(product.left()), expr(product.right()), expr(b.right()));
                return;
            }
            var a = expr(b.left());
            var r = expr(b.right());
            switch (b.op()) {
                case SUB -> {
                    if (fp) code.emit(ADD, flags, dst, mask, a, r.neg());
                    else {
                        code.emit(INEG, dst, mask, r);
                        code.emit(IADD, dst, mask, a, dst);
                    }
                }
                case DIV, MOD -> {
                    boolean remainder = b.op() == BinaryOp.MOD;
                    if (fp) {
                        code.emit(DIV, remainder ? 0 : flags, dst, mask, a, r);
                        if (remainder) {
                            // OpFRem truncates the quotient toward zero, including for negative dividends.
                            code.emit(ROUND_Z, dst, mask, dst);
                            code.emit(MAD, flags, dst, mask, dst, r.neg(), a);
                        }
                    } else if (signed) signedDivide(b.type(), dst, a, r, remainder);
                    else if (remainder) code.remainder(dst, mask, a, r);
                    else code.emit(UDIV, dst, mask, a, r);
                }
                default -> {
                    var op = switch (b.op()) {
                        case ADD -> fp ? ADD : IADD;
                        case MUL -> fp ? MUL : IMUL;
                        case SHL -> ISHL;
                        case SHR -> signed ? ISHR : USHR;
                        case BIT_OR, OR -> OR;
                        case BIT_AND, AND -> AND;
                        case BIT_XOR -> XOR;
                        case EQ -> fp ? EQ : IEQ;
                        case NE -> fp ? NE : INE;
                        case LT, GT -> fp ? LT : signed ? ILT : ULT;
                        case LE, GE -> fp ? GE : signed ? IGE : UGE;
                        default -> throw new AssertionError();
                    };
                    if (b.op() == BinaryOp.LE || b.op() == BinaryOp.GT) code.emit(op, flags, dst, mask, r, a);
                    else code.emit(op, flags, dst, mask, a, r);
                }
            }
        }

        /// Divides unsigned magnitudes and restores the quotient or dividend sign.
        private void signedDivide(ShaderType type, DXBCOperand dst, DXBCOperand a, DXBCOperand b, boolean remainder) {
            int mask = mask(type);
            var sign = temp(type);
            var divisor = temp(type);
            code.emit(INEG, dst, mask, a);
            code.emit(IMAX, dst, mask, a, dst);
            code.emit(INEG, divisor, mask, b);
            code.emit(IMAX, divisor, mask, b, divisor);
            if (remainder) {
                code.emit(ILT, sign, mask, a, literal(0));
                code.remainder(dst, mask, dst, divisor);
            } else {
                code.emit(XOR, sign, mask, a, b);
                code.emit(ILT, sign, mask, sign, literal(0));
                code.emit(UDIV, dst, mask, dst, divisor);
            }
            code.emit(INEG, divisor, mask, dst);
            code.emit(MOVC, dst, mask, sign, divisor, dst);
        }

        /// Lowers reductions, scalar broadcasts and component-wise math.
        private void intrinsic(IntrinsicCall c, DXBCOperand dst) {
            var args = c.args();
            var first = args.getFirst();
            if (c.op() == Intrinsic.SATURATE && first instanceof Binary b) {
                binary(b, dst, SAT);
                return;
            }
            var type = c.type();
            int mask = mask(type);
            var a = expr(first);
            var min = type.isFloat() ? MIN : type.isSignedInt() ? IMIN : UMIN;
            var max = type.isFloat() ? MAX : type.isSignedInt() ? IMAX : UMAX;
            switch (c.op()) {
                case ABS -> {
                    code.emit(INEG, dst, mask, a);
                    code.emit(IMAX, dst, mask, a, dst);
                }
                case MIN, MAX -> code.emit(c.op() == Intrinsic.MIN ? min : max, dst, mask, a, expr(args.get(1)));
                case CLAMP -> {
                    code.emit(max, dst, mask, a, expr(args.get(1)));
                    code.emit(min, dst, mask, dst, expr(args.get(2)));
                }
                case SATURATE -> code.emit(MOV, SAT, dst, mask, a);
                case MIX -> {
                    code.emit(ADD, dst, mask, expr(args.get(1)), a.neg());
                    code.emit(MAD, dst, mask, dst, expr(args.get(2)), a);
                }
                case STEP -> {
                    code.emit(GE, dst, mask, expr(args.get(1)), a);
                    code.emit(AND, dst, mask, dst, literal(0x3f800000));
                }
                case FLOOR -> code.emit(ROUND_NI, dst, mask, a);
                case CEIL -> code.emit(ROUND_PI, dst, mask, a);
                case FRACT -> code.emit(FRC, dst, mask, a);
                case SQRT -> code.emit(SQRT, dst, mask, a);
                case FWIDTH -> {
                    var dy = temp(type);
                    code.emit(DERIV_RTX_COARSE, dst, mask, a);
                    code.emit(DERIV_RTY_COARSE, dy, mask, a);
                    code.emit(ADD, dst, mask, dst.abs(), dy.abs());
                }
                case POW -> {
                    code.emit(LOG, dst, mask, a.abs());
                    code.emit(MUL, dst, mask, dst, expr(args.get(1)));
                    code.emit(EXP, dst, mask, dst);
                }
                case DOT, LENGTH -> {
                    int n = width(first.type());
                    if (n == 1) code.emit(MOV, dst, 1, a.abs());
                    else {
                        var op = n == 2 ? DP2 : n == 3 ? DP3 : DP4;
                        code.emit(op, dst, 1, a, c.op() == Intrinsic.LENGTH ? a : expr(args.get(1)));
                        if (c.op() == Intrinsic.LENGTH) code.emit(SQRT, dst, 1, dst);
                    }
                }
                case ALL, ANY -> {
                    for (int i = 1; i < width(first.type()); i++) {
                        code.emit(c.op() == Intrinsic.ALL ? AND : OR, dst, 1, i == 1 ? a.scalar(0) : dst, a.scalar(i));
                    }
                }
            }
        }
    }
}
