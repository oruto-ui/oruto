package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.shader.ir.ShaderType.*;

/// Standalone SPIR-V 1.3 modules for Vulkan 1.1, one entry point per module.
@NotNullByDefault
public final class SPIRVEmitter {
    /// Instruction stream in little-endian word order.
    @NotNullByDefault
    private static final class Section extends ByteArrayOutputStream {
        /// Appends a little-endian word.
        void word(int value) {
            write(value);
            write(value >>> 8);
            write(value >>> 16);
            write(value >>> 24);
        }

        /// Encodes a complete instruction including its word count.
        void op(int opcode, int... operands) {
            if (operands.length >= 65535) throw new IllegalArgumentException("Instruction too large");
            word((operands.length + 1) << 16 | opcode);
            for (int operand : operands) word(operand);
        }

        /// Appends a completed section.
        void append(Section section) { write(section.buf, 0, section.count); }
    }

    /// Encodes a null-terminated literal string with word padding.
    private static int[] literal(String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        int[] result = new int[bytes.length / 4 + 1];
        for (int i = 0; i < bytes.length; i++) result[i / 4] |= (bytes[i] & 255) << (8 * (i % 4));
        return result;
    }

    /// Concatenates a fixed prefix and a variadic operand list.
    private static int[] concat(int[] prefix, int... tail) {
        int[] result = Arrays.copyOf(prefix, prefix.length + tail.length);
        System.arraycopy(tail, 0, result, prefix.length, tail.length);
        return result;
    }

    /// First available result ID.
    private int next = 1;
    /// Imported GLSL.std.450 instruction set.
    private final int glsl = next++;
    /// Debug records.
    private final Section names = new Section();
    /// Resource and stage decorations.
    private final Section annotations = new Section();
    /// Dependency-ordered global declarations.
    private final Section globals = new Section();
    /// Completed functions.
    private final Section functions = new Section();
    /// Structural intern table for types and constants.
    private final Map<String, Integer> interned = new HashMap<>();
    /// IDs for entries and reachable helper functions in first-use order.
    private final Map<String, Integer> ids = new LinkedHashMap<>();
    /// Storage-class Input pointers.
    private final Map<String, Integer> inputs = new LinkedHashMap<>();
    /// Storage-class Output pointers.
    private final Map<String, Integer> outputs = new LinkedHashMap<>();
    /// Descriptor variables, indexed by resource name.
    private final Map<String, Integer> resources = new HashMap<>();
    /// Loaded image and sampler types.
    private final Map<String, Integer> opaqueTypes = new HashMap<>();
    /// ImageQuery capability is only needed for dimension queries.
    private boolean imageQuery;
    /// Active local variable bindings.
    private Map<String, Integer> locals = new HashMap<>();
    /// Value types of mutable variables.
    private Map<String, ShaderType> localTypes = new HashMap<>();
    /// Hoisted function-scope variables.
    private final Section declarations = new Section();
    /// Executable body of the active function.
    private final Section code = new Section();

    /// Isolates result IDs between invocations.
    private SPIRVEmitter() {}

    /// Interns declarations using all operands except the result ID.
    private int declare(int opcode, int... args) {
        return interned.computeIfAbsent(opcode + Arrays.toString(args), _ -> {
            int id = next++;
            globals.op(opcode, concat(new int[]{id}, args));
            return id;
        });
    }

    /// Encodes scalar, vector and column-major matrix types.
    private int type(@Nullable ShaderType t) {
        return switch (t) {
            case null -> declare(19);
            case BOOL -> declare(20);
            case INT, UINT -> declare(21, 32, t == INT ? 1 : 0);
            case FLOAT -> declare(22, 32);
            case MAT2 -> declare(24, type(VEC2), 2);
            case MAT3 -> declare(24, type(VEC3), 3);
            case MAT4 -> declare(24, type(VEC4), 4);
            default -> declare(23, type(t.componentType()), t.componentCount());
        };
    }

    /// Interns bit-exact constants including negative zero.
    private int constant(ShaderType t, int bits) {
        int type = type(t);
        return interned.computeIfAbsent("constant:" + type + ":" + bits, _ -> {
            int id = next++;
            if (t == BOOL) globals.op(bits == 0 ? 42 : 41, type, id);
            else globals.op(43, type, id, bits);
            return id;
        });
    }

