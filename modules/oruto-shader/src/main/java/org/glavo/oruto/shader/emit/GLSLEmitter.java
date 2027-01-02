package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.*;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Deterministic GLSL 330 Core and ESSL 300 emitter using top-left FBO coordinates.
///
/// Both profiles share identical uniform block, sampler, varying, and expression lowering so a
/// single OpenGL backend can run unchanged across desktop OpenGL 3.3 Core and OpenGL ES 3.0.
@NotNullByDefault
public final class GLSLEmitter {
    /// Output source buffer for one entry point.
    private final StringBuilder source = new StringBuilder();
    /// Target GLSL dialect.
    private final GLSLProfile profile;
    /// Active shader stage being emitted.
    private @Nullable ShaderStage stage;
    /// Current indentation depth.
    private int depth;
    /// Whether the current function must return a value after a discard.
    private boolean returnsValue;
    /// Declared return type of the current helper function, or null for void/entry points.
    private @Nullable ShaderType currentReturnType;
    /// Whether the current entry point writes a dual-source secondary color output.
    private final boolean dualSource;

    /// Emits a standalone vertex or fragment shader with `void main()` and its reachable helpers.
    public static String emit(ShaderModule module, String entryName, GLSLProfile profile) {
        var reachable = ShaderValidator.reachable(module, entryName);
        var entry = reachable.getLast();
        return new GLSLEmitter(module, reachable, entry, profile).source.toString();
    }

    /// Emits header, uniform block, combined samplers, stage interface, helpers, and `main()`.
    private GLSLEmitter(ShaderModule module, List<ShaderFunction> functions, ShaderFunction entry, GLSLProfile profile) {
        this.profile = profile;
        this.dualSource = entry.stage() == ShaderStage.FRAGMENT
                && entry.outputs().stream().anyMatch(output -> output.blendIndex() != 0);
        if (entry.stage() == ShaderStage.COMPUTE && profile != GLSLProfile.GLSL_430) {
            throw new IllegalArgumentException("Compute shaders require GLSLProfile.GLSL_430");
        }
        if (profile == GLSLProfile.GLSL_330) {
            line("#version 330 core");
        } else if (profile == GLSLProfile.GLSL_430) {
            line("#version 430 core");
        } else {
            line("#version 300 es");
            if (dualSource) {
                line("#extension GL_EXT_blend_func_extended : require");
            }
            line("precision highp float;");
            line("precision highp int;");
        }
        line("");

        for (var block : module.uniforms()) {
            line("layout(std140) uniform " + block.name() + " {");
            for (var field : block.fields()) {
                var t = field.type();
                // std140 booleans are encoded as 32-bit unsigned ints matching WGSL/MSL packing.
                var storage = t.isBool() ? ShaderType.vector(ShaderType.UINT, t.componentCount()) : t;
                line("    " + type(storage) + " " + field.name() + ";");
            }
            line("} " + instance(block) + ";");
        }
        for (var tex : module.textures()) {
            String sampler = tex.depth() ? "sampler2DShadow" : samplerType(tex.componentType());
            line("uniform " + sampler + " " + tex.name() + ";");
        }
        for (var sb : module.storageBuffers()) {
            String qualifier = sb.writable() ? "" : "readonly ";
            line("layout(std430, binding = " + sb.binding() + ") " + qualifier + "buffer "
                    + sb.name() + "_buf { " + type(sb.elementType()) + " data[]; } " + sb.name() + ";");
        }
        for (var st : module.storageTextures()) {
            String format = switch (st.componentType()) {
                case FLOAT -> "rgba8";
                case INT -> "rgba32i";
                case UINT -> "rgba32ui";
                default -> throw new IllegalArgumentException("Unsupported storage texture type: " + st.componentType());
            };
            String imageType = switch (st.componentType()) {
                case FLOAT -> "image2D";
                case INT -> "iimage2D";
                case UINT -> "uimage2D";
                default -> throw new AssertionError();
            };
            line("layout(" + format + ", binding = " + st.binding() + ") writeonly uniform "
                    + imageType + " " + st.name() + ";");
        }
        if (!module.uniforms().isEmpty() || !module.textures().isEmpty()
                || !module.storageBuffers().isEmpty() || !module.storageTextures().isEmpty()) {
            line("");
        }

        emitStageInterface(entry);
        for (var fn : functions) {
            function(fn, fn == entry);
        }
    }

