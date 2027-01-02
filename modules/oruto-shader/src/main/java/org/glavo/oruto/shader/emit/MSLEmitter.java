package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.*;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Metal 2.1 source with explicit resource parameters and direct device-buffer instance fetches.
@NotNullByDefault
public final class MSLEmitter {
    /// Declarations and complete function definitions.
    private final StringBuilder source = new StringBuilder("#include <metal_stdlib>\nusing namespace metal;\n");
    /// Temporary body, rendered before its signature to discover transitive resources.
    private final StringBuilder body = new StringBuilder();
    /// Shared stage layouts by field list.
    private final Map<String, String> layouts = new HashMap<>();
    /// Entry-point parameter names that resources must not collide with.
    private static final Set<String> RESERVED = Set.of("v", "a", "id", "iid", "instances", "stageOut");
    /// Resource declaration order defines helper argument order.
    private final Map<String, Resource> resources = new LinkedHashMap<>();
    /// Disambiguated parameter names for uniform blocks.
    private final Map<UniformBlock, String> uniformNames = new IdentityHashMap<>();
    /// Disambiguated parameter names for texture bindings.
    private final Map<TextureBinding, String> textureNames = new IdentityHashMap<>();
    /// Disambiguated parameter names for sampler bindings.
    private final Map<SamplerBinding, String> samplerNames = new IdentityHashMap<>();
    /// Disambiguated parameter names for storage buffer bindings.
    private final Map<StorageBufferBinding, String> storageBufferNames = new IdentityHashMap<>();
    /// Disambiguated parameter names for storage texture bindings.
    private final Map<StorageTextureBinding, String> storageTextureNames = new IdentityHashMap<>();
    /// Transitive dependencies of each previously emitted helper.
    private final Map<String, @Unmodifiable List<String>> dependencies = new HashMap<>();
    /// Dependencies found while rendering the current function.
    private final Set<String> used = new HashSet<>();
    /// Current statement nesting depth.
    private int depth;
    /// Current vertex input namespace.
    private boolean vertex;
    /// Current compute input namespace.
    private boolean compute;
    /// Whether a helper must still return a value after a discard.
    private boolean returnsValue;

    /// Metal has separate buffer, texture and sampler namespaces.
    @NotNullByDefault
    private record Resource(String declaration, String attribute, boolean uniform) {}

    /// Emits one translation unit for all stages.
    public static String emit(ShaderModule module) {
        return new MSLEmitter(module, ShaderValidator.ordered(module)).source.toString();
    }

    /// Emits the selected stage and its transitive helper functions.
    public static String emit(ShaderModule module, String entryName) {
        return new MSLEmitter(module, ShaderValidator.reachable(module, entryName)).source.toString();
    }

    /// Reserves buffer one for instance data.
    private MSLEmitter(ShaderModule module, List<ShaderFunction> functions) {
        int nextBufferSlot = 2;
        for (var block : module.uniforms()) {
            source.append("\nstruct ").append(block.name()).append(" {\n");
            for (var field : block.fields()) {
                var t = field.type();
                var storage = t.isBool() ? ShaderType.vector(ShaderType.UINT, t.componentCount()) : t;
                String spelling = t == ShaderType.MAT2 ? "float2x4" : type(storage);
                if (t.isVector() && t.componentCount() == 3) spelling = "alignas(16) packed_" + spelling;
                source.append("    ").append(spelling).append(' ').append(field.name()).append(";\n");
            }
            source.append("};\n");
            int index = block.hlslRegister();
            int slot = index == 0 ? 0 : index + 1;
            if (slot >= nextBufferSlot) nextBufferSlot = slot + 1;
            String mapped = uniqueName(instance(block), "ub_");
            uniformNames.put(block, mapped);
            resource(mapped, "constant " + block.name() + "&", "buffer", slot);
        }
        int nextTextureSlot = 0;
        for (var t : module.textures()) {
            String mapped = uniqueName(t.name(), "tex_");
            textureNames.put(t, mapped);
            if (t.hlslRegister() >= nextTextureSlot) nextTextureSlot = t.hlslRegister() + 1;
            String decl;
            if (t.depth()) {
                decl = "depth2d<" + type(t.componentType()) + ">";
            } else {
                String access = t.componentType().isFloat() ? "" : ", access::read";
                decl = "texture2d<" + type(t.componentType()) + access + ">";
            }
            resource(mapped, decl, "texture", t.hlslRegister());
        }
        for (var s : module.samplers()) {
            String mapped = uniqueName(s.name(), "smp_");
            samplerNames.put(s, mapped);
            resource(mapped, "sampler", "sampler", s.hlslRegister());
        }
        for (var sb : module.storageBuffers()) {
            String mapped = uniqueName(sb.name(), "buf_");
            storageBufferNames.put(sb, mapped);
            String qualifier = sb.writable() ? "device " : "const device ";
            resource(mapped, qualifier + type(sb.elementType()) + "*", "buffer", nextBufferSlot++);
        }
        for (var st : module.storageTextures()) {
            String mapped = uniqueName(st.name(), "uimg_");
            storageTextureNames.put(st, mapped);
            resource(mapped, "texture2d<" + type(st.componentType()) + ", access::write>", "texture",
                    nextTextureSlot++);
        }
        for (var f : functions) function(f);
    }