    /// Allocates a named global variable.
    private int variable(String name, int storage, int valueType) {
        int id = next++;
        globals.op(59, declare(32, storage, valueType), id, storage);
        names.op(5, concat(new int[]{id}, literal(name)));
        return id;
    }

    /// Declares a resource and binds its descriptor slot.
    private void resource(String name, int set, int binding, int storage, int valueType) {
        int id = variable(name, storage, valueType);
        resources.put(name, id);
        if (storage == 0) opaqueTypes.put(name, valueType);
        annotations.op(71, id, 34, set);
        annotations.op(71, id, 33, binding);
    }

    /// Defines an interface variable.
    private void io(int storage, String name, ShaderType t, @Nullable ShaderBuiltIn builtin, int location, boolean flat, int blendIndex) {
        int id = variable(name, storage, type(t));
        (storage == 1 ? inputs : outputs).put(name, id);
        switch (builtin) {
            case VERTEX_INDEX -> annotations.op(71, id, 11, 42);
            case POSITION -> annotations.op(71, id, 11, 0);
            case FRAG_COORD -> annotations.op(71, id, 11, 15);
            case GLOBAL_INVOCATION_ID -> annotations.op(71, id, 11, 28);
            case LOCAL_INVOCATION_ID -> annotations.op(71, id, 11, 27);
            case WORKGROUP_ID -> annotations.op(71, id, 11, 26);
            case LOCAL_INVOCATION_INDEX -> annotations.op(71, id, 11, 29);
            case FRAG_COLOR -> {
                annotations.op(71, id, 30, 0);
                if (blendIndex != 0) annotations.op(71, id, 32, blendIndex);
            }
            case null -> {
                annotations.op(71, id, 30, location);
                if (flat) annotations.op(71, id, 14);
            }
        }
    }

    /// Reserves the ID of a reachable function.
    private int functionId(String name) {
        return ids.computeIfAbsent(name, _ -> {
            int id = next++;
            names.op(5, concat(new int[]{id}, literal(name)));
            return id;
        });
    }

    /// Emits an instruction yielding a typed SSA result.
    private int result(int opcode, int resultType, int... args) {
        int id = next++;
        code.op(opcode, concat(new int[]{resultType, id}, args));
        return id;
    }

    /// Hoists local storage while keeping initialization at the source statement.
    private int local(String name, ShaderType t) {
        int id = next++;
        declarations.op(59, declare(32, 7, type(t)), id, 7);
        locals.put(name, id);
        localTypes.put(name, t);
        return id;
    }

    /// Emits a vector splat when a scalar is used as a component-wise operand.
    private int splat(int scalar, ShaderType vector) {
        if (!vector.isVector()) return scalar;
        int[] components = new int[vector.componentCount()];
        Arrays.fill(components, scalar);
        return result(80, type(vector), components);
    }

    /// Emits a validated module with a single named entry point.
    public static byte[] emit(ShaderModule module, String entryName) {
        var reachable = ShaderValidator.reachable(module, entryName);
        return new SPIRVEmitter().build(module, reachable);
    }

    /// Represents boolean uniform storage by 32-bit unsigned words.
    private static ShaderType storage(ShaderType t) {
        return t.isBool() ? vector(UINT, t.componentCount()) : t;
    }

    /// Emits an independent, block-decorated struct per uniform binding.
    private void uniform(UniformBlock block) {
        int id = next++;
        int[] fields = new int[block.fields().size()];
        annotations.op(71, id, 2);
        for (int i = 0; i < fields.length; i++) {
            ShaderType t = block.fields().get(i).type();
            fields[i] = type(storage(t));
            annotations.op(72, id, i, 35, block.offsetBytes(i));
            if (t.isMatrix()) {
                annotations.op(72, id, i, 5);
                annotations.op(72, id, i, 7, 16);
            }
        }
        globals.op(30, concat(new int[]{id}, fields));
        resource(block.name(), block.set(), block.binding(), 2, id);
    }