    /// Declares vertex inputs, inter-stage varyings, and fragment outputs for the target entry.
    private void emitStageInterface(ShaderFunction entry) {
        if (entry.stage() == ShaderStage.VERTEX) {
            for (var input : entry.inputs()) {
                if (input.builtIn() == null) {
                    line("layout(location = " + input.location() + ") in " + type(input.type())
                            + " a_" + input.name() + ";");
                }
            }
            for (var output : entry.outputs()) {
                if (output.builtIn() == null) {
                    line((output.flat() ? "flat " : "") + "out " + type(output.type())
                            + " v_loc" + output.location() + ";");
                }
            }
        } else if (entry.stage() == ShaderStage.FRAGMENT) {
            for (var input : entry.inputs()) {
                if (input.builtIn() == null) {
                    line((input.flat() ? "flat " : "") + "in " + type(input.type())
                            + " v_loc" + input.location() + ";");
                }
            }
            if (dualSource) {
                for (var output : entry.outputs()) {
                    if (output.builtIn() == ShaderBuiltIn.FRAG_COLOR) {
                        line("layout(location = 0, index = " + output.blendIndex() + ") out "
                                + type(output.type()) + " fragColor" + output.blendIndex() + ";");
                    }
                }
            } else {
                for (var output : entry.outputs()) {
                    if (output.builtIn() == ShaderBuiltIn.FRAG_COLOR) {
                        line("layout(location = 0) out " + type(output.type()) + " fragColor;");
                    } else if (output.builtIn() == null) {
                        line("layout(location = " + output.location() + ") out " + type(output.type())
                                + " fragOut" + output.location() + ";");
                    }
                }
            }
        } else if (entry.stage() == ShaderStage.COMPUTE && entry.workgroupSize() != null) {
            var wg = entry.workgroupSize();
            line("layout(local_size_x = " + wg.x() + ", local_size_y = " + wg.y()
                    + ", local_size_z = " + wg.z() + ") in;");
        }
    }

    /// Appends one indented line terminated with LF.
    private void line(String text) {
        if (!text.isEmpty()) source.append("    ".repeat(depth)).append(text);
        source.append('\n');
    }

    /// Scoped instance name for a uniform block.
    private static String instance(UniformBlock block) {
        return "uniform_" + block.name();
    }

    /// GLSL 330 / ESSL 300 sampler spelling for a 2D texture component type.
    private static String samplerType(ShaderType component) {
        return switch (component) {
            case INT -> "isampler2D";
            case UINT -> "usampler2D";
            case FLOAT -> "sampler2D";
            default -> throw new IllegalArgumentException("Unsupported sampler component type: " + component);
        };
    }

    /// Native GLSL scalar, vector, or square matrix type spelling.
    private static String type(@Nullable ShaderType t) {
        if (t == null) return "void";
        if (t.isMatrix()) {
            int n = t.std140Size() / 16;
            return "mat" + n;
        }
        if (t.isVector()) {
            String prefix = switch (t.componentType()) {
                case FLOAT -> "vec";
                case INT -> "ivec";
                case UINT -> "uvec";
                case BOOL -> "bvec";
                default -> throw new AssertionError(t);
            };
            return prefix + t.componentCount();
        }
        return switch (t) {
            case FLOAT -> "float";
            case INT -> "int";
            case UINT -> "uint";
            case BOOL -> "bool";
            default -> throw new AssertionError(t);
        };
    }

    /// Emits a helper or the entry point mapped to `void main()`.
    private void function(ShaderFunction f, boolean isEntry) {
        stage = f.stage();
        currentReturnType = f.returnType();
        returnsValue = currentReturnType != null;
        line("");
        if (isEntry) {
            line("void main() {");
        } else {
            String args = f.parameters().stream()
                    .map(p -> type(p.type()) + " v_" + p.name())
                    .collect(Collectors.joining(", "));
            line(type(f.returnType()) + " " + f.name() + "(" + args + ") {");
        }
        depth++;
        if (!body(f.body()) && returnsValue) {
            line("return " + zeroValue(Objects.requireNonNull(f.returnType())) + ";");
        }
        depth--;
        line("}");
    }

