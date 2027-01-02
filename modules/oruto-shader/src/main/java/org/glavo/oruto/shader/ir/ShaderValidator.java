package org.glavo.oruto.shader.ir;

import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.*;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.shader.ir.ShaderType.*;

/// Checks the portable shader subset before target-specific lowering.
@NotNullByDefault
public final class ShaderValidator {
    /// Identifier syntax common to both targets.
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    /// Component aliases cannot be mixed in a single mask.
    private static final Pattern MASK = Pattern.compile("[xyzw]{1,4}|[rgba]{1,4}");
    /// Tracks dependency order by name to avoid repeatedly hashing entire function bodies.
    private final Set<String> checked = new LinkedHashSet<>();
    /// Resource declarations shared by all stages.
    private final ShaderModule module;
    /// Unique names of helpers and entry points.
    private final Map<String, ShaderFunction> functions = new LinkedHashMap<>();
    /// Direct dependencies in first-use order.
    private final Map<String, Set<String>> calls = new HashMap<>();
    /// Functions containing a fragment-only action.
    private final Set<String> discards = new HashSet<>();
    /// Functions containing a fragment-only screen-space derivative intrinsic.
    private final Set<String> derivatives = new HashSet<>();
    /// Functions containing a compute-only synchronization barrier.
    private final Set<String> barriers = new HashSet<>();
    /// Resource names in the global namespace.
    private final Set<String> names = new HashSet<>();
    /// Descriptor slots in the unified Vulkan namespace.
    private final Set<Long> slots = new HashSet<>();
    /// Register numbers in each SM 5.0 register file.
    private final Set<String> registers = new HashSet<>();

    /// Builds a checked call graph.
    private ShaderValidator(ShaderModule module) {
        this.module = module;
        for (var block : module.uniforms()) {
            resource(block.name(), block.set(), block.binding(), "b", block.hlslRegister());
            require(!block.fields().isEmpty(), "Empty uniform block");
            var fields = new HashSet<String>();
            int size = 0;
            for (int i = 0; i < block.fields().size(); i++) {
                var field = block.fields().get(i);
                unique(fields, field.name());
                int alignment = field.type().std140Alignment();
                size = (size + alignment - 1) & -alignment;
                require(size == block.offsetBytes(i), "Invalid std140 member offset");
                size += field.type().std140Size();
            }
            require(block.sizeBytes() == ((size + 15) & -16), "Invalid std140 size");
        }
        for (var texture : module.textures()) {
            resource(texture.name(), texture.set(), texture.binding(), "t", texture.hlslRegister());
            require(texture.componentType().isScalar() && !texture.componentType().isBool(), "Invalid sampled type");
            require(!texture.depth() || texture.componentType() == FLOAT, "Depth texture must use FLOAT component type");
        }
        for (var sampler : module.samplers()) {
            resource(sampler.name(), sampler.set(), sampler.binding(), "s", sampler.hlslRegister());
        }
        for (var buffer : module.storageBuffers()) {
            resource(buffer.name(), buffer.set(), buffer.binding(), buffer.writable() ? "u" : "t", buffer.hlslRegister());
            require(!buffer.elementType().isBool(), "Invalid storage buffer element type");
        }
        for (var storageTexture : module.storageTextures()) {
            resource(storageTexture.name(), storageTexture.set(), storageTexture.binding(), "u",
                    storageTexture.hlslRegister());
            require(storageTexture.componentType().isScalar() && !storageTexture.componentType().isBool(),
                    "Invalid storage texture component type");
        }
        for (var function : module.functions()) {
            unique(names, function.name());
            functions.put(function.name(), function);
            calls.put(function.name(), new LinkedHashSet<>());
        }
        for (var f : functions.values()) checkFunction(f);
        for (var f : functions.values()) visit(f, new HashSet<>(), checked);
        var fragmentOnly = new HashSet<>(discards);
        var derivativeOnly = new HashSet<>(derivatives);
        var computeOnly = new HashSet<>(barriers);
        for (var name : checked) {
            var f = functions.get(name);
            if (!Collections.disjoint(fragmentOnly, calls.get(f.name()))) fragmentOnly.add(f.name());
            if (!Collections.disjoint(derivativeOnly, calls.get(f.name()))) derivativeOnly.add(f.name());
            if (!Collections.disjoint(computeOnly, calls.get(f.name()))) computeOnly.add(f.name());
            require(f.stage() != ShaderStage.VERTEX || !fragmentOnly.contains(f.name()), "Discard in vertex stage");
            require(f.stage() != ShaderStage.COMPUTE || !fragmentOnly.contains(f.name()), "Discard in compute stage");
            require(f.stage() != ShaderStage.VERTEX || !derivativeOnly.contains(f.name()), "Fwidth in vertex stage");
            require(f.stage() != ShaderStage.COMPUTE || !derivativeOnly.contains(f.name()), "Fwidth in compute stage");
            require((f.stage() != ShaderStage.VERTEX && f.stage() != ShaderStage.FRAGMENT)
                    || !computeOnly.contains(f.name()), "WorkgroupBarrier outside compute stage");
        }
    }