    /// Emits an independent, block-decorated struct containing a runtime array for a storage buffer.
    private void storageBuffer(StorageBufferBinding sb) {
        int arrayId = next++;
        globals.op(29, arrayId, type(sb.elementType()));
        annotations.op(71, arrayId, 6, sb.strideBytes());
        int structId = next++;
        annotations.op(71, structId, 2);
        annotations.op(72, structId, 0, 35, 0);
        if (!sb.writable()) annotations.op(72, structId, 0, 24);
        if (sb.elementType().isMatrix()) {
            annotations.op(72, structId, 0, 5);
            annotations.op(72, structId, 0, 7, sb.columnStrideBytes());
        }
        globals.op(30, structId, arrayId);
        resource(sb.name(), sb.set(), sb.binding(), 12, structId);
    }

    /// Maps a storage texture scalar component type to its explicit SPIR-V image format.
    private static int storageImageFormat(ShaderType componentType) {
        return switch (componentType) {
            case FLOAT -> 4;  // Rgba8
            case INT -> 21;   // Rgba32i
            case UINT -> 30;  // Rgba32ui
            default -> throw new IllegalArgumentException("Unsupported storage image type: " + componentType);
        };
    }

    /// Assembles sections after instruction generation has determined all capabilities.
    private byte[] build(ShaderModule module, List<ShaderFunction> reachable) {
        var entry = reachable.getLast();
        boolean fragment = entry.stage() == ShaderStage.FRAGMENT;
        boolean compute = entry.stage() == ShaderStage.COMPUTE;
        for (var b : module.uniforms()) uniform(b);
        for (var b : module.textures()) {
            int depthFlag = b.depth() ? 1 : 0;
            resource(b.name(), b.set(), b.binding(), 0, declare(25, type(b.componentType()), 1, depthFlag, 0, 0, 1, 0));
        }
        for (var b : module.samplers()) resource(b.name(), b.set(), b.binding(), 0, declare(26));
        for (var sb : module.storageBuffers()) storageBuffer(sb);
        for (var st : module.storageTextures()) {
            int imgType = declare(25, type(st.componentType()), 1, 0, 0, 0, 2, storageImageFormat(st.componentType()));
            resource(st.name(), st.set(), st.binding(), 0, imgType);
            annotations.op(71, resources.get(st.name()), 25); // NonReadable
        }
        for (var a : entry.inputs()) io(1, a.name(), a.type(), a.builtIn(), a.location(), fragment && a.flat(), 0);
        for (var a : entry.outputs()) io(3, a.name(), a.type(), a.builtIn(), a.location(), !fragment && a.flat(), a.blendIndex());
        for (var f : reachable) function(f);
        int main = functionId(entry.name());
        var binary = new Section();
        binary.word(0x07230203);
        binary.word(0x00010300);
        binary.word(0);
        binary.word(next);
        binary.word(0);
        binary.op(17, 1);
        if (imageQuery) binary.op(17, 50);
        binary.op(11, concat(new int[]{glsl}, literal("GLSL.std.450")));
        binary.op(14, 0, 1);
        int model = compute ? 5 : fragment ? 4 : 0;
        int[] args = concat(new int[]{model, main}, literal(entry.name()));
        for (int id : inputs.values()) args = concat(args, id);
        for (int id : outputs.values()) args = concat(args, id);
        binary.op(15, args);
        if (fragment) binary.op(16, main, 7);
        if (compute && entry.workgroupSize() != null) {
            var wg = entry.workgroupSize();
            binary.op(16, main, 17, wg.x(), wg.y(), wg.z());
        }
        binary.append(names);
        binary.append(annotations);
        binary.append(globals);
        binary.append(functions);
        return binary.toByteArray();
    }

    /// Emits mutable parameter copies after all entry-block declarations.
    private void function(ShaderFunction f) {
        declarations.reset();
        code.reset();
        locals.clear();
        localTypes.clear();
        int ret = type(f.returnType());
        int[] params = f.parameters().stream().mapToInt(p -> type(p.type())).toArray();
        functions.op(54, ret, functionId(f.name()), 0, declare(33, concat(new int[]{ret}, params)));
        for (var p : f.parameters()) {
            int value = next++;
            functions.op(55, type(p.type()), value);
            code.op(62, local(p.name(), p.type()), value);
        }
        functions.op(248, next++);
        if (!block(f.body())) code.op(f.returnType() == null ? 253 : 255);
        functions.append(declarations);
        functions.append(code);
        functions.op(56);
    }