    /// Zero initializer matching GLSL 330 / ESSL 300 constructor rules.
    private static String zeroValue(ShaderType t) {
        if (t.isBool()) return t.isScalar() ? "false" : type(t) + "(false)";
        if (t.isUnsignedInt()) return t.isScalar() ? "0u" : type(t) + "(0u)";
        if (t.isSignedInt()) return t.isScalar() ? "0" : type(t) + "(0)";
        return t.isScalar() ? "0.0" : type(t) + "(0.0)";
    }

    /// Emits structured statements and reports whether all paths return or discard.
    private boolean body(List<Stmt> statements) {
        boolean done = false;
        for (var stmt : statements) {
            switch (stmt) {
                case VarDecl d -> line(type(d.type()) + " v_" + d.name() + " = "
                        + (d.init() == null ? zeroValue(d.type()) : expr(d.init())) + ";");
                case Assign a -> line("v_" + a.targetName() + (a.swizzle() == null ? "" : "." + a.swizzle())
                        + " = " + expr(a.value()) + ";");
                case StageOutputWrite w -> writeOutput(w);
                case If i -> {
                    line("if (" + expr(i.condition()) + ") {");
                    depth++;
                    boolean left = body(i.thenBody());
                    depth--;
                    boolean right = false;
                    if (!i.elseBody().isEmpty()) {
                        line("} else {");
                        depth++;
                        right = body(i.elseBody());
                        depth--;
                    }
                    line("}");
                    if (left && right) done = true;
                }
                case ForRange loop -> {
                    String name = "v_" + loop.loopVar();
                    line("for (int " + name + " = " + TextEmitterSupport.integer(loop.startInclusive()) + "; " + name
                            + " < " + TextEmitterSupport.integer(loop.endExclusive()) + "; ++" + name + ") {");
                    depth++;
                    body(loop.body());
                    depth--;
                    line("}");
                }
                case Return r -> {
                    line(r.value() == null ? "return;" : "return " + expr(r.value()) + ";");
                    done = true;
                }
                case StorageBufferStore s -> line(s.buffer().name() + ".data[" + expr(s.index()) + "] = "
                        + expr(s.value()) + ";");
                case StorageTextureStore s -> line("imageStore(" + s.texture().name() + ", ivec2("
                        + expr(s.coord()) + "), " + expr(s.value()) + ");");
                case WorkgroupBarrier _ -> line("barrier();");
                case Discard _ -> {
                    line("discard;");
                    if (returnsValue && currentReturnType != null) {
                        // Guarded for unreachable helper safety.
                        line("return " + zeroValue(currentReturnType) + ";");
                    }
                    done = true;
                }
            }
        }
        return done;
    }

    /// Writes a stage output, unifying clip space into top-left FBO coordinates for `gl_Position`.
    private void writeOutput(StageOutputWrite w) {
        var out = w.output();
        if (out.builtIn() == ShaderBuiltIn.POSITION) {
            line("{");
            depth++;
            line("vec4 _pos = " + expr(w.value()) + ";");
            line("gl_Position = vec4(_pos.x, -_pos.y, _pos.z * 2.0 - _pos.w, _pos.w);");
            depth--;
            line("}");
        } else if (out.builtIn() == ShaderBuiltIn.FRAG_COLOR) {
            String target = dualSource ? "fragColor" + out.blendIndex() : "fragColor";
            line(target + " = " + expr(w.value()) + ";");
        } else if (stage == ShaderStage.FRAGMENT) {
            line("fragOut" + out.location() + " = " + expr(w.value()) + ";");
        } else {
            line("v_loc" + out.location() + " = " + expr(w.value()) + ";");
        }
    }

    /// Broadcasts a scalar expression to the requested vector width when needed.
    private String broadcast(Expr e, int width) {
        String value = expr(e);
        if (!e.type().isScalar() || width == 1) return value;
        return type(ShaderType.vector(e.type(), width)) + "(" + value + ")";
    }

    /// Formats an argument list, optionally widening scalars to match the target vector width.
    private String args(List<Expr> values, int width) {
        return values.stream().map(arg -> broadcast(arg, width)).collect(Collectors.joining(", "));
    }

