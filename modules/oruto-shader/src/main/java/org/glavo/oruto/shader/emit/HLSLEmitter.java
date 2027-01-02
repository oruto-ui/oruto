package org.glavo.oruto.shader.emit;

import org.glavo.oruto.shader.ir.*;
import org.glavo.oruto.shader.ir.Expr.*;
import org.glavo.oruto.shader.ir.Stmt.*;
import java.util.*;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Deterministic HLSL SM 5.0 source with explicit std140 packing.
@NotNullByDefault
public final class HLSLEmitter {
    /// Output of a single emission.
    private final StringBuilder source = new StringBuilder();
    /// Current nesting depth in the function body.
    private int depth;

    /// Emits a validated selection in dependency order.
    private HLSLEmitter(ShaderModule module, List<ShaderFunction> functions) {
        for (var block : module.uniforms()) {
            line("cbuffer " + block.name() + " : register(b" + block.hlslRegister() + ") {");
            for (int i = 0; i < block.fields().size(); i++) {
                var field = block.fields().get(i);
                int offset = block.offsetBytes(i);
                String component = offset % 16 == 0 ? "" : "." + "xyzw".charAt(offset % 16 / 4);
                line("    " + type(field.type()) + " " + member(block, field)
                        + " : packoffset(c" + offset / 16 + component + ");");
            }
            line("};");
        }
        for (var texture : module.textures()) {
            String elem = texture.depth() ? type(texture.componentType()) : type(texture.componentType()) + "4";
            line("Texture2D<" + elem + "> " + texture.name()
                    + " : register(t" + texture.hlslRegister() + ");");
        }
        for (var sampler : module.samplers()) {
            String cls = sampler.comparison() ? "SamplerComparisonState" : "SamplerState";
            line(cls + " " + sampler.name() + " : register(s" + sampler.hlslRegister() + ");");
        }
        for (var sb : module.storageBuffers()) {
            String decl = sb.writable() ? "RWStructuredBuffer" : "StructuredBuffer";
            String reg = (sb.writable() ? "u" : "t") + sb.hlslRegister();
            line(decl + "<" + type(sb.elementType()) + "> " + sb.name() + " : register(" + reg + ");");
        }
        for (var st : module.storageTextures()) {
            line("RWTexture2D<" + type(st.componentType()) + "4> " + st.name()
                    + " : register(u" + st.hlslRegister() + ");");
        }
        for (var texture : module.textures()) {
            line("uint2 dims_" + texture.name() + "() {");
            line("    uint w, h;");
            line("    " + texture.name() + ".GetDimensions(w, h);");
            line("    return uint2(w, h);");
            line("}");
        }
        for (var f : functions) function(f);
    }

    /// Emits all helpers and entries.
    public static String emit(ShaderModule module) {
        return new HLSLEmitter(module, ShaderValidator.ordered(module)).source.toString();
    }

    /// Emits one entry with only its reachable helpers.
    public static String emit(ShaderModule module, String entryName) {
        return new HLSLEmitter(module, ShaderValidator.reachable(module, entryName)).source.toString();
    }

    /// Preserves block scope even though SM 5.0 cbuffer fields occupy a shared namespace.
    private static String member(UniformBlock block, UniformField field) {
        return "uniform_" + block.name().length() + "_" + block.name() + "_" + field.name();
    }

    /// Writes one indented source line.
    private void line(String text) {
        source.append("    ".repeat(depth)).append(text).append('\n');
    }

    /// Spells a scalar, vector, matrix or void type.
    private static String type(@Nullable ShaderType t) {
        if (t == null) return "void";
        String scalar = t.componentType().name().toLowerCase(Locale.ROOT);
        if (t.isScalar()) return scalar;
        if (t.isVector()) return scalar + t.componentCount();
        int n = t.std140Size() / 16;
        return scalar + n + "x" + n;
    }

    /// Maps the portable stage contract onto SM 5.0 semantics.
    private static String semantic(@Nullable ShaderBuiltIn builtin, String name, int index) {
        return switch (builtin) {
            case null -> name + index;
            case POSITION, FRAG_COORD -> "SV_Position";
            case VERTEX_INDEX -> "SV_VertexID";
            case FRAG_COLOR -> "SV_Target";
            case GLOBAL_INVOCATION_ID -> "SV_DispatchThreadID";
            case LOCAL_INVOCATION_ID -> "SV_GroupThreadID";
            case WORKGROUP_ID -> "SV_GroupID";
            case LOCAL_INVOCATION_INDEX -> "SV_GroupIndex";
        };
    }

    /// Writes any entry signature structs and the function body.
    private void function(ShaderFunction f) {
        line("");
        String args = f.parameters().stream().map(p -> type(p.type()) + " v_" + p.name())
                .collect(Collectors.joining(", "));
        String result = type(f.returnType());
        if (!f.inputs().isEmpty()) {
            line("struct In_" + f.name() + " {");
            for (var input : f.inputs()) {
                line("    " + (input.flat() ? "nointerpolation " : "") + type(input.type()) + " a_" + input.name()
                        + " : " + semantic(input.builtIn(), input.semanticName(), input.semanticIndex()) + ";");
            }
            line("};");
            args = "In_" + f.name() + " stageIn";
        }
        boolean outputs = !f.outputs().isEmpty();
        if (outputs) {
            result = "Out_" + f.name();
            line("struct " + result + " {");
            for (var output : f.outputs()) {
                line("    " + (output.flat() ? "nointerpolation " : "") + type(output.type()) + " a_" + output.name()
                        + " : " + (output.builtIn() == ShaderBuiltIn.FRAG_COLOR && f.outputs().size() > 1
                        ? "SV_Target" + output.blendIndex()
                        : semantic(output.builtIn(), output.semanticName(), output.semanticIndex())) + ";");
            }
            line("};");
        }
        if (f.stage() == ShaderStage.COMPUTE && f.workgroupSize() != null) {
            var wg = f.workgroupSize();
            line("[numthreads(" + wg.x() + ", " + wg.y() + ", " + wg.z() + ")]");
        }
        line(result + " " + f.name() + "(" + args + ") {");
        depth++;
        if (outputs) line(result + " stageOut = (" + result + ")0;");
        if (!body(f.body(), outputs)) {
            if (outputs) line("return stageOut;");
            // HLSL still requires a syntactic return on discarded helper paths.
            else if (f.returnType() != null) line("return (" + result + ")0;");
        }
        depth--;
        line("}");
    }

