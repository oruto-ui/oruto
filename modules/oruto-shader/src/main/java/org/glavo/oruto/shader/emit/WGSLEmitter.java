package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.*;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Deterministic WebGPU translation of the validated UI shader subset.
@NotNullByDefault
public final class WGSLEmitter {
    /// One translation unit.
    private final StringBuilder source = new StringBuilder();
    /// Stage interfaces shared across pipelines with identical varying layouts.
    private final Map<String, String> interfaces = new HashMap<>();
    /// Current block depth.
    private int depth;
    /// Unique temporaries for simultaneous component writes.
    private int temporary;

    /// Emits the whole module, including all entry points.
    public static String emit(ShaderModule module) {
        return new WGSLEmitter(module, ShaderValidator.ordered(module)).source.toString();
    }

    /// Emits a single entry with its reachable helpers.
    public static String emit(ShaderModule module, String entryName) {
        return new WGSLEmitter(module, ShaderValidator.reachable(module, entryName)).source.toString();
    }

    /// Declares the shared resources before their consumers.
    private WGSLEmitter(ShaderModule module, List<ShaderFunction> functions) {
        for (var block : module.uniforms()) {
            line("struct " + block.name() + " {");
            for (var field : block.fields()) {
                var t = field.type();
                // WGSL uniforms store booleans as words and std140 mat2 columns are 16 bytes apart.
                String storage = t == ShaderType.MAT2 ? "mat2x4<f32>" : t.isBool()
                        ? type(ShaderType.vector(ShaderType.UINT, t.componentCount())) : type(t);
                line("    " + field.name() + ": " + storage + ",");
            }
            line("}");
            line(binding(block.set(), block.binding()) + "var<uniform> " + instance(block) + ": " + block.name() + ";");
        }
        for (var tex : module.textures()) {
            String texType = tex.depth() ? "texture_depth_2d" : "texture_2d<" + type(tex.componentType()) + ">";
            line(binding(tex.set(), tex.binding()) + "var " + tex.name() + ": " + texType + ";");
        }
        for (var sampler : module.samplers()) {
            String smpType = sampler.comparison() ? "sampler_comparison" : "sampler";
            line(binding(sampler.set(), sampler.binding()) + "var " + sampler.name() + ": " + smpType + ";");
        }
        for (var sb : module.storageBuffers()) {
            String access = sb.writable() ? "read_write" : "read";
            line(binding(sb.set(), sb.binding()) + "var<storage, " + access + "> " + sb.name()
                    + ": array<" + type(sb.elementType()) + ">;");
        }
        for (var st : module.storageTextures()) {
            String format = switch (st.componentType()) {
                case FLOAT -> "rgba8unorm";
                case INT -> "rgba32sint";
                case UINT -> "rgba32uint";
                default -> throw new IllegalArgumentException("Unsupported storage texture type: " + st.componentType());
            };
            line(binding(st.set(), st.binding()) + "var " + st.name()
                    + ": texture_storage_2d<" + format + ", write>;");
        }
        for (var f : functions) {
            if (f.name().equals("vs_glyph_lcd") || f.outputs().stream().anyMatch(output -> output.blendIndex() != 0)) continue;
            function(f);
        }
    }

    /// Maps block names to their module-level variables.
    private static String instance(UniformBlock block) {
        return "uniform_" + block.name();
    }

    /// Resource index from the portable descriptor layout.
    private static String binding(int group, int index) {
        return "@group(" + group + ") @binding(" + index + ") ";
    }

    /// Writes one indented line.
    private void line(String text) {
        source.append("    ".repeat(depth)).append(text).append('\n');
    }

    /// Native scalar, vector or column-major matrix spelling.
    private static String type(ShaderType t) {
        if (t.isMatrix()) {
            int n = t.std140Size() / 16;
            return "mat" + n + "x" + n + "<f32>";
        }
        if (t.isVector()) return "vec" + t.componentCount() + "<" + type(t.componentType()) + ">";
        return switch (t) {
            case FLOAT -> "f32";
            case INT -> "i32";
            case UINT -> "u32";
            case BOOL -> "bool";
            default -> throw new AssertionError(t);
        };
    }

    /// A field of an input or output structure.
    private static String port(@Nullable ShaderBuiltIn builtin, int location, boolean flat, String name, ShaderType type) {
        String attribute = switch (builtin) {
            case null -> "@location(" + location + ")" + (flat ? " @interpolate(flat)" : "");
            case VERTEX_INDEX -> "@builtin(vertex_index)";
            case FRAG_COLOR -> "@location(0)";
            case POSITION, FRAG_COORD -> "@builtin(position)";
            case GLOBAL_INVOCATION_ID -> "@builtin(global_invocation_id)";
            case LOCAL_INVOCATION_ID -> "@builtin(local_invocation_id)";
            case WORKGROUP_ID -> "@builtin(workgroup_id)";
            case LOCAL_INVOCATION_INDEX -> "@builtin(local_invocation_index)";
        };
        return "    " + attribute + " " + name + ": " + type(type) + ",\n";
    }