    /// Returns whether the block ended with an unconditional terminator.
    private boolean block(List<Stmt> body) {
        var outer = locals;
        var outerTypes = localTypes;
        locals = new HashMap<>(outer);
        localTypes = new HashMap<>(outerTypes);
        try {
            for (Stmt stmt : body) {
                switch (stmt) {
                    case VarDecl s -> {
                        int initial = s.init() == null ? zero(s.type()) : expr(s.init());
                        code.op(62, local(s.name(), s.type()), initial);
                    }
                    case Assign s -> assign(s);
                    case StageOutputWrite s -> code.op(62, outputs.get(s.output().name()), expr(s.value()));
                    case If s -> {
                        if (selection(s)) return true;
                    }
                    case ForRange s -> loop(s);
                    case StorageBufferStore s -> {
                        int ptr = result(65, declare(32, 12, type(s.buffer().elementType())),
                                resources.get(s.buffer().name()), constant(INT, 0), expr(s.index()));
                        code.op(62, ptr, expr(s.value()));
                    }
                    case StorageTextureStore s -> code.op(99, opaque(s.texture().name()), expr(s.coord()),
                            expr(s.value()));
                    case WorkgroupBarrier _ -> code.op(224, constant(UINT, 2), constant(UINT, 2),
                            constant(UINT, 0x108));
                    case Discard _ -> {
                        code.op(252);
                        return true;
                    }
                    case Return s -> {
                        if (s.value() == null) code.op(253);
                        else code.op(254, expr(s.value()));
                        return true;
                    }
                }
            }
            return false;
        } finally {
            locals = outer;
            localTypes = outerTypes;
        }
    }

    /// Structured conditional. An orphaned merge label must terminate as unreachable.
    private boolean selection(If s) {
        int cond = expr(s.condition());
        int yes = next++, no = next++, merge = next++;
        code.op(247, merge, 0);
        code.op(250, cond, yes, no);
        code.op(248, yes);
        boolean left = block(s.thenBody());
        if (!left) code.op(249, merge);
        code.op(248, no);
        boolean right = block(s.elseBody());
        if (!right) code.op(249, merge);
        code.op(248, merge);
        if (left && right) code.op(255);
        return left && right;
    }

    /// Signed counted loop with a dedicated continue target and back edge.
    private void loop(ForRange s) {
        var outer = locals;
        var outerTypes = localTypes;
        locals = new HashMap<>(outer);
        localTypes = new HashMap<>(outerTypes);
        int ptr = local(s.loopVar(), INT);
        int header = next++, body = next++, cont = next++, merge = next++;
        code.op(62, ptr, constant(INT, s.startInclusive()));
        code.op(249, header);
        code.op(248, header);
        int cond = result(177, type(BOOL), result(61, type(INT), ptr), constant(INT, s.endExclusive()));
        code.op(246, merge, cont, 0);
        code.op(250, cond, body, merge);
        code.op(248, body);
        if (!block(s.body())) code.op(249, cont);
        code.op(248, cont);
        code.op(62, ptr, result(128, type(INT), result(61, type(INT), ptr), constant(INT, 1)));
        code.op(249, header);
        code.op(248, merge);
        locals = outer;
        localTypes = outerTypes;
    }

    /// Null composite or scalar constant.
    private int zero(ShaderType t) {
        int type = type(t);
        return interned.computeIfAbsent("zero:" + type, _ -> {
            int id = next++;
            globals.op(46, type, id);
            return id;
        });
    }

    /// Resolves either color or Cartesian component notation.
    private static int index(char lane) { return "xyzwrgba".indexOf(lane) % 4; }