    /// Emits structured statements and reports whether all paths terminate.
    private boolean body(List<Stmt> statements, boolean outputs) {
        boolean done = false;
        for (var stmt : statements) {
            switch (stmt) {
                case VarDecl d -> {
                    String t = type(d.type());
                    line(t + " v_" + d.name() + " = " + (d.init() == null ? "(" + t + ")0" : expr(d.init())) + ";");
                }
                case Assign a -> line("v_" + a.targetName() + (a.swizzle() == null ? "" : "." + a.swizzle())
                        + " = " + expr(a.value()) + ";");
                case StageOutputWrite w -> line("stageOut.a_" + w.output().name() + " = " + expr(w.value()) + ";");
                case If i -> {
                    line("if (" + expr(i.condition()) + ") {");
                    depth++;
                    boolean thenDone = body(i.thenBody(), outputs);
                    depth--;
                    if (!i.elseBody().isEmpty()) {
                        line("} else {");
                        depth++;
                        done = body(i.elseBody(), outputs) && thenDone;
                        depth--;
                    }
                    line("}");
                }
                case ForRange loop -> {
                    String name = "v_" + loop.loopVar();
                    line("[loop] for (int " + name + " = " + TextEmitterSupport.integer(loop.startInclusive())
                            + "; " + name + " < " + TextEmitterSupport.integer(loop.endExclusive())
                            + "; ++" + name + ") {");
                    depth++;
                    body(loop.body(), outputs);
                    depth--;
                    line("}");
                }
                case Return r -> {
                    line("return" + (r.value() != null ? " " + expr(r.value()) : outputs ? " stageOut" : "") + ";");
                    done = true;
                }
                case StorageBufferStore s -> line(s.buffer().name() + "[" + expr(s.index()) + "] = "
                        + expr(s.value()) + ";");
                case StorageTextureStore s -> line(s.texture().name() + "[" + expr(s.coord()) + "] = "
                        + expr(s.value()) + ";");
                case WorkgroupBarrier _ -> line("GroupMemoryBarrierWithGroupSync();");
                case Discard _ -> line("discard;");
            }
        }
        return done;
    }

    /// Preserves source argument order.
    private static String args(List<Expr> values) {
        return values.stream().map(HLSLEmitter::expr).collect(Collectors.joining(", "));
    }

    /// Writes fully parenthesized operators so target precedence cannot change the IR.
    private static String expr(Expr e) {
        return switch (e) {
            case IntLit v -> TextEmitterSupport.integer(v.value());
            case UintLit v -> Integer.toUnsignedString(v.value()) + "u";
            case BoolLit v -> Boolean.toString(v.value());
            case FloatLit v -> Float.toString(v.value()) + "f";
            case VarRef v -> "v_" + v.name();
            case UniformFieldRef v -> member(v.block(), v.field());
            case StageInputRef v -> "stageIn.a_" + v.input().name();
            case Construct c -> {
                if (c.args().size() == 1 && c.args().getFirst().type().isScalar())
                    yield "((" + type(c.type()) + ")(" + expr(c.args().getFirst()) + "))";
                String value = type(c.type()) + "(" + args(c.args()) + ")";
                yield c.type().isMatrix() ? "transpose(" + value + ")" : value;
            }
            case Swizzle s -> "(" + expr(s.value()) + ")." + s.mask();
            case Cast c -> type(c.type()) + "(" + expr(c.value()) + ")";
            case Bitcast c -> "as" + type(c.type().componentType()) + "(" + expr(c.value()) + ")";
            case Unary u -> "(" + switch (u.op()) {
                case NEG -> "-";
                case NOT -> "!";
                case BIT_NOT -> "~";
            } + "(" + expr(u.value()) + "))";
            case Binary b -> "(" + expr(b.left()) + " " + TextEmitterSupport.symbol(b.op()) + " " + expr(b.right()) + ")";
            case Select s -> "(" + expr(s.condition()) + " ? " + expr(s.whenTrue()) + " : " + expr(s.whenFalse()) + ")";
            case IntrinsicCall i -> switch (i.op()) {
                case FRACT -> "frac";
                case MIX -> "lerp";
                default -> i.op().name().toLowerCase(Locale.ROOT);
            } + "(" + args(i.args()) + ")";
            case TexLoad t -> t.texture().name() + ".Load(int3(" + expr(t.coord()) + ", 0))";
            case TexDimensions t -> "dims_" + t.texture().name() + "()";
            case TexSampleLod t -> t.texture().name() + ".SampleLevel(" + t.sampler().name() + ", "
                    + expr(t.uv()) + ", " + expr(t.lod()) + ")";
            case TexSampleCompare t -> t.texture().name() + ".SampleCmpLevelZero(" + t.sampler().name() + ", "
                    + expr(t.uv()) + ", " + expr(t.refDepth()) + ")";
            case StorageBufferLoad s -> s.buffer().name() + "[" + expr(s.index()) + "]";
            case Call c -> c.functionName() + "(" + args(c.args()) + ")";
        };
    }
}
