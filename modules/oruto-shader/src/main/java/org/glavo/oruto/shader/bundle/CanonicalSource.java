package org.glavo.oruto.shader.bundle;

import org.glavo.oruto.shader.ir.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Length-prefixed UTF-8 source identity with explicit node tags and raw float bits.
@NotNullByDefault
final class CanonicalSource {
    /// Canonical tokens. Lengths count UTF-16 code units.
    private final StringBuilder tokens = new StringBuilder();

    /// Encodes independent of the machine locale and graphics targets.
    static byte[] encode(ShaderModule module) {
        var source = new CanonicalSource();
        source.add("OSHD1", module.name(), module.uniforms().size());
        for (var block : module.uniforms()) {
            source.add(block.name(), block.set(), block.binding(), block.hlslRegister(), block.fields().size());
            for (var field : block.fields()) source.add(field.name(), field.type());
        }
        source.add(module.textures().size());
        for (var t : module.textures()) {
            if (t.depth()) source.add(t.name(), t.set(), t.binding(), t.hlslRegister(), t.componentType(), "depth");
            else source.add(t.name(), t.set(), t.binding(), t.hlslRegister(), t.componentType());
        }
        source.add(module.samplers().size());
        for (var s : module.samplers()) {
            if (s.comparison()) source.add(s.name(), s.set(), s.binding(), s.hlslRegister(), "cmp");
            else source.add(s.name(), s.set(), s.binding(), s.hlslRegister());
        }
        if (!module.storageBuffers().isEmpty() || !module.storageTextures().isEmpty()) {
            source.add("storage", module.storageBuffers().size());
            for (var sb : module.storageBuffers()) {
                source.add(sb.name(), sb.set(), sb.binding(), sb.hlslRegister(), sb.elementType(), sb.writable());
            }
            source.add(module.storageTextures().size());
            for (var st : module.storageTextures()) {
                source.add(st.name(), st.set(), st.binding(), st.hlslRegister(), st.componentType());
            }
        }
        source.add(module.functions().size());
        for (var f : module.functions()) {
            source.add(f.name(), f.stage(), f.returnType(), f.parameters().size());
            if (f.workgroupSize() != null) {
                source.add("wg", f.workgroupSize().x(), f.workgroupSize().y(), f.workgroupSize().z());
            }
            for (var p : f.parameters()) source.add(p.name(), p.type());
            source.add(f.inputs().size());
            for (var i : f.inputs()) source.add(i.name(), i.type(), i.builtIn(), i.location(),
                    i.semanticName(), i.semanticIndex(), i.flat(), i.perInstance());
            source.add(f.outputs().size());
            for (var o : f.outputs()) source.add(o.name(), o.type(), o.builtIn(), o.location(),
                    o.semanticName(), o.semanticIndex(), o.flat(), o.perInstance(), o.blendIndex());
            source.body(f.body());
        }
        return source.tokens.toString().getBytes(StandardCharsets.UTF_8);
    }

    /// Null has a separate tag from the empty string.
    private void add(@Nullable Object... values) {
        for (@Nullable Object v : values) {
            if (v == null) tokens.append("-1:");
            else {
                String text = v.toString();
                tokens.append(text.length()).append(':').append(text);
            }
        }
    }

    /// Sequence boundaries distinguish nested selections and loops.
    private void body(@Unmodifiable List<Stmt> body) {
        add(body.size());
        for (var s : body) switch (s) {
            case Stmt.VarDecl v -> { add("local", v.name(), v.type()); expr(v.init()); }
            case Stmt.Assign a -> { add("assign", a.targetName(), a.swizzle()); expr(a.value()); }
            case Stmt.StageOutputWrite o -> { add("write", o.output().name()); expr(o.value()); }
            case Stmt.If i -> { add("if"); expr(i.condition()); body(i.thenBody()); body(i.elseBody()); }
            case Stmt.ForRange r -> { add("for", r.loopVar(), r.startInclusive(), r.endExclusive()); body(r.body()); }
            case Stmt.StorageBufferStore sb -> {
                add("sb_store", sb.buffer().name());
                expr(sb.index());
                expr(sb.value());
            }
            case Stmt.StorageTextureStore st -> {
                add("st_store", st.texture().name());
                expr(st.coord());
                expr(st.value());
            }
            case Stmt.WorkgroupBarrier _ -> add("wg_barrier");
            case Stmt.Discard _ -> add("discard");
            case Stmt.Return r -> { add("return"); expr(r.value()); }
        }
    }

    /// Encodes operands in evaluation order.
    private void args(@Unmodifiable List<Expr> args) {
        add(args.size());
        args.forEach(this::expr);
    }

    /// Resource references use validated declaration names.
    private void expr(@Nullable Expr e) {
        switch (e) {
            case null -> add("void");
            case Expr.BoolLit b -> add("b", b.value());
            case Expr.IntLit i -> add("i", i.value());
            case Expr.UintLit u -> add("u", u.value());
            case Expr.FloatLit f -> add("f", Float.floatToRawIntBits(f.value()));
            case Expr.VarRef v -> add("v", v.name(), v.type());
            case Expr.StageInputRef i -> add("input", i.input().name());
            case Expr.UniformFieldRef f -> add("uniform", f.block().name(), f.field().name());
            case Expr.Construct c -> { add("new", c.type()); args(c.args()); }
            case Expr.Swizzle s -> { add("lanes", s.mask()); expr(s.value()); }
            case Expr.Cast c -> { add("cast", c.type()); expr(c.value()); }
            case Expr.Bitcast c -> { add("bits", c.type()); expr(c.value()); }
            case Expr.Unary u -> { add("unary", u.op()); expr(u.value()); }
            case Expr.Binary b -> { add("binary", b.op()); expr(b.left()); expr(b.right()); }
            case Expr.Select s -> { add("select"); expr(s.condition()); expr(s.whenTrue()); expr(s.whenFalse()); }
            case Expr.IntrinsicCall i -> { add("intrinsic", i.op()); args(i.args()); }
            case Expr.Call c -> { add("call", c.functionName(), c.type()); args(c.args()); }
            case Expr.TexLoad t -> { add("load", t.texture().name()); expr(t.coord()); }
            case Expr.TexDimensions t -> add("size", t.texture().name());
            case Expr.TexSampleLod t -> {
                add("sample", t.texture().name(), t.sampler().name());
                expr(t.uv());
                expr(t.lod());
            }
            case Expr.TexSampleCompare t -> {
                add("sample_cmp", t.texture().name(), t.sampler().name());
                expr(t.uv());
                expr(t.refDepth());
            }
            case Expr.StorageBufferLoad s -> {
                add("sb_load", s.buffer().name());
                expr(s.index());
            }
        }
    }
}