    /// Evaluates the entire RHS before replacing destination components.
    private void assign(Assign s) {
        int ptr = locals.get(s.targetName());
        int value = expr(s.value());
        @Nullable String mask = s.swizzle();
        if (mask != null) {
            ShaderType t = localTypes.get(s.targetName());
            int composite = result(61, type(t), ptr);
            for (int i = 0; i < mask.length(); i++) {
                int component = mask.length() == 1 ? value : result(81, type(t.componentType()), value, i);
                composite = result(82, type(t), component, composite, index(mask.charAt(i)));
            }
            value = composite;
        }
        code.op(62, ptr, value);
    }

    /// Loads a single uniform through a typed access chain.
    private int field(UniformFieldRef e) {
        ShaderType t = storage(e.type());
        int ptr = result(65, declare(32, 2, type(t)), resources.get(e.block().name()),
                constant(INT, e.block().fields().indexOf(e.field())));
        int value = result(61, type(t), ptr);
        return t == e.type() ? value : result(171, type(e.type()), value, zero(t));
    }

    /// Loads an opaque descriptor.
    private int opaque(String name) { return result(61, opaqueTypes.get(name), resources.get(name)); }

    /// Lowers typed expressions to SSA results.
    private int expr(Expr e) {
        int t = type(e.type());
        return switch (e) {
            case BoolLit a -> constant(BOOL, a.value() ? 1 : 0);
            case FloatLit a -> constant(FLOAT, Float.floatToRawIntBits(a.value()));
            case IntLit a -> constant(INT, a.value());
            case UintLit a -> constant(UINT, a.value());
            case VarRef a -> result(61, t, locals.get(a.name()));
            case StageInputRef a -> result(61, t, inputs.get(a.input().name()));
            case UniformFieldRef a -> field(a);
            case Construct a -> construct(a);
            case Swizzle a -> {
                int source = expr(a.value());
                int[] lanes = a.mask().chars().map(c -> index((char) c)).toArray();
                yield lanes.length == 1 ? result(81, t, source, lanes[0])
                        : result(79, t, concat(new int[]{source, source}, lanes));
            }
            case Bitcast a -> result(124, t, expr(a.value()));
            case Cast a -> {
                ShaderType from = a.value().type();
                if (from == a.type()) yield expr(a.value());
                int opcode = from.isFloat() ? (a.type().isSignedInt() ? 110 : 109)
                        : a.type().isFloat() ? (from.isSignedInt() ? 111 : 112) : 124;
                yield result(opcode, t, expr(a.value()));
            }
            case Unary a -> result(switch (a.op()) {
                case NEG -> a.type().isFloat() ? 127 : 126;
                case NOT -> 168;
                case BIT_NOT -> 200;
            }, t, expr(a.value()));
            case Binary a -> binary(a);
            case Select a -> {
                int cond = expr(a.condition());
                if (a.condition().type().isScalar()) cond = splat(cond, vector(BOOL, a.type().componentCount()));
                yield result(169, t, cond, widen(a.whenTrue(), a.type()), widen(a.whenFalse(), a.type()));
            }
            case IntrinsicCall a -> intrinsic(a);
            case Call a -> result(57, t, concat(new int[]{functionId(a.functionName())},
                    a.args().stream().mapToInt(this::expr).toArray()));
            case TexDimensions a -> {
                imageQuery = true;
                yield result(103, t, opaque(a.texture().name()), constant(INT, 0));
            }
            case TexLoad a -> result(95, t, opaque(a.texture().name()), expr(a.coord()), 2, constant(INT, 0));
            case TexSampleLod a -> {
                int uv = expr(a.uv()), lod = expr(a.lod());
                String name = a.texture().name();
                int sampled = result(86, declare(27, opaqueTypes.get(name)), opaque(name), opaque(a.sampler().name()));
                yield result(88, t, sampled, uv, 2, lod);
            }
            case TexSampleCompare a -> {
                int uv = expr(a.uv()), dref = expr(a.refDepth());
                String name = a.texture().name();
                int sampled = result(86, declare(27, opaqueTypes.get(name)), opaque(name), opaque(a.sampler().name()));
                // OpImageSampleDrefExplicitLod (90) with ImageOperands Lod (0x2) = 0.0f.
                yield result(90, t, sampled, uv, dref, 2, constant(FLOAT, Float.floatToRawIntBits(0f)));
            }
            case StorageBufferLoad a -> {
                int ptr = result(65, declare(32, 12, t),
                        resources.get(a.buffer().name()), constant(INT, 0), expr(a.index()));
                yield result(61, t, ptr);
            }
        };
    }