    /// Throws IllegalArgumentException for an invalid module.
    public static void validate(ShaderModule module) {
        new ShaderValidator(module);
    }

    /// All functions in dependency order, including unreferenced helpers.
    public static @Unmodifiable List<ShaderFunction> ordered(ShaderModule module) {
        var validator = new ShaderValidator(module);
        return validator.checked.stream().map(validator.functions::get).toList();
    }

    /// Returns transitive callees before their callers, with the selected entry last.
    public static @Unmodifiable List<ShaderFunction> reachable(ShaderModule module, String entry) {
        var validator = new ShaderValidator(module);
        @Nullable var function = validator.functions.get(entry);
        require(function != null && function.stage() != null, "Unknown entry: " + entry);
        var result = new LinkedHashSet<String>();
        validator.visit(function, new HashSet<>(), result);
        return result.stream().map(validator.functions::get).toList();
    }

    /// Rejects cycles even among otherwise unused helpers.
    private void visit(ShaderFunction f, Set<String> stack, Set<String> result) {
        if (result.contains(f.name())) return;
        require(stack.add(f.name()), "Recursive call: " + f.name());
        for (String callee : calls.get(f.name())) visit(functions.get(callee), stack, result);
        stack.remove(f.name());
        result.add(f.name());
    }

    /// Enforces the common identifier subset.
    private static void unique(Set<String> used, String name) {
        require(IDENTIFIER.matcher(name).matches() && used.add(name), "Invalid or duplicate identifier: " + name);
    }

    /// Rejects negative, overlapping or ambiguous descriptors.
    private void resource(String name, int set, int binding, String file, int register) {
        unique(names, name);
        require(set >= 0 && binding >= 0 && register >= 0, "Negative register");
        require(slots.add((long) set << 32 | binding), "Duplicate descriptor binding");
        require(registers.add(file + register), "Duplicate register");
    }

    /// Checks function signatures, stage interfaces and control flow.
    private void checkFunction(ShaderFunction f) {
        if (f.stage() == null) {
            require(f.inputs().isEmpty() && f.outputs().isEmpty(), "Helpers cannot have stage interfaces");
            require(f.workgroupSize() == null, "Helpers cannot specify workgroupSize");
        } else if (f.stage() == ShaderStage.COMPUTE) {
            require(f.returnType() == null && f.parameters().isEmpty(), "Invalid entry signature");
            require(f.workgroupSize() != null, "Compute entry requires workgroupSize");
            require(f.outputs().isEmpty(), "Compute entry cannot have stage outputs");
        } else {
            require(f.returnType() == null && f.parameters().isEmpty(), "Invalid entry signature");
            require(f.workgroupSize() == null, "Only compute entries may specify workgroupSize");
        }
        var inputs = new HashSet<String>();
        var slots = new HashSet<String>();
        for (var input : f.inputs()) {
            unique(inputs, input.name());
            port(slots, f.stage(), true, input.type(), input.builtIn(), input.location(),
                    input.semanticName(), input.semanticIndex(), input.flat(), input.perInstance(), 0);
        }
        slots.clear();
        var outputs = new HashSet<String>();
        for (var output : f.outputs()) {
            unique(outputs, output.name());
            port(slots, f.stage(), false, output.type(), output.builtIn(), output.location(),
                    output.semanticName(), output.semanticIndex(), output.flat(), output.perInstance(), output.blendIndex());
        }
        if (slots.contains("@0.1")) {
            require(slots.contains("FRAG_COLOR0") && outputs.size() == 2,
                    "Dual-source blending requires a primary and secondary fragment color");
        }
        var variables = new HashMap<String, ShaderType>();
        for (var parameter : f.parameters()) declare(variables, parameter.name(), parameter.type());
        boolean terminates = block(f, variables, f.body());
        require(terminates || f.returnType() == null, "Missing return in " + f.name());
    }