    /// Declares each distinct interface once.
    private String layout(String fields, String preferred) {
        return interfaces.computeIfAbsent(fields, key -> {
            String name = interfaces.containsValue(preferred) ? preferred + interfaces.size() : preferred;
            line("struct " + name + " {\n" + fields + "}");
            return name;
        });
    }

    /// Preserves entry names used by static reflection.
    private void function(ShaderFunction f) {
        line("");
        String args = f.parameters().stream().map(p -> "arg_" + p.name() + ": " + type(p.type()))
                .collect(Collectors.joining(", "));
        boolean vertex = f.stage() == ShaderStage.VERTEX;
        boolean fragment = f.stage() == ShaderStage.FRAGMENT;
        boolean compute = f.stage() == ShaderStage.COMPUTE;
        if (!f.inputs().isEmpty()) {
            String fields = f.inputs().stream().map(p -> port(p.builtIn(), p.location(), p.flat(), p.name(), p.type()))
                    .collect(Collectors.joining());
            args = "v: " + layout(fields, vertex ? "VertexIn" : compute ? "ComputeIn" : "VertexOut");
        }
        boolean color = fragment && f.outputs().size() == 1 && f.outputs().getFirst().builtIn() == ShaderBuiltIn.FRAG_COLOR;
        boolean outputs = !f.outputs().isEmpty();
        String result = f.returnType() == null ? "" : type(f.returnType());
        if (color) result = "vec4<f32>";
        else if (outputs) {
            String fields = f.outputs().stream().map(p -> port(p.builtIn(), p.location(), p.flat(), p.name(), p.type()))
                    .collect(Collectors.joining());
            result = layout(fields, vertex ? "VertexOut" : "FragmentOut");
        }
        String stage;
        if (vertex) stage = "@vertex ";
        else if (fragment) stage = "@fragment ";
        else if (compute && f.workgroupSize() != null) {
            var wg = f.workgroupSize();
            stage = "@compute @workgroup_size(" + wg.x() + ", " + wg.y() + ", " + wg.z() + ") ";
        } else {
            stage = "";
        }
        String suffix = result.isEmpty() ? "" : " -> " + (color ? "@location(0) " : "") + result;
        line(stage + "fn " + f.name() + "(" + args + ")" + suffix + " {");
        depth++;
        if (outputs) line("var stageOut: " + result + ";");
        for (var p : f.parameters()) line("var v_" + p.name() + " = arg_" + p.name() + ";");
        if (!body(f.body(), outputs, color, result) && outputs) line("return stageOut;");
        depth--;
        line("}");
    }

    /// Returns whether every path leaves the function.
    private boolean body(List<Stmt> statements, boolean outputs, boolean color, String returnType) {
        for (var stmt : statements) {
            switch (stmt) {
                case VarDecl d -> line("var v_" + d.name() + ": " + type(d.type())
                        + (d.init() == null ? "" : " = " + expr(d.init())) + ";");
                case Assign a -> assign(a);
                case StageOutputWrite w -> line("stageOut" + (color ? "" : "." + w.output().name())
                        + " = " + expr(w.value()) + ";");
                case If i -> {
                    line("if (" + expr(i.condition()) + ") {");
                    depth++;
                    boolean left = body(i.thenBody(), outputs, color, returnType);
                    depth--;
                    boolean right = false;
                    if (!i.elseBody().isEmpty()) {
                        line("} else {");
                        depth++;
                        right = body(i.elseBody(), outputs, color, returnType);
                        depth--;
                    }
                    line("}");
                    if (left && right) return true;
                }
                case ForRange loop -> {
                    String name = "v_" + loop.loopVar();
                    line("for (var " + name + ": i32 = " + integer(loop.startInclusive()) + "; " + name
                            + " < " + integer(loop.endExclusive()) + "; " + name + " = " + name + " + 1i) {");
                    depth++;
                    body(loop.body(), outputs, color, returnType);
                    depth--;
                    line("}");
                }
                case Return r -> {
                    line("return" + (r.value() != null ? " " + expr(r.value()) : outputs ? " stageOut" : "") + ";");
                    return true;
                }
                case StorageBufferStore s -> line(s.buffer().name() + "[" + expr(s.index()) + "] = "
                        + expr(s.value()) + ";");
                case StorageTextureStore s -> line("textureStore(" + s.texture().name()
                        + ", vec2<i32>(" + expr(s.coord()) + "), " + expr(s.value()) + ");");
                case WorkgroupBarrier _ -> line("workgroupBarrier();");
                case Discard _ -> {
                    line("discard;");
                    line("return" + (outputs ? " stageOut" : !returnType.isEmpty() ? " " + returnType + "()" : "") + ";");
                    return true;
                }
            }
        }
        return false;
    }

    /// WGSL permits only single lanes as writable swizzles.
    private void assign(Assign a) {
        String target = "v_" + a.targetName();
        @Nullable String mask = a.swizzle();
        if (mask == null || mask.length() == 1) {
            line(target + (mask == null ? "" : "." + mask) + " = " + expr(a.value()) + ";");
            return;
        }
        String temp = "lanes" + temporary++;
        line("let " + temp + " = " + expr(a.value()) + ";");
        for (int i = 0; i < mask.length(); i++) {
            line(target + "." + mask.charAt(i) + " = " + temp + "[" + i + "];");
        }
    }