    /// Reads a uniform member, unpacking std140 booleans stored as unsigned ints.
    private static String uniform(UniformFieldRef ref) {
        String member = instance(ref.block()) + "." + ref.field().name();
        if (ref.type().isBool()) {
            var zero = zeroValue(ShaderType.vector(ShaderType.UINT, ref.type().componentCount()));
            return ref.type().isScalar() ? "(" + member + " != 0u)" : "notEqual(" + member + ", " + zero + ")";
        }
        return member;
    }

    /// Maps bit-reinterpretation casts to GLSL 330 / ESSL 300 built-ins.
    private String bitcast(Bitcast c) {
        var src = c.value().type().componentType();
        var dst = c.type().componentType();
        String v = expr(c.value());
        if (src == dst) return v;
        if (src == ShaderType.FLOAT && dst == ShaderType.UINT) return "floatBitsToUint(" + v + ")";
        if (src == ShaderType.FLOAT && dst == ShaderType.INT) return "floatBitsToInt(" + v + ")";
        if (src == ShaderType.UINT && dst == ShaderType.FLOAT) return "uintBitsToFloat(" + v + ")";
        if (src == ShaderType.INT && dst == ShaderType.FLOAT) return "intBitsToFloat(" + v + ")";
        return type(c.type()) + "(" + v + ")";
    }

    /// Lowers binary operators, using relational built-ins for vectors and truncated remainder for floats.
    private String binary(Binary b) {
        int n = b.type().componentCount();
        if (b.op() == BinaryOp.MOD && b.type().isFloat()) {
            String left = broadcast(b.left(), n);
            String right = broadcast(b.right(), n);
            return "((" + left + ") - (" + right + ") * trunc((" + left + ") / (" + right + ")))";
        }
        if (n > 1) {
            String rel = switch (b.op()) {
                case EQ -> "equal";
                case NE -> "notEqual";
                case LT -> "lessThan";
                case LE -> "lessThanEqual";
                case GT -> "greaterThan";
                case GE -> "greaterThanEqual";
                default -> null;
            };
            if (rel != null) {
                int w = Math.max(b.left().type().componentCount(), b.right().type().componentCount());
                return rel + "(" + broadcast(b.left(), w) + ", " + broadcast(b.right(), w) + ")";
            }
            if (b.op() == BinaryOp.AND || b.op() == BinaryOp.OR) {
                var uvec = ShaderType.vector(ShaderType.UINT, n);
                String op = b.op() == BinaryOp.AND ? "&" : "|";
                return "notEqual((" + type(uvec) + "(" + broadcast(b.left(), n) + ") " + op + " "
                        + type(uvec) + "(" + broadcast(b.right(), n) + ")), " + zeroValue(uvec) + ")";
            }
        }
        return "(" + expr(b.left()) + " " + TextEmitterSupport.symbol(b.op()) + " " + expr(b.right()) + ")";
    }

    /// Translates scalar and vector conditional selection for GLSL 330 / ESSL 300.
    private String select(Select s) {
        if (s.condition().type().isScalar()) {
            return "((" + expr(s.condition()) + ") ? (" + expr(s.whenTrue()) + ") : (" + expr(s.whenFalse()) + "))";
        }
        var t = s.whenTrue().type();
        var fvec = ShaderType.vector(ShaderType.FLOAT, t.componentCount());
        if (t.isFloat()) {
            return "mix(" + expr(s.whenFalse()) + ", " + expr(s.whenTrue()) + ", "
                    + type(fvec) + "(" + expr(s.condition()) + "))";
        }
        var parts = new StringJoiner(", ", type(t) + "(", ")");
        String c = expr(s.condition()), a = expr(s.whenTrue()), b = expr(s.whenFalse());
        for (int i = 0; i < t.componentCount(); i++) {
            parts.add("((" + c + ")[" + i + "] ? (" + a + ")[" + i + "] : (" + b + ")[" + i + "])");
        }
        return parts.toString();
    }