    /// Verifies direction, location and interpolation contracts.
    private static void port(Set<String> used, @Nullable ShaderStage stage, boolean input, ShaderType type,
                             @Nullable ShaderBuiltIn builtin, int location, String semantic, int index,
                             boolean flat, boolean instance, int blendIndex) {
        boolean vertex = stage == ShaderStage.VERTEX;
        boolean fragment = stage == ShaderStage.FRAGMENT;
        boolean compute = stage == ShaderStage.COMPUTE;
        require(!type.isMatrix() && !type.isBool(), "Invalid interface type");
        require(!instance || vertex && input, "Only vertex inputs can be per-instance");
        if (builtin != null) {
            require(used.add(builtin.name() + blendIndex), "Duplicate built-in");
            require(switch (builtin) {
                case VERTEX_INDEX -> vertex && input && type == UINT;
                case POSITION -> vertex && !input && type == VEC4;
                case FRAG_COORD -> fragment && input && type == VEC4;
                case FRAG_COLOR -> fragment && !input && type == VEC4 && used.add(blendIndex == 0 ? "@0" : "@0.1");
                case GLOBAL_INVOCATION_ID, LOCAL_INVOCATION_ID, WORKGROUP_ID -> compute && input && type == UVEC3;
                case LOCAL_INVOCATION_INDEX -> compute && input && type == UINT;
            }, "Invalid built-in");
        } else {
            require(!compute, "Compute inputs must be built-ins");
            require(location >= 0 && used.add("@" + location), "Invalid or duplicate location");
            require(index >= 0 && IDENTIFIER.matcher(semantic).matches()
                    && used.add(":" + semantic.toUpperCase(Locale.ROOT) + index), "Invalid or duplicate semantic");
            require(vertex == input || type.isFloat() || flat, "Integer varyings require flat interpolation");
        }
    }

    /// Keeps lexical references unambiguous for either backend.
    private static void declare(Map<String, ShaderType> vars, String name, ShaderType type) {
        require(IDENTIFIER.matcher(name).matches() && vars.putIfAbsent(name, type) == null,
                "Invalid local declaration: " + name);
    }