    /// Avoids an out-of-range positive literal before unary negation.
    private static String integer(int n) {
        return n == Integer.MIN_VALUE ? "(-2147483647i - 1i)" : n + "i";
    }

    /// Splat scalar operands before overload resolution.
    private static String broadcast(Expr e, int width) {
        String value = expr(e);
        if (!e.type().isScalar() || width == 1) return value;
        return type(ShaderType.vector(e.type(), width)) + "(" + value + ")";
    }

    /// Vector logical operations are component-wise. Shift counts are unsigned.
    private static String binary(Binary b) {
        int n = b.type().componentCount();
        String op = switch (b.op()) {
            case AND -> n == 1 ? "&&" : "&";
            case OR -> n == 1 ? "||" : "|";
            default -> TextEmitterSupport.symbol(b.op());
        };
        String right = broadcast(b.right(), n);
        if ((b.op() == BinaryOp.SHL || b.op() == BinaryOp.SHR) && b.right().type().isSignedInt()) {
            right = type(ShaderType.vector(ShaderType.UINT, n)) + "(" + right + ")";
        }
        return "(" + broadcast(b.left(), n) + " " + op + " " + right + ")";
    }

    /// Lists arguments in source order.
    private static String args(List<Expr> values, int width) {
        return values.stream().map(arg -> broadcast(arg, width)).collect(Collectors.joining(", "));
    }

    /// Recovers the logical value of a padded uniform member.
    private static String uniform(UniformFieldRef ref) {
        String member = instance(ref.block()) + "." + ref.field().name();
        if (ref.type() == ShaderType.MAT2) return "mat2x2<f32>(" + member + "[0].xy, " + member + "[1].xy)";
        if (ref.type().isBool()) return "(" + member + " != "
                + type(ShaderType.vector(ShaderType.UINT, ref.type().componentCount())) + "())";
        return member;
    }

    /// Expands mixed matrix constructor arguments into column-major scalar components.
    private static String construct(Construct c) {
        if (!c.type().isMatrix()) return type(c.type()) + "(" + args(c.args(), 1) + ")";
        var lanes = new ArrayList<String>();
        for (var arg : c.args()) {
            if (arg.type().isScalar()) lanes.add(expr(arg));
            else for (int i = 0; i < arg.type().componentCount(); i++) lanes.add("(" + expr(arg) + ")[" + i + "]");
        }
        if (lanes.size() == 1) return type(c.type()) + "("
                + String.join(", ", Collections.nCopies(c.type().componentCount(), lanes.getFirst())) + ")";
        return type(c.type()) + "(" + String.join(", ", lanes) + ")";
    }

    /// Preserves IR evaluation order and explicit numeric conversions.
    private static String expr(Expr e) {
        return switch (e) {
            case IntLit v -> integer(v.value());
            case UintLit v -> Integer.toUnsignedString(v.value()) + "u";
            case BoolLit v -> Boolean.toString(v.value());
            case FloatLit v -> Float.toString(v.value()) + "f";
            case VarRef v -> "v_" + v.name();
            case UniformFieldRef v -> uniform(v);
            case StageInputRef v -> "v." + v.input().name();
            case Construct c -> construct(c);
            case Swizzle s -> "(" + expr(s.value()) + ")." + s.mask();
            case Cast c -> type(c.type()) + "(" + expr(c.value()) + ")";
            case Bitcast c -> "bitcast<" + type(c.type()) + ">(" + expr(c.value()) + ")";
            case Unary u -> "(" + switch (u.op()) {
                case NEG -> "-";
                case NOT -> "!";
                case BIT_NOT -> "~";
            } + "(" + expr(u.value()) + "))";
            case Binary b -> binary(b);
            case Select s -> "select(" + expr(s.whenFalse()) + ", " + expr(s.whenTrue()) + ", "
                    + expr(s.condition()) + ")";
            case IntrinsicCall i -> i.op().name().toLowerCase(Locale.ROOT) + "("
                    + args(i.args(), i.type().componentCount()) + ")";
            case TexLoad t -> "textureLoad(" + t.texture().name() + ", " + expr(t.coord()) + ", 0)";
            case TexDimensions t -> "textureDimensions(" + t.texture().name() + ", 0)";
            case TexSampleLod t -> "textureSampleLevel(" + t.texture().name() + ", " + t.sampler().name()
                    + ", " + expr(t.uv()) + ", " + expr(t.lod()) + ")";
            case TexSampleCompare t -> "textureSampleCompareLevel(" + t.texture().name() + ", " + t.sampler().name()
                    + ", " + expr(t.uv()) + ", " + expr(t.refDepth()) + ")";
            case StorageBufferLoad s -> s.buffer().name() + "[" + expr(s.index()) + "]";
            case Call c -> c.functionName() + "(" + args(c.args(), 1) + ")";
        };
    }
}