    /// Translates intrinsic calls, expanding `saturate` to `clamp(..., 0.0, 1.0)`.
    private String intrinsic(IntrinsicCall call) {
        if (call.op() == Intrinsic.SATURATE) {
            int n = call.type().componentCount();
            String zero = n == 1 ? "0.0" : type(ShaderType.vector(ShaderType.FLOAT, n)) + "(0.0)";
            String one = n == 1 ? "1.0" : type(ShaderType.vector(ShaderType.FLOAT, n)) + "(1.0)";
            return "clamp(" + expr(call.args().getFirst()) + ", " + zero + ", " + one + ")";
        }
        if (call.op() == Intrinsic.DOT || call.op() == Intrinsic.ALL || call.op() == Intrinsic.ANY) {
            return call.op().name().toLowerCase(Locale.ROOT) + "(" + args(call.args(), 1) + ")";
        }
        int width = call.type().componentCount();
        if (call.op() == Intrinsic.STEP) {
            width = Math.max(call.args().get(0).type().componentCount(), call.args().get(1).type().componentCount());
        }
        return call.op().name().toLowerCase(Locale.ROOT) + "(" + args(call.args(), width) + ")";
    }

    /// Translates a stage input reference to its GLSL built-in, attribute, or varying symbol.
    private String stageInput(StageInput input) {
        if (input.builtIn() == ShaderBuiltIn.VERTEX_INDEX) return "uint(gl_VertexID)";
        if (input.builtIn() == ShaderBuiltIn.FRAG_COORD) return "gl_FragCoord";
        if (input.builtIn() == ShaderBuiltIn.GLOBAL_INVOCATION_ID) return "gl_GlobalInvocationID";
        if (input.builtIn() == ShaderBuiltIn.LOCAL_INVOCATION_ID) return "gl_LocalInvocationID";
        if (input.builtIn() == ShaderBuiltIn.WORKGROUP_ID) return "gl_WorkGroupID";
        if (input.builtIn() == ShaderBuiltIn.LOCAL_INVOCATION_INDEX) return "gl_LocalInvocationIndex";
        return stage == ShaderStage.VERTEX ? "a_" + input.name() : "v_loc" + input.location();
    }

    /// Translates an IR expression strictly within GLSL 330 Core and ESSL 300 syntax.
    private String expr(Expr e) {
        return switch (e) {
            case IntLit v -> TextEmitterSupport.integer(v.value());
            case UintLit v -> Integer.toUnsignedString(v.value()) + "u";
            case BoolLit v -> Boolean.toString(v.value());
            case FloatLit v -> formatFloat(v.value());
            case VarRef v -> "v_" + v.name();
            case UniformFieldRef v -> uniform(v);
            case StageInputRef v -> stageInput(v.input());
            case Construct c -> type(c.type()) + "(" + args(c.args(), 1) + ")";
            case Swizzle s -> "(" + expr(s.value()) + ")." + s.mask();
            case Cast c -> type(c.type()) + "(" + expr(c.value()) + ")";
            case Bitcast c -> bitcast(c);
            case Unary u -> "(" + switch (u.op()) {
                case NEG -> "-";
                case NOT -> u.value().type().isVector() ? "not" : "!";
                case BIT_NOT -> "~";
            } + "(" + expr(u.value()) + "))";
            case Binary b -> binary(b);
            case Select s -> select(s);
            case IntrinsicCall i -> intrinsic(i);
            case TexLoad t -> "texelFetch(" + t.texture().name() + ", " + expr(t.coord()) + ", 0)";
            case TexDimensions t -> "uvec2(textureSize(" + t.texture().name() + ", 0))";
            case TexSampleLod t -> "textureLod(" + t.texture().name() + ", " + expr(t.uv()) + ", " + expr(t.lod()) + ")";
            case TexSampleCompare t -> "texture(" + t.texture().name()
                    + ", vec3(" + expr(t.uv()) + ", " + expr(t.refDepth()) + "))";
            case StorageBufferLoad s -> s.buffer().name() + ".data[" + expr(s.index()) + "]";
            case Call c -> c.functionName() + "(" + args(c.args(), 1) + ")";
        };
    }

    /// Formats a finite float literal valid in both GLSL 330 and ESSL 300 (no `f` suffix).
    private static String formatFloat(float v) {
        return Float.toString(v);
    }
}