    /// Returns true when the block cannot fall through.
    private boolean block(ShaderFunction f, Map<String, ShaderType> vars, List<Stmt> body) {
        boolean done = false;
        for (var statement : body) {
            require(!done, "Unreachable statement");
            switch (statement) {
                case VarDecl d -> {
                    if (d.init() != null) require(check(f, vars, d.init()) == d.type(), "Initializer type mismatch");
                    declare(vars, d.name(), d.type());
                }
                case Assign a -> {
                    @Nullable ShaderType type = vars.get(a.targetName());
                    require(type != null, "Unknown variable " + a.targetName());
                    if (a.swizzle() != null) {
                        require(a.swizzle().chars().distinct().count() == a.swizzle().length(), "Repeated component");
                        type = swizzle(type, a.swizzle());
                    }
                    require(type == check(f, vars, a.value()), "Assignment type mismatch");
                }
                case StageOutputWrite w -> require(f.outputs().contains(w.output())
                        && w.output().type() == check(f, vars, w.value()), "Invalid output");
                case If i -> {
                    require(check(f, vars, i.condition()) == BOOL, "Expected bool condition");
                    boolean left = block(f, new HashMap<>(vars), i.thenBody());
                    boolean right = block(f, new HashMap<>(vars), i.elseBody());
                    done = left && right;
                }
                case ForRange loop -> {
                    var local = new HashMap<>(vars);
                    declare(local, loop.loopVar(), INT);
                    block(f, local, loop.body());
                }
                case StorageBufferStore s -> {
                    require(module.storageBuffers().contains(s.buffer()) && s.buffer().writable(),
                            "Storage buffer is not writable or undeclared: " + s.buffer().name());
                    var indexType = check(f, vars, s.index());
                    require(indexType == UINT || indexType == INT, "Storage buffer index must be uint or int");
                    require(check(f, vars, s.value()) == s.buffer().elementType(),
                            "Storage buffer store value type mismatch");
                }
                case StorageTextureStore s -> {
                    require(module.storageTextures().contains(s.texture()),
                            "Unknown storage texture: " + s.texture().name());
                    var coordType = check(f, vars, s.coord());
                    require(coordType == IVEC2 || coordType == UVEC2,
                            "Storage texture coordinate must be ivec2 or uvec2");
                    require(check(f, vars, s.value()) == ShaderType.vector(s.texture().componentType(), 4),
                            "Storage texture store value must be 4-component matching scalar type");
                }
                case WorkgroupBarrier _ -> barriers.add(f.name());
                case Discard _ -> {
                    discards.add(f.name());
                    done = true;
                }
                case Return r -> {
                    require((r.value() == null ? null : check(f, vars, r.value())) == f.returnType(), "Invalid return");
                    done = true;
                }
            }
        }
        return done;
    }

    /// Validates an ordered component mask and obtains its result type.
    private static ShaderType swizzle(ShaderType type, String mask) {
        require(type.isVector() && MASK.matcher(mask).matches(), "Invalid swizzle");
        for (int i = 0; i < mask.length(); i++) {
            require("xyzwrgba".indexOf(mask.charAt(i)) % 4 < type.componentCount(), "Swizzle out of bounds");
        }
        return ShaderType.vector(type.componentType(), mask.length());
    }

    /// Resolves an expression against its lexical and stage context.
    private ShaderType check(ShaderFunction f, Map<String, ShaderType> vars, Expr e) {
        switch (e) {
            case FloatLit lit -> require(Float.isFinite(lit.value()), "Nonfinite literal");
            case BoolLit _, IntLit _, UintLit _ -> {}
            case VarRef ref -> require(vars.get(ref.name()) == ref.type(), "Invalid reference: " + ref.name());
            case UniformFieldRef u -> require(module.uniforms().contains(u.block())
                    && u.block().fields().contains(u.field()), "Unknown uniform");
            case StageInputRef ref -> require(f.inputs().contains(ref.input()), "Unknown input");
            case Construct c -> {
                int count = 0;
                for (Expr arg : c.args()) {
                    var t = check(f, vars, arg);
                    require(!t.isMatrix() && t.componentType() == c.type().componentType(), "Invalid constructor");
                    count += t.componentCount();
                }
                require(count == c.type().componentCount() || count == 1, "Wrong constructor width");
            }
            case Swizzle s -> swizzle(check(f, vars, s.value()), s.mask());
            case Cast cast -> conversion(cast.type(), check(f, vars, cast.value()));
            case Bitcast cast -> conversion(cast.type(), check(f, vars, cast.value()));
            case Unary unary -> {
                var t = check(f, vars, unary.value());
                require(!t.isMatrix() && switch (unary.op()) {
                    case NEG -> t.isFloat() || t.isSignedInt();
                    case BIT_NOT -> integer(t);
                    case NOT -> t.isBool();
                }, "Invalid unary operand");
            }
            case Binary binary -> {
                var a = check(f, vars, binary.left());
                var b = check(f, vars, binary.right());
                var t = broadcast(a, b);
                require(switch (binary.op()) {
                    case EQ, NE -> true;
                    case AND, OR -> t.isBool();
                    case SHL, SHR, BIT_AND, BIT_OR, BIT_XOR -> integer(t);
                    default -> !t.isBool();
                }, "Invalid binary operands: " + binary.op());
            }
            case Select s -> {
                var t = check(f, vars, s.whenTrue());
                var c = check(f, vars, s.condition());
                require(t == check(f, vars, s.whenFalse()) && !t.isMatrix() && c.isBool()
                        && (c == BOOL || c.componentCount() == t.componentCount()), "Invalid selection");
            }
            case IntrinsicCall call -> {
                for (var arg : call.args()) check(f, vars, arg);
                if (call.op() == Intrinsic.FWIDTH) derivatives.add(f.name());
                intrinsic(call);
            }
            case TexLoad tex -> require(module.textures().contains(tex.texture())
                    && !tex.texture().depth() && check(f, vars, tex.coord()) == IVEC2, "Invalid texture load");
            case TexDimensions query -> require(module.textures().contains(query.texture()), "Unknown texture");
            case TexSampleLod tex -> require(module.textures().contains(tex.texture())
                    && !tex.texture().depth() && tex.texture().componentType() == FLOAT
                    && module.samplers().contains(tex.sampler()) && !tex.sampler().comparison()
                    && check(f, vars, tex.uv()) == VEC2 && check(f, vars, tex.lod()) == FLOAT, "Invalid texture sample");
            case TexSampleCompare tex -> require(module.textures().contains(tex.texture())
                    && tex.texture().depth() && tex.texture().componentType() == FLOAT
                    && module.samplers().contains(tex.sampler()) && tex.sampler().comparison()
                    && check(f, vars, tex.uv()) == VEC2 && check(f, vars, tex.refDepth()) == FLOAT,
                    "Invalid depth texture comparison sample");
            case StorageBufferLoad load -> {
                require(module.storageBuffers().contains(load.buffer()),
                        "Unknown storage buffer: " + load.buffer().name());
                var indexType = check(f, vars, load.index());
                require(indexType == UINT || indexType == INT, "Storage buffer index must be uint or int");
            }
            case Call call -> {
                @Nullable var callee = functions.get(call.functionName());
                require(callee != null && callee.stage() == null && callee.returnType() == call.type()
                        && callee.parameters().size() == call.args().size(), "Invalid call to " + call.functionName());
                calls.get(f.name()).add(callee.name());
                for (int i = 0; i < call.args().size(); i++) {
                    require(check(f, vars, call.args().get(i)) == callee.parameters().get(i).type(),
                            "Invalid argument to " + callee.name());
                }
            }
        }
        return e.type();
    }