    /// Preserves non-colliding identifiers while disambiguating reserved or duplicate resource names.
    private String uniqueName(String preferred, String prefix) {
        if (!RESERVED.contains(preferred) && !resources.containsKey(preferred)) return preferred;
        String candidate = prefix + preferred;
        int suffix = 0;
        while (RESERVED.contains(candidate) || resources.containsKey(candidate)) {
            candidate = prefix + preferred + "_" + suffix++;
        }
        return candidate;
    }

    /// Uniform object name in helper and entry signatures.
    private static String instance(UniformBlock block) {
        String name = block.name();
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /// Registers both the plain helper declaration and its entry-point attribute.
    private void resource(String name, String type, String kind, int index) {
        resources.put(name, new Resource(type + " " + name, " [[" + kind + "(" + index + ")]]", kind.equals("buffer")));
    }

    /// Native Metal scalar, vector and matrix types.
    private static String type(ShaderType t) {
        if (t.isMatrix()) {
            int n = t.std140Size() / 16;
            return "float" + n + "x" + n;
        }
        if (t.isVector()) return type(t.componentType()) + t.componentCount();
        return t.name().toLowerCase(Locale.ROOT);
    }

    /// Matching vertex outputs and fragment inputs use user attributes; fragment outputs use color attachments.
    private static String port(@Nullable ShaderBuiltIn builtin, int location, boolean flat, String name, ShaderType t,
                               boolean fragmentOutput, int blendIndex) {
        String attribute = switch (builtin) {
            case null -> fragmentOutput ? "[[color(" + location + ")]]"
                    : "[[user(loc" + location + ")]]" + (flat ? " [[flat]]" : "");
            case FRAG_COLOR -> "[[color(0), index(" + blendIndex + ")]]";
            case POSITION, FRAG_COORD -> "[[position]]";
            case VERTEX_INDEX, GLOBAL_INVOCATION_ID, LOCAL_INVOCATION_ID, WORKGROUP_ID, LOCAL_INVOCATION_INDEX ->
                    throw new IllegalArgumentException("Built-in is a direct argument: " + builtin);
        };
        return "    " + type(t) + " " + name + " " + attribute + ";\n";
    }

    /// Declares each distinct stage layout once.
    private String layout(String fields, String preferred) {
        return layouts.computeIfAbsent(fields, key -> {
            String name = layouts.containsValue(preferred) ? preferred + layouts.size() : preferred;
            source.append("\nstruct ").append(name).append(" {\n").append(fields).append("};\n");
            return name;
        });
    }

    /// Emits a helper or stage using the already validated traversal order.
    private void function(ShaderFunction f) {
        returnsValue = f.returnType() != null;
        vertex = f.stage() == ShaderStage.VERTEX;
        boolean fragment = f.stage() == ShaderStage.FRAGMENT;
        compute = f.stage() == ShaderStage.COMPUTE;
        boolean color = fragment && f.outputs().size() == 1 && f.outputs().getFirst().builtIn() == ShaderBuiltIn.FRAG_COLOR;
        boolean outputs = !f.outputs().isEmpty();
        String result = f.returnType() == null ? "void" : type(f.returnType());
        var params = new StringJoiner(", ");
        for (var p : f.parameters()) params.add(type(p.type()) + " v_" + p.name());
        if (fragment && !f.inputs().isEmpty()) {
            String fields = f.inputs().stream().map(p -> port(p.builtIn(), p.location(), p.flat(), p.name(), p.type(), false, 0))
                    .collect(Collectors.joining());
            params.add(layout(fields, "VertexOut") + " v [[stage_in]]");
        }
        if (vertex) {
            String attributes = f.inputs().stream().filter(p -> p.builtIn() == null && !p.perInstance())
                    .map(p -> "    " + type(p.type()) + " " + p.name() + " [[attribute(" + p.location() + ")]];\n")
                    .collect(Collectors.joining());
            if (!attributes.isEmpty()) params.add(layout(attributes, "VertexIn") + " v [[stage_in]]");
        }
        if (color) result = "float4";
        else if (outputs) {
            String fields = f.outputs().stream().map(p -> port(p.builtIn(), p.location(), p.flat(), p.name(), p.type(), fragment, p.blendIndex()))
                    .collect(Collectors.joining());
            result = layout(fields, vertex ? "VertexOut" : "FragmentOut");
        }

        body.setLength(0);
        depth = 1;
        used.clear();
        if (outputs) line(result + " stageOut = {};");
        String fields = vertex ? f.inputs().stream().filter(p -> p.builtIn() == null && p.perInstance())
                .map(p -> "    " + (p.type().isVector() ? "packed_" : "") + type(p.type()) + " " + p.name() + ";\n")
                .collect(Collectors.joining()) : "";
        if (!fields.isEmpty()) line("const " + layout(fields, "Instance") + " a = instances[iid];");
        if (!statements(f.body(), outputs, color) && outputs) line("return stageOut;");

        if (f.stage() == null) {
            var names = resources.keySet().stream().filter(used::contains).toList();
            dependencies.put(f.name(), names);
            for (String name : names) params.add(resources.get(name).declaration());
        } else {
            resources.forEach((name, r) -> {
                if (fragment || used.contains(name) || r.uniform())
                    params.add(r.declaration() + r.attribute());
            });
        }
        if (vertex) {
            if (!fields.isEmpty()) params.add("const device " + layout(fields, "Instance") + "* instances [[buffer(1)]]");
            params.add("uint id [[vertex_id]]");
            if (!fields.isEmpty()) params.add("uint iid [[instance_id]]");
        }
        if (compute) {
            for (var p : f.inputs()) {
                String attr = switch (Objects.requireNonNull(p.builtIn())) {
                    case GLOBAL_INVOCATION_ID -> "[[thread_position_in_grid]]";
                    case LOCAL_INVOCATION_ID -> "[[thread_position_in_threadgroup]]";
                    case WORKGROUP_ID -> "[[threadgroup_position_in_grid]]";
                    case LOCAL_INVOCATION_INDEX -> "[[thread_index_in_threadgroup]]";
                    default -> throw new IllegalArgumentException("Unsupported compute built-in: " + p.builtIn());
                };
                params.add(type(p.type()) + " " + p.name() + " " + attr);
            }
        }
        source.append(vertex ? "\nvertex " : fragment ? "\nfragment " : compute ? "\nkernel " : "\ninline ")
                .append(result).append(' ').append(f.name()).append('(').append(params).append(") {\n")
                .append(body).append("}\n");
    }

    /// Emits one statement at the current depth.
    private void line(String text) {
        body.append("    ".repeat(depth)).append(text).append('\n');
    }

    /// Returns whether every path exits this block.
    private boolean statements(List<Stmt> statements, boolean outputs, boolean color) {
        for (var stmt : statements) {
            switch (stmt) {
                case VarDecl d -> line(type(d.type()) + " v_" + d.name() + " = "
                        + (d.init() == null ? "{}" : expr(d.init())) + ";");
                case Assign a -> line("v_" + a.targetName() + (a.swizzle() == null ? "" : "." + a.swizzle())
                        + " = " + expr(a.value()) + ";");
                case StageOutputWrite w -> line("stageOut" + (color ? "" : "." + w.output().name())
                        + " = " + expr(w.value()) + ";");
                case If i -> {
                    line("if (" + expr(i.condition()) + ") {");
                    depth++;
                    boolean left = statements(i.thenBody(), outputs, color);
                    depth--;
                    boolean right = false;
                    if (!i.elseBody().isEmpty()) {
                        line("} else {");
                        depth++;
                        right = statements(i.elseBody(), outputs, color);
                        depth--;
                    }
                    line("}");
                    if (left && right) return true;
                }
                case ForRange loop -> {
                    String name = "v_" + loop.loopVar();
                    line("for (int " + name + " = " + TextEmitterSupport.integer(loop.startInclusive()) + "; " + name
                            + " < " + TextEmitterSupport.integer(loop.endExclusive()) + "; ++" + name + ") {");
                    depth++;
                    statements(loop.body(), outputs, color);
                    depth--;
                    line("}");
                }
                case Return r -> {
                    line("return" + (r.value() != null ? " " + expr(r.value()) : outputs ? " stageOut" : "") + ";");
                    return true;
                }
                case StorageBufferStore s -> line(use(Objects.requireNonNull(storageBufferNames.get(s.buffer())))
                        + "[" + expr(s.index()) + "] = " + expr(s.value()) + ";");
                case StorageTextureStore s -> line(use(Objects.requireNonNull(storageTextureNames.get(s.texture())))
                        + ".write(" + expr(s.value()) + ", uint2(" + expr(s.coord()) + "));");
                case WorkgroupBarrier _ -> line("threadgroup_barrier(mem_flags::mem_threadgroup);");
                case Discard _ -> {
                    line("discard_fragment();");
                    line("return" + (outputs ? " stageOut" : returnsValue ? " {}" : "") + ";");
                    return true;
                }
            }
        }
        return false;
    }

    /// Tracks references while spelling resource operands.
    private String use(String name) {
        used.add(name);
        return name;
    }

    /// Passes the same resource objects through every intermediate helper.
    private String call(Call c) {
        var args = new StringJoiner(", ");
        for (var arg : c.args()) args.add(expr(arg));
        for (String name : dependencies.get(c.functionName())) args.add(use(name));
        return c.functionName() + "(" + args + ")";
    }

    /// Recovers the logical value from the std140 storage type.
    private String uniform(UniformFieldRef u) {
        String member = use(Objects.requireNonNull(uniformNames.get(u.block()))) + "." + u.field().name();
        var t = u.type();
        if (t == ShaderType.MAT2) return "float2x2(" + member + "[0].xy, " + member + "[1].xy)";
        if (t.isBool() || t.componentCount() == 3) return type(t) + "(" + member + ")";
        return member;
    }

    /// Vector overloads require matching lane widths.
    private String args(List<Expr> values, int width) {
        var args = new StringJoiner(", ");
        for (var arg : values) {
            String value = expr(arg);
            if (width > 1 && arg.type().isScalar()) {
                value = type(ShaderType.vector(arg.type(), width)) + "(" + value + ")";
            }
            args.add(value);
        }
        return args.toString();
    }

    /// Matrix columns are constructed in IR order.
    private String construct(Construct c) {
        if (!c.type().isMatrix()) return type(c.type()) + "(" + args(c.args(), 1) + ")";
        int dimension = c.type().std140Size() / 16;
        var values = new ArrayList<String>();
        for (var arg : c.args()) {
            if (arg.type().isScalar()) values.add(expr(arg));
            else for (int i = 0; i < arg.type().componentCount(); i++) values.add("(" + expr(arg) + ")[" + i + "]");
        }
        var columns = new StringJoiner(", ");
        for (int i = 0; i < dimension; i++) {
            String entries = values.size() == 1 ? values.getFirst()
                    : String.join(", ", values.subList(i * dimension, (i + 1) * dimension));
            columns.add("float" + dimension + "(" + entries + ")");
        }
        return type(c.type()) + "(" + columns + ")";
    }

    /// Maps IR operations directly to Metal expressions without global resource variables.
    private String expr(Expr e) {
        return switch (e) {
            case IntLit v -> TextEmitterSupport.integer(v.value());
            case UintLit v -> Integer.toUnsignedString(v.value()) + "u";
            case BoolLit v -> Boolean.toString(v.value());
            case FloatLit v -> Float.toString(v.value()) + "f";
            case VarRef v -> "v_" + v.name();
            case UniformFieldRef v -> uniform(v);
            case StageInputRef v -> compute ? v.input().name()
                    : v.input().builtIn() == ShaderBuiltIn.VERTEX_INDEX ? "id"
                    : vertex && v.input().perInstance()
                            ? (v.type().isVector() ? type(v.type()) + "(a." + v.input().name() + ")"
                                    : "a." + v.input().name())
                            : "v." + v.input().name();
            case Construct c -> construct(c);
            case Swizzle s -> "(" + expr(s.value()) + ")." + s.mask();
            case Cast c -> type(c.type()) + "(" + expr(c.value()) + ")";
            case Bitcast c -> "as_type<" + type(c.type()) + ">(" + expr(c.value()) + ")";
            case Unary u -> "(" + switch (u.op()) {
                case NEG -> "-";
                case NOT -> "!";
                case BIT_NOT -> "~";
            } + "(" + expr(u.value()) + "))";
            case Binary b -> b.op() == BinaryOp.MOD && b.type().isFloat()
                    ? "fmod(" + args(List.of(b.left(), b.right()), b.type().componentCount()) + ")"
                    : "(" + expr(b.left()) + " " + TextEmitterSupport.symbol(b.op()) + " " + expr(b.right()) + ")";
            case Select s -> s.condition().type().isScalar()
                    ? "((" + expr(s.condition()) + ") ? (" + expr(s.whenTrue()) + ") : (" + expr(s.whenFalse()) + "))"
                    : "select(" + expr(s.whenFalse()) + ", " + expr(s.whenTrue()) + ", " + expr(s.condition()) + ")";
            case IntrinsicCall i -> i.op() == Intrinsic.LENGTH && i.args().getFirst().type().isScalar()
                    ? "abs(" + expr(i.args().getFirst()) + ")"
                    : i.op().name().toLowerCase(Locale.ROOT) + "("
                            + args(i.args(), i.type().componentCount()) + ")";
            case TexLoad t -> use(Objects.requireNonNull(textureNames.get(t.texture())))
                    + ".read(uint2(" + expr(t.coord()) + "), 0)";
            case TexDimensions t -> {
                String tex = use(Objects.requireNonNull(textureNames.get(t.texture())));
                yield "uint2(" + tex + ".get_width(), " + tex + ".get_height())";
            }
            case TexSampleLod t -> use(Objects.requireNonNull(textureNames.get(t.texture())))
                    + ".sample(" + use(Objects.requireNonNull(samplerNames.get(t.sampler())))
                    + ", " + expr(t.uv()) + ", level(" + expr(t.lod()) + "))";
            case TexSampleCompare t -> use(Objects.requireNonNull(textureNames.get(t.texture())))
                    + ".sample_compare(" + use(Objects.requireNonNull(samplerNames.get(t.sampler())))
                    + ", " + expr(t.uv()) + ", " + expr(t.refDepth()) + ", level(0))";
            case StorageBufferLoad s -> use(Objects.requireNonNull(storageBufferNames.get(s.buffer())))
                    + "[" + expr(s.index()) + "]";
            case Call c -> call(c);
        };
    }
}