    /// Composes column vectors explicitly for matrix values.
    private int construct(Construct c) {
        ShaderType t = c.type();
        if (c.args().size() == 1 && t == c.args().getFirst().type()) return expr(c.args().getFirst());
        int[] components = new int[t.componentCount()];
        int i = 0;
        for (Expr arg : c.args()) {
            int value = expr(arg);
            if (arg.type().isScalar()) components[i++] = value;
            else for (int k = 0; k < arg.type().componentCount(); k++) {
                components[i++] = result(81, type(t.componentType()), value, k);
            }
        }
        if (i == 1) Arrays.fill(components, components[0]);
        if (t.isMatrix()) {
            int n = (int) Math.sqrt(t.componentCount());
            int[] columns = new int[n];
            for (int j = 0; j < n; j++) {
                columns[j] = result(80, type(vector(FLOAT, n)), Arrays.copyOfRange(components, j * n, j * n + n));
            }
            return result(80, type(t), columns);
        }
        return result(80, type(t), components);
    }

    /// Broadcasts scalar operands without converting their component type.
    private int widen(Expr arg, ShaderType shape) {
        int value = expr(arg);
        return arg.type().isScalar() ? splat(value, shape) : value;
    }

    /// Chooses signed, unsigned or ordered floating operations from the input shape.
    private int binary(Binary b) {
        ShaderType shape = b.left().type().isScalar() ? b.right().type() : b.left().type();
        boolean fp = shape.isFloat(), signed = shape.isSignedInt();
        int opcode = switch (b.op()) {
            case ADD -> fp ? 129 : 128;
            case SUB -> fp ? 131 : 130;
            case MUL -> fp ? 133 : 132;
            case DIV -> fp ? 136 : signed ? 135 : 134;
            case MOD -> fp ? 140 : signed ? 138 : 137;
            case EQ -> fp ? 180 : shape.isBool() ? 164 : 170;
            case NE -> fp ? 183 : shape.isBool() ? 165 : 171;
            case LT -> fp ? 184 : signed ? 177 : 176;
            case LE -> fp ? 188 : signed ? 179 : 178;
            case GT -> fp ? 186 : signed ? 173 : 172;
            case GE -> fp ? 190 : signed ? 175 : 174;
            case SHR -> signed ? 195 : 194;
            case SHL -> 196;
            case BIT_OR -> 197;
            case BIT_XOR -> 198;
            case BIT_AND -> 199;
            case OR -> 166;
            case AND -> 167;
        };
        return result(opcode, type(b.type()), widen(b.left(), shape), widen(b.right(), shape));
    }

    /// Maps vector reductions to core instructions and math to GLSL.std.450.
    private int intrinsic(IntrinsicCall call) {
        ShaderType t = call.type();
        int[] args = call.args().stream().mapToInt(a -> widen(a, t)).toArray();
        int bias = t.isFloat() ? 0 : t.isSignedInt() ? 2 : 1;
        int operation;
        switch (call.op()) {
            case DOT -> { return result(148, type(t), args); }
            case ANY -> { return result(154, type(t), args); }
            case ALL -> { return result(155, type(t), args); }
            case FWIDTH -> { return result(209, type(t), args); }
            case ABS -> operation = t.isFloat() ? 4 : 5;
            case FLOOR -> operation = 8;
            case CEIL -> operation = 9;
            case FRACT -> operation = 10;
            case POW -> operation = 26;
            case SQRT -> operation = 31;
            case MIN -> operation = 37 + bias;
            case MAX -> operation = 40 + bias;
            case CLAMP -> operation = 43 + bias;
            case SATURATE -> {
                operation = 43;
                args = concat(args, zero(t), splat(constant(FLOAT, Float.floatToIntBits(1f)), t));
            }
            case MIX -> operation = 46;
            case STEP -> operation = 48;
            case LENGTH -> operation = 66;
            default -> throw new IllegalArgumentException("Unknown intrinsic " + call.op());
        }
        return result(12, type(t), concat(new int[]{glsl, operation}, args));
    }
}