    /// Numeric conversions preserve the lane count.
    private static void conversion(ShaderType dst, ShaderType src) {
        require(!dst.isBool() && !src.isBool() && !src.isMatrix() && !dst.isMatrix()
                && dst.componentCount() == src.componentCount(), "Invalid conversion");
    }

    /// Checks a signed or unsigned shape.
    private static boolean integer(ShaderType t) { return t.isSignedInt() || t.isUnsignedInt(); }

    /// Permits scalar expansion but not narrowing or implicit component conversion.
    private static ShaderType broadcast(ShaderType a, ShaderType b) {
        require(!a.isMatrix() && !b.isMatrix() && a.componentType() == b.componentType()
                && (a == b || a.isScalar() || b.isScalar()), "Cannot combine " + a + " and " + b);
        return a.isScalar() ? b : a;
    }

    /// Checks the common target intrinsic signatures.
    private static void intrinsic(IntrinsicCall call) {
        var args = call.args();
        int count = switch (call.op()) {
            case CLAMP, MIX -> 3;
            case MIN, MAX, DOT, STEP, POW -> 2;
            default -> 1;
        };
        require(count == args.size(), "Invalid arity for " + call.op());
        ShaderType t = args.getFirst().type();
        for (var arg : args) t = broadcast(t, arg.type());
        require(switch (call.op()) {
            case ANY, ALL -> t.isVector() && t.isBool();
            case ABS -> t.isFloat() || t.isSignedInt();
            case MIN, MAX, CLAMP -> !t.isBool();
            case DOT -> t.isFloat() && t.isVector() && args.getFirst().type() == args.getLast().type();
            case FWIDTH -> t.isFloat() && !t.isMatrix();
            default -> t.isFloat();
        }, "Invalid operand for " + call.op());
    }

    /// Rejects malformed IR before any code is written.
    private static void require(boolean valid, String reason) {
        if (!valid) throw new IllegalArgumentException(reason);
    }
}
