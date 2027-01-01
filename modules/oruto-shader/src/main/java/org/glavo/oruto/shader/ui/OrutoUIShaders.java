package org.glavo.oruto.shader.ui;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.emit.MSLEmitter;
import org.glavo.oruto.shader.ir.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.shader.ir.ShaderBuiltIn.*;
import static org.glavo.oruto.shader.ir.ShaderStage.*;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.glavo.oruto.shader.ui.UIExpressions.*;

/// Single-source programs for Oruto's four-lane, 64-byte GPU instance format.
@NotNullByDefault
public final class OrutoUIShaders {
    /// Static shader library.
    private OrutoUIShaders() {}

    /// Canonical, validated shader module.
    public static ShaderModule module() { return Source.MODULE; }

    /// All targets, compiled once on demand.
    public static ShaderBundle compileBundle() { return Compiled.BUNDLE; }

    /// Combined SM 5.0 translation unit.
    public static String hlslSource() { return Compiled.HLSL; }

    /// Combined Metal 2.1 translation unit.
    public static String mslSource() { return Compiled.MSL; }

    /// Single-source blending translation unit for Metal 1.1 and drivers without LCD blending.
    public static String mslSourceWithoutLCD() { return SingleSource.MSL; }

    /// Keeps the fallback out of normal bundle compilation.
    @NotNullByDefault
    private static final class SingleSource {
        /// Excludes both LCD stages before layout generation.
        static final String MSL = MSLEmitter.emit(build(false));
    }

    /// Combined WebGPU translation unit.
    public static String wgslSource() { return Compiled.WGSL; }

    /// Standalone Vulkan 1.1 program with the requested entry name.
    public static byte[] spirvBytes(String entryName) {
        return compileBundle().payload(entryName, ShaderTarget.SPIRV_1_3);
    }

    /// Standalone Direct3D 11 SM 5.0 program for the requested entry point.
    public static byte[] dxbcBytes(String entryName) {
        return compileBundle().payload(entryName, ShaderTarget.DXBC_5_0);
    }

    /// Standalone OpenGL 3.3 Core GLSL source for the requested entry point.
    public static String glsl330Source(String entryName) {
        return new String(compileBundle().payload(entryName, ShaderTarget.GLSL_330), StandardCharsets.UTF_8);
    }

    /// Standalone OpenGL ES 3.0 ESSL source for the requested entry point.
    public static String essl300Source(String entryName) {
        return new String(compileBundle().payload(entryName, ShaderTarget.ESSL_3_0), StandardCharsets.UTF_8);
    }

    /// IR construction does not require compilation.
    @NotNullByDefault
    private static final class Source {
        /// Validated UI shader library.
        static final ShaderModule MODULE = build(true);
    }

    /// Thread-safe lazy compilation.
    @NotNullByDefault
    private static final class Compiled {
        /// Immutable payloads shared by all renderers.
        static final ShaderBundle BUNDLE = ShaderBundle.compile("OrutoUI", module());
        /// Shared Metal module for runtime compilation.
        static final String MSL = new String(BUNDLE.payload("vs_sdf_box", ShaderTarget.MSL_2_1), StandardCharsets.UTF_8);
        /// Shared WebGPU module with all twenty-two stages.
        static final String WGSL = new String(BUNDLE.payload("vs_sdf_box", ShaderTarget.WGSL),
                StandardCharsets.UTF_8);
        /// All entries share the same combined HLSL payload.
        static final String HLSL = new String(BUNDLE.payload("vs_sdf_box", ShaderTarget.HLSL_SM_5_0),
                StandardCharsets.UTF_8);
    }

    /// Physical pass origin and pipeline parameters.
    private static final UniformField U = new UniformField("u", VEC4);
    /// Render target size.
    private static final UniformField VIEWPORT = new UniformField("viewportSize", VEC2);
    /// Aligned 32-byte frame block.
    private static final UniformBlock FRAME = new UniformBlock("FrameUniforms", 0, 0, 0,
            List.of(U, VIEWPORT, new UniformField("pad", VEC2)));
    /// Source image or coverage atlas.
    private static final TextureBinding SOURCE = new TextureBinding("texture0", 0, 1, 0, FLOAT);
    /// Gradient ramp or clip mask.
    private static final TextureBinding AUX = new TextureBinding("texture1", 0, 2, 1, FLOAT);
    /// Unmodified destination for separable blending.
    private static final TextureBinding BACKDROP = new TextureBinding("backdrop", 0, 3, 2, FLOAT);
    /// Source filtering.
    private static final SamplerBinding FILTER = new SamplerBinding("sampler0", 0, 4, 0);
    /// Ramp and mask filtering.
    private static final SamplerBinding AUX_FILTER = new SamplerBinding("sampler1", 0, 5, 1);
    /// Pass parameters.
    private static final Expr PARAMS = new Expr.UniformFieldRef(FRAME, U);
    /// Shared scalar zero.
    private static final Expr ZERO = f(0);
    /// Shared scalar one.
    private static final Expr ONE = f(1);
    /// Half-pixel offset.
    private static final Expr HALF = f(0.5f);
    /// Identical lane ordering for each pipeline.
    private static final @Unmodifiable List<String> LANES = List.of("box", "shape", "paint", "extra");
    /// Linear premultiplied fragment color.
    private static final StageOutput COLOR = new StageOutput("color", VEC4, FRAG_COLOR, 0, "SV_Target", 0, false, false);

    /// One mutable construction scope per helper or entry.
    @NotNullByDefault
    private static final class Body {
        /// Parameters in call order.
        private final List<Parameter> parameters = new ArrayList<>();
        /// Ordered operations before freezing the function.
        private final List<Stmt> body = new ArrayList<>();

        /// Appends a read-only argument.
        Expr param(String name, ShaderType type) {
            parameters.add(new Parameter(name, type));
            return new Expr.VarRef(name, type);
        }

        /// Captures a value once in a typed local.
        Expr.VarRef let(String name, Expr value) {
            add(new Stmt.VarDecl(name, value.type(), value));
            return new Expr.VarRef(name, value.type());
        }

        /// Appends a statement.
        void add(Stmt statement) { body.add(statement); }

        /// Emits an early helper return.
        void guard(Expr test, Expr value) { add(when(test, ret(value))); }

        /// Returns a typed helper.
        ShaderFunction helper(String name, Expr result) {
            add(ret(result));
            return new ShaderFunction(name, null, parameters, result.type(), List.of(), List.of(), body);
        }
    }

    /// Common fragment-stage varying references.
    @NotNullByDefault
    private record Fragment(Expr position, Expr box, Expr shape, Expr paint, Expr extra, Expr uv) {
        /// Pixel center in global physical space.
        Expr pixel() { return add(xy(position), xy(PARAMS)); }
    }

    /// Orders helper definitions before entry points.
    private static ShaderModule build(boolean includeLcd) {
        var functions = new ArrayList<>(List.of(evaluatePaint(), boxDistance(), edgeInset(), spanAt(), boxCoverage(),
                cdf(), blurred(), glyphCoverage(), safeUV(),
                srgbToLinear3(), rec2020ToLinear3(), p3ToLinearSRGB(), linearSRGBToP3(),
                rec2020ToLinearSRGB(), linearSRGBToRec2020(), pqToLinear(), nitsToPq(),
                hlgToLinear(), gamutMapRange(),
                imageTap(), sampleImage(), imageCoverage(), blurTap(), meshColor()));
        for (String name : List.of("sdf_box", "sdf_shadow", "sparse_strip", "image_quad", "glyph_quad", "glyph_lcd",
                "layer_composite", "kawase_blur", "triangle_mesh", "optical_glass", "output_resolve")) {
            if (!includeLcd && name.equals("glyph_lcd")) continue;
            functions.add(vertex(name));
            functions.add(fragment(name));
        }
        var module = new ShaderModule("OrutoUI", List.of(FRAME), List.of(SOURCE, AUX, BACKDROP),
                List.of(FILTER, AUX_FILTER), functions);
        ShaderValidator.validate(module);
        return module;
    }

    /// Typed function invocation.
    private static Expr call(String name, ShaderType type, Expr... args) {
        return new Expr.Call(name, type, List.of(args));
    }

    /// Sign-bit test includes the sharp inset shadow encoding of negative zero.
    private static Expr inset(Expr paint) {
        return has(new Expr.Bitcast(UINT, z(paint)), Integer.MIN_VALUE);
    }

    /// Shader input read by index in the current interface.
    private static Expr input(List<StageInput> inputs, int index) {
        return new Expr.StageInputRef(inputs.get(index));
    }

    /// Emits a triangle strip with the same varying ABI for all pipelines.
    private static ShaderFunction vertex(String name) {
        var b = new Body();
        var inputs = new ArrayList<StageInput>();
        var outputs = new ArrayList<StageOutput>();
        outputs.add(new StageOutput("position", VEC4, POSITION, -1, "SV_Position", 0, false, false));
        for (int i = 0; i < LANES.size(); i++) {
            inputs.add(new StageInput(LANES.get(i), VEC4, null, i, "LANE", i, false, true));
            outputs.add(new StageOutput(LANES.get(i), VEC4, null, i, "TEXCOORD", i, true, false));
        }
        inputs.add(new StageInput("id", UINT, VERTEX_INDEX, -1, "SV_VertexID", 0, false, false));
        outputs.add(new StageOutput("uv", VEC2, null, 4, "TEXCOORD", 4, false, false));
        Expr box = input(inputs, 0), shape = input(inputs, 1), paint = input(inputs, 2);
        Expr extra = input(inputs, 3), id = input(inputs, 4);
        var q = b.let("q", v2(cast(FLOAT, bits(id, u(1))), cast(FLOAT, shr(id, u(1)))));
        Expr p;
        switch (name) {
            case "sdf_box", "sdf_shadow" -> {
                Expr origin = xy(box), margin = add(ONE, mul(HALF, x(extra)));
                if (name.equals("sdf_shadow")) {
                    var inner = b.let("inset", inset(paint));
                    margin = choose(inner, ONE, add(add(ONE, max(ZERO, w(paint))), mul(f(3), abs(z(paint)))));
                    origin = choose(inner, origin, add(origin, xy(paint)));
                }
                var m = b.let("margin", margin);
                p = add(sub(origin, m), mul(q, add(zw(box), mul(f(2), m))));
            }
            case "triangle_mesh" -> {
                p = choose(eq(id, u(0)), xy(box), choose(eq(id, u(1)), zw(box), xy(shape)));
                b.add(set(q, choose(eq(id, u(0)), v2(ONE, ZERO),
                        choose(eq(id, u(1)), v2(ZERO, ONE), v2(ZERO, ZERO)))));
            }
            case "optical_glass" -> p = add(sub(xy(box), ONE), mul(q, add(zw(box), f(2))));
            case "sparse_strip" -> p = mix(xy(box), zw(box), q);
            case "image_quad", "glyph_quad", "glyph_lcd" -> {
                // Snap geometry while preserving the original source texel grid.
                var point = b.let("p", add(add(xy(box), mul(q, zw(box))), mul(sw(q, "yx"), zw(extra))));
                Expr edge = mix(floor(point), ceil(point), step(ZERO, mul(sub(q, HALF), zw(box))));
                var snapped = new Expr.VarRef("edge", VEC2);
                b.add(when(and(all(eq(zw(extra), ZERO)), all(ne(zw(box), ZERO))),
                        new Stmt.VarDecl("edge", VEC2, edge),
                        set(q, div(sub(snapped, xy(box)), zw(box))), set(point, snapped)));
                p = point;
            }
            default -> p = add(xy(box), mul(q, zw(box)));
        }
        Expr ndc = add(div(mul(sub(p, xy(PARAMS)), v2(f(2), f(-2))),
                new Expr.UniformFieldRef(FRAME, VIEWPORT)), v2(f(-1), ONE));
        b.add(new Stmt.StageOutputWrite(outputs.getFirst(), v4(ndc, ZERO, ONE)));
        for (int i = 0; i < LANES.size(); i++) b.add(new Stmt.StageOutputWrite(outputs.get(i + 1), input(inputs, i)));
        b.add(new Stmt.StageOutputWrite(outputs.getLast(), name.equals("triangle_mesh") ? q :
                name.equals("optical_glass") ? div(sub(p, xy(PARAMS)), new Expr.UniformFieldRef(FRAME, VIEWPORT)) :
                mix(xy(shape), zw(shape), q)));
        b.add(new Stmt.Return(null));
        return new ShaderFunction("vs_" + name, VERTEX, List.of(), null, inputs, outputs, b.body);
    }

    /// Receives four flat lanes and smooth texture coordinates.
    private static ShaderFunction fragment(String name) {
        var b = new Body();
        var inputs = new ArrayList<StageInput>();
        inputs.add(new StageInput("position", VEC4, FRAG_COORD, -1, "SV_Position", 0, false, false));
        for (int i = 0; i < LANES.size(); i++)
            inputs.add(new StageInput(LANES.get(i), VEC4, null, i, "TEXCOORD", i, true, false));
        inputs.add(new StageInput("uv", VEC2, null, 4, "TEXCOORD", 4, false, false));
        var v = new Fragment(input(inputs, 0), input(inputs, 1), input(inputs, 2), input(inputs, 3),
                input(inputs, 4), input(inputs, 5));
        if (name.equals("glyph_lcd")) {
            var mask = new StageOutput("mask", VEC4, FRAG_COLOR, 0, "SV_Target", 1, false, false, 1);
            var uv = call("safeUV", VEC2, v.shape, v.uv, dimensions());
            var cov = b.let("coverage", mul(new Expr.TexSampleLod(SOURCE, FILTER, uv, ZERO), x(v.extra)));
            b.add(new Stmt.StageOutputWrite(COLOR, mul(v.paint, cov)));
            b.add(new Stmt.StageOutputWrite(mask, mul(a(v.paint), cov)));
            b.add(new Stmt.Return(null));
            return new ShaderFunction("ps_" + name, FRAGMENT, List.of(), null, inputs, List.of(COLOR, mask), b.body);
        }
        Expr result = switch (name) {
            case "sdf_box" -> box(b, v);
            case "sdf_shadow" -> shadow(b, v);
            case "sparse_strip" -> strip(b, v);
            case "image_quad", "glyph_quad" -> image(b, v, name.equals("glyph_quad"));
            case "layer_composite" -> layer(b, v);
            case "kawase_blur" -> kawase(b, v);
            case "triangle_mesh" -> mesh(b, v);
            case "optical_glass" -> glass(b, v);
            case "output_resolve" -> outputResolve(b, v);
            default -> throw new IllegalArgumentException(name);
        };
        b.add(new Stmt.StageOutputWrite(COLOR, result));
        b.add(new Stmt.Return(null));
        return new ShaderFunction("ps_" + name, FRAGMENT, List.of(), null, inputs, List.of(COLOR), b.body);
    }

    /// Resolves solid paint or a premultiplied linear ramp with spread modes.
    private static ShaderFunction evaluatePaint() {
        var b = new Body();
        Expr paint = b.param("paint", VEC4), flags = b.param("flags", UINT);
        Expr row = b.param("rowV", FLOAT), p = b.param("p", VEC2);
        b.guard(eq(bits(flags, u(6)), u(0)), paint);
        var d = b.let("d", sub(zw(paint), xy(paint)));
        Expr delta = sub(p, xy(paint));
        var t = b.let("t", choose(has(flags, 2), div(dot(delta, d), max(dot(d, d), f(1e-12f))),
                length(div(delta, max(zw(paint), f(1e-6f))))));
        Expr reflected = sub(ONE, abs(sub(mul(fract(mul(t, HALF)), f(2)), ONE)));
        b.add(new Stmt.If(has(flags, 8), List.of(set(t, fract(t))), List.of(when(has(flags, 16), set(t, reflected)))));
        Expr uv = v2(div(add(mul(saturate(t), f(255)), HALF), f(256)), row);
        return b.helper("evaluatePaint", new Expr.TexSampleLod(AUX, AUX_FILTER, uv, ZERO));
    }

    /// Signed distance to independently rounded corners, taking the max over edges and all quadrants.
    private static ShaderFunction boxDistance() {
        var b = new Body();
        Expr p = b.param("p", VEC2), size = b.param("size", VEC2), r = b.param("r", VEC4);
        var q = b.let("b", sub(size, p));
        var d = b.let("d", max(max(neg(x(p)), neg(x(q))), max(neg(y(p)), neg(y(q)))));
        corner(b, d, x(p), y(p), x(r));
        corner(b, d, x(q), y(p), y(r));
        corner(b, d, x(q), y(q), z(r));
        corner(b, d, x(p), y(q), w(r));
        return b.helper("boxDistance", d);
    }

    /// Combines the arc distance inside a corner quadrant with the running maximum.
    private static void corner(Body b, Expr.VarRef d, Expr x, Expr y, Expr r) {
        b.add(when(and(lt(x, r), lt(y, r)), set(d, max(d, sub(length(sub(v2(x, y), r)), r)))));
    }

    /// Horizontal inset at a slice through a circular corner.
    private static ShaderFunction edgeInset() {
        var b = new Body();
        Expr r = b.param("r", FLOAT), y = b.param("y", FLOAT);
        return b.helper("edgeInset", choose(ge(y, r), ZERO, sub(r, sqrt(max(ZERO, mul(y, sub(mul(f(2), r), y)))))));
    }

    /// Left and right endpoints of the rounded rectangle at a given ordinate.
    private static ShaderFunction spanAt() {
        var b = new Body();
        Expr v = b.param("v", FLOAT), size = b.param("size", VEC2), r = b.param("r", VEC4);
        var y = b.let("y", sub(y(size), v));
        return b.helper("spanAt", v2(
                add(call("edgeInset", FLOAT, x(r), v), call("edgeInset", FLOAT, w(r), y)),
                sub(sub(x(size), call("edgeInset", FLOAT, y(r), v)), call("edgeInset", FLOAT, z(r), y))));
    }

    /// Whether the vertical sampling interval excludes both corner bands.
    private static Expr vertical(Expr lo, Expr hi, Expr size, Expr r) {
        return and(ge(lo, max(x(r), y(r))), ge(sub(y(size), hi), max(w(r), z(r))));
    }

    /// Sample ordinate for the current loop iteration.
    private static Expr ordinate(Expr lo, Expr hi, Expr offset, int count) {
        return mix(lo, hi, div(add(cast(FLOAT, new Expr.VarRef("i", INT)), offset), f(count)));
    }

    /// Exact straight-edge area and sixteen midpoint slices near a curved edge.
    private static ShaderFunction boxCoverage() {
        var b = new Body();
        Expr p = b.param("p", VEC2), size = b.param("size", VEC2), r = b.param("r", VEC4), d = b.param("d", FLOAT);
        b.guard(ge(d, f(0.707107f)), ZERO);
        b.guard(le(d, f(-0.707107f)), ONE);
        var lo = b.let("lo", max(ZERO, sub(y(p), HALF)));
        var hi = b.let("hi", min(y(size), add(y(p), HALF)));
        b.guard(ge(lo, hi), ZERO);
        var l = b.let("l", sub(x(p), HALF));
        var h = b.let("h", add(x(p), HALF));
        b.guard(or(vertical(lo, hi, size, r), and(ge(l, max(x(r), w(r))), ge(sub(x(size), h), max(y(r), z(r))))),
                saturate(mul(sub(min(x(size), h), max(ZERO, l)), sub(hi, lo))));
        var sum = b.let("sum", ZERO);
        var span = new Expr.VarRef("span", VEC2);
        b.add(new Stmt.ForRange("i", 0, 16, List.of(
                new Stmt.VarDecl("span", VEC2, call("spanAt", VEC2, ordinate(lo, hi, HALF, 16), size, r)),
                set(sum, add(sum, max(ZERO, sub(min(h, y(span)), max(l, x(span)))))))));
        return b.helper("boxCoverage", saturate(div(mul(sum, sub(hi, lo)), f(16))));
    }

    /// Centered border or filled box with analytical antialiasing.
    private static Expr box(Body b, Fragment v) {
        var p = b.let("p", v.pixel());
        var local = b.let("local", sub(p, xy(v.box)));
        var flags = b.let("flags", cast(UINT, z(v.extra)));
        var d = b.let("d", call("boxDistance", FLOAT, local, zw(v.box), v.shape));
        var alpha = b.let("alpha", choose(has(flags, 1), saturate(add(sub(HALF, abs(d)), mul(x(v.extra), HALF))),
                call("boxCoverage", FLOAT, local, zw(v.box), v.shape, d)));
        b.add(when(le(alpha, ZERO), new Stmt.Discard()));
        return mul(alpha, call("evaluatePaint", VEC4, v.paint, flags, y(v.extra), p));
    }

    /// Normal CDF approximation used by both shadow integrals.
    private static ShaderFunction cdf() {
        var b = new Body();
        Expr x = b.param("x", FLOAT);
        b.guard(ge(x, f(5)), ONE);
        b.guard(le(x, f(-5)), ZERO);
        var t = b.let("t", mul(abs(x), f(0.707106781f)));
        Expr poly = f(0.078108f);
        for (float k : new float[]{0.000972f, 0.230389f, 0.278393f, 1}) poly = add(f(k), mul(t, poly));
        var v = b.let("v", poly);
        var tail = b.let("tail", div(HALF, mul(mul(mul(v, v), v), v)));
        return b.helper("cdf", choose(lt(x, ZERO), tail, sub(ONE, tail)));
    }

    /// Normal mass below a scaled endpoint.
    private static Expr cumulative(Expr delta, Expr sigma) {
        return call("cdf", FLOAT, div(delta, sigma));
    }

    /// Integrates a blurred rounded box with eight vertical intervals.
    private static ShaderFunction blurred() {
        var b = new Body();
        Expr p = b.param("p", VEC2), size = b.param("size", VEC2), r = b.param("r", VEC4);
        Expr sigma = b.param("sigma", FLOAT);
        b.guard(le(min(x(size), y(size)), ZERO), ZERO);
        var d = b.let("d", call("boxDistance", FLOAT, p, size, r));
        b.guard(eq(sigma, ZERO), saturate(sub(HALF, d)));
        Expr halo = mul(f(4), sigma);
        b.guard(ge(d, halo), ZERO);
        b.guard(le(d, neg(halo)), ONE);
        var lo = b.let("lo", max(ZERO, sub(y(p), halo)));
        var hi = b.let("hi", min(y(size), add(y(p), halo)));
        Expr horizontal = and(ge(x(p), add(max(x(r), w(r)), halo)),
                ge(sub(x(size), x(p)), add(max(y(r), z(r)), halo)));
        b.guard(or(vertical(lo, hi, size, r), horizontal), saturate(mul(
                sub(cumulative(sub(y(size), y(p)), sigma), cumulative(neg(y(p)), sigma)),
                sub(cumulative(sub(x(size), x(p)), sigma), cumulative(neg(x(p)), sigma)))));
        var sum = b.let("sum", ZERO);
        var prev = b.let("prev", cumulative(sub(lo, y(p)), sigma));
        var span = new Expr.VarRef("span", VEC2);
        var next = new Expr.VarRef("next", FLOAT);
        Expr weight = sub(cumulative(sub(y(span), x(p)), sigma), cumulative(sub(x(span), x(p)), sigma));
        b.add(new Stmt.ForRange("i", 0, 8, List.of(
                new Stmt.VarDecl("span", VEC2, call("spanAt", VEC2, ordinate(lo, hi, HALF, 8), size, r)),
                new Stmt.VarDecl("next", FLOAT, cumulative(sub(ordinate(lo, hi, ONE, 8), y(p)), sigma)),
                set(sum, add(sum, mul(sub(next, prev), weight))), set(prev, next))));
        return b.helper("blurred", saturate(sum));
    }

    /// Inset shadows intersect the original box, outer shadows exclude it.
    private static Expr shadow(Body b, Fragment v) {
        var inner = b.let("inset", inset(v.paint));
        var local = b.let("local", sub(v.pixel(), xy(v.box)));
        Expr distance = call("boxDistance", FLOAT, local, zw(v.box), v.shape);
        var alpha = b.let("alpha", call("boxCoverage", FLOAT, local, zw(v.box), v.shape, distance));
        var spread = b.let("spread", choose(inner, neg(w(v.paint)), w(v.paint)));
        var size = b.let("size", add(zw(v.box), mul(f(2), spread)));
        var rawRadii = b.let("rawRadii", max(ZERO, add(v.shape, spread)));
        var safeW = b.let("safeW", max(ZERO, x(size)));
        var safeH = b.let("safeH", max(ZERO, y(size)));
        Expr scaleH = min(div(safeW, max(add(x(rawRadii), y(rawRadii)), f(1e-6f))),
                div(safeW, max(add(w(rawRadii), z(rawRadii)), f(1e-6f))));
        Expr scaleV = min(div(safeH, max(add(x(rawRadii), w(rawRadii)), f(1e-6f))),
                div(safeH, max(add(y(rawRadii), z(rawRadii)), f(1e-6f))));
        var r = b.let("r", mul(rawRadii, min(ONE, min(scaleH, scaleV))));
        var a = b.let("a", call("blurred", FLOAT, add(sub(local, xy(v.paint)), spread), size, r, mul(abs(z(v.paint)), HALF)));
        return mul(v.extra, choose(inner, mul(sub(ONE, a), alpha), mul(a, sub(ONE, alpha))));
    }


    /// Bright, small glyphs receive an antialiasing correction in linear light.
    private static ShaderFunction glyphCoverage() {
        var b = new Body();
        Expr alpha = b.param("alpha", FLOAT), paint = b.param("paint", VEC4), ppem = b.param("ppem", FLOAT);
        b.guard(le(ppem, ZERO), alpha);
        Expr weights = v3(f(0.2126f), f(0.7152f), f(0.0722f));
        var l = b.let("l", div(dot(rgb(paint), weights), max(f(1e-8f), a(paint))));
        var strength = b.let("strength", mul(mul(f(0.32f), saturate(div(sub(l, f(0.35f)), f(0.65f)))),
                saturate(div(sub(f(48), ppem), f(32)))));
        return b.helper("glyphCoverage", add(alpha, mul(mul(strength, alpha), sub(ONE, alpha))));
    }

    /// Integer addressing keeps repeated columns and microtile borders exact.
    private static Expr strip(Body b, Fragment v) {
        var p = b.let("p", v.pixel());
        var zeroCell = b.let("zeroCell", i2(cast(INT, u(0)), cast(INT, u(0))));
        var cell = b.let("cell", cast(UVEC2, max(zeroCell,
                sub(cast(IVEC2, floor(p)), cast(IVEC2, xy(v.box))))));
        var pitch = b.let("pitch", cast(UINT, y(v.shape)));
        var width = b.let("width", cast(UINT, z(v.shape)));
        var idx = b.let("idx", add(add(cast(UINT, x(v.shape)), mul(y(cell), pitch)),
                choose(eq(pitch, u(1)), u(0), x(cell))));
        Expr address = i2(cast(INT, mod(idx, width)), cast(INT, div(idx, width)));
        var alpha = b.let("alpha", x(new Expr.TexLoad(SOURCE, address)));
        var paint = b.let("resolved", call("evaluatePaint", VEC4, v.paint, cast(UINT, w(v.shape)), x(v.extra), p));
        return mul(call("glyphCoverage", FLOAT, alpha, paint, y(v.extra)), paint);
    }

    /// Clamps to texel centers inside the source rectangle, including reversed axes.
    private static ShaderFunction safeUV() {
        var b = new Body();
        Expr shape = b.param("shape", VEC4), uv = b.param("uv", VEC2), size = b.param("size", VEC2);
        var mid = b.let("mid", mul(add(xy(shape), zw(shape)), HALF));
        var extent = b.let("extent", max(ZERO, sub(mul(abs(sub(zw(shape), xy(shape))), HALF), div(HALF, size))));
        return b.helper("safeUV", clamp(uv, sub(mid, extent), add(mid, extent)));
    }

    /// Signed IEC 61966-2-1 sRGB EOTF for a triplet.
    private static ShaderFunction srgbToLinear3() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        var a = b.let("a", abs(c));
        Expr mag = mix(div(a, f(12.92f)), pow(abs(div(add(a, f(0.055f)), f(1.055f))), f(2.4f)),
                step(f(0.04045f), a));
        return b.helper("srgbToLinear3", choose(lt(c, v3(ZERO)), neg(mag), mag));
    }

    /// Signed ITU-R BT.2020 EOTF for a triplet.
    private static ShaderFunction rec2020ToLinear3() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        var a = b.let("a", abs(c));
        Expr mag = mix(div(a, f(4.5f)), pow(abs(div(add(a, f(0.0992968268f)), f(1.0992968268f))), f(1f / 0.45f)),
                step(f(0.08145f), a));
        return b.helper("rec2020ToLinear3", choose(lt(c, v3(ZERO)), neg(mag), mag));
    }

    /// Transforms linear Display P3 RGB to linear sRGB (D65).
    private static ShaderFunction p3ToLinearSRGB() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        return b.helper("p3ToLinearSrgb", v3(
                dot(c, v3(f(1.224940176f), f(-0.224940176f), ZERO)),
                dot(c, v3(f(-0.042056955f), f(1.042056955f), ZERO)),
                dot(c, v3(f(-0.019637555f), f(-0.078636046f), f(1.098273601f)))));
    }

    /// Transforms linear sRGB to linear Display P3 RGB (D65).
    private static ShaderFunction linearSRGBToP3() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        return b.helper("linearSrgbToP3", v3(
                dot(c, v3(f(0.822461969f), f(0.177538031f), ZERO)),
                dot(c, v3(f(0.033194199f), f(0.966805801f), ZERO)),
                dot(c, v3(f(0.017082791f), f(0.072397441f), f(0.910519768f)))));
    }

    /// Transforms linear Rec.2020 RGB to linear sRGB (D65).
    private static ShaderFunction rec2020ToLinearSRGB() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        return b.helper("rec2020ToLinearSrgb", v3(
                dot(c, v3(f(1.660491002f), f(-0.587641139f), f(-0.072849863f))),
                dot(c, v3(f(-0.124550475f), f(1.132899897f), f(-0.008349422f))),
                dot(c, v3(f(-0.018150763f), f(-0.100578898f), f(1.118729661f)))));
    }

    /// Transforms linear sRGB to linear Rec.2020 RGB (D65).
    private static ShaderFunction linearSRGBToRec2020() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        return b.helper("linearSrgbToRec2020", v3(
                dot(c, v3(f(0.627403896f), f(0.329283038f), f(0.043313066f))),
                dot(c, v3(f(0.069097289f), f(0.919540395f), f(0.011362316f))),
                dot(c, v3(f(0.016391439f), f(0.088013308f), f(0.895595253f)))));
    }

    /// SMPTE ST.2084 PQ EOTF normalized by reference SDR white (203 nits).
    private static ShaderFunction pqToLinear() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        var v = b.let("v", saturate(c));
        var p = b.let("p", pow(abs(v), f(1f / 78.84375f)));
        var num = b.let("num", max(sub(p, f(0.8359375f)), v3(ZERO)));
        var den = b.let("den", max(sub(f(18.8515625f), mul(f(18.6875f), p)), v3(f(1e-6f))));
        var nits = b.let("nits", mul(f(10000f), pow(abs(div(num, den)), f(1f / 0.1593017578125f))));
        return b.helper("pqToLinear", div(nits, f(203f)));
    }

    /// Inverse SMPTE ST.2084 PQ EOTF from absolute luminance in nits.
    private static ShaderFunction nitsToPq() {
        var b = new Body();
        Expr nits = b.param("nits", VEC3);
        var y = b.let("y", saturate(div(max(nits, v3(ZERO)), f(10000f))));
        var ym1 = b.let("ym1", pow(abs(y), f(0.1593017578125f)));
        var num = b.let("num", add(f(0.8359375f), mul(f(18.8515625f), ym1)));
        var den = b.let("den", add(ONE, mul(f(18.6875f), ym1)));
        return b.helper("nitsToPq", saturate(pow(abs(div(num, den)), f(78.84375f))));
    }

    /// BT.2100 HLG inverse OETF with nominal 1000-nit BT.2408 OOTF normalized by 203 nits.
    private static ShaderFunction hlgToLinear() {
        var b = new Body();
        Expr c = b.param("c", VEC3);
        var v = b.let("v", saturate(c));
        var lo = b.let("lo", div(mul(v, v), f(3f)));
        var hi = b.let("hi", div(add(pow(f(2.718281828f), div(sub(v, f(0.55991073f)), f(0.17883277f))),
                f(0.28466892f)), f(12f)));
        var sr = b.let("sr", mix(lo, hi, step(f(0.5000001f), v)));
        var ys = b.let("ys", dot(sr, v3(f(0.2627f), f(0.6780f), f(0.0593f))));
        var scale = b.let("scale", choose(lt(ZERO, ys),
                mul(f(1000f / 203f), pow(abs(max(ys, f(1e-8f))), f(0.2f))), ZERO));
        return b.helper("hlgToLinear", mul(sr, scale));
    }

    /// Smoothly desaturates out-of-gamut RGB values toward luminance inside [0, limit].
    private static ShaderFunction gamutMapRange() {
        var b = new Body();
        Expr c = b.param("c", VEC3), limit = b.param("limit", FLOAT), lw = b.param("lw", VEC3);
        var luma = b.let("luma", clamp(dot(c, lw), ZERO, limit));
        var t = b.let("t", ONE);
        for (String lane : List.of("x", "y", "z")) {
            Expr ch = sw(c, lane);
            b.add(when(and(lt(ch, ZERO), lt(ch, luma)),
                    set(t, min(t, div(luma, max(sub(luma, ch), f(1e-8f)))))));
            b.add(when(and(lt(limit, ch), lt(luma, ch)),
                    set(t, min(t, div(sub(limit, luma), max(sub(ch, luma), f(1e-8f)))))));
        }
        return b.helper("gamutMapRange", clamp(add(v3(luma), mul(t, sub(c, v3(luma)))), v3(ZERO), v3(limit)));
    }

    /// Decodes the source texel into extended linear sRGB before bilinear interpolation.
    private static ShaderFunction imageTap() {
        var b = new Body();
        Expr texel = b.param("texel", IVEC2), flags = b.param("flags", UINT);
        var straight = b.let("straight", has(flags, 1));
        var colorMode = b.let("colorMode", bits(shr(flags, u(2)), u(7)));
        var c = b.let("c", new Expr.TexLoad(SOURCE, texel));
        var assoc = b.let("assoc", choose(straight, v4(mul(rgb(c), a(c)), a(c)), c));
        b.guard(or(or(eq(colorMode, u(1)), eq(colorMode, u(4))),
                and(eq(colorMode, u(0)), has(cast(UINT, w(PARAMS)), 2))), assoc);
        var out = b.let("outTap", v4(ZERO));
        var extended = new Body();
        var unpremul = extended.let("extRgb", choose(straight, rgb(c), div(rgb(c), max(a(c), f(1e-8f)))));
        var mapped = extended.let("mapped", unpremul);
        extended.add(when(eq(colorMode, u(2)), set(mapped, call("p3ToLinearSrgb", VEC3, call("srgbToLinear3", VEC3, unpremul)))));
        extended.add(when(eq(colorMode, u(3)), set(mapped, call("rec2020ToLinearSrgb", VEC3, call("rec2020ToLinear3", VEC3, unpremul)))));
        extended.add(when(eq(colorMode, u(5)), set(mapped, call("rec2020ToLinearSrgb", VEC3, call("pqToLinear", VEC3, unpremul)))));
        extended.add(when(eq(colorMode, u(6)), set(mapped, call("rec2020ToLinearSrgb", VEC3, call("hlgToLinear", VEC3, unpremul)))));
        extended.add(set(out, v4(mul(mapped, a(c)), a(c))));
        var srgb = new Body();
        var color = srgb.let("rgb", choose(straight, rgb(c), saturate(div(rgb(c), max(a(c), f(1e-8f))))));
        Expr gamma = pow(abs(div(add(color, f(0.055f)), f(1.055f))), f(2.4f));
        var decoded = srgb.let("decoded", mix(div(color, f(12.92f)), gamma, step(f(0.04045f), color)));
        // Shared sRGB render targets encode RGB after linear premultiplication.
        srgb.add(set(out, v4(choose(has(flags, 2), decoded, mul(decoded, a(c))), a(c))));
        b.add(new Stmt.If(eq(colorMode, u(0)), srgb.body, extended.body));
        return b.helper("imageTap", out);
    }

    /// Physical source dimensions for texel addressing.
    private static Expr dimensions() { return cast(VEC2, new Expr.TexDimensions(SOURCE)); }

    /// Nearest or bilinear image sample with tint and opacity.
    private static ShaderFunction sampleImage() {
        var b = new Body();
        Expr shape = b.param("shape", VEC4), uv = b.param("uv", VEC2);
        Expr paint = b.param("paint", VEC4), extra = b.param("extra", VEC4);
        var flags = b.let("flags", cast(UINT, y(extra)));
        var size = b.let("size", dimensions());
        var p = b.let("p", mul(call("safeUV", VEC2, shape, uv, size), size));
        Expr zeroInt = cast(INT, u(0));
        Expr oneInt = cast(INT, u(1));
        var texZero = b.let("texZero", i2(zeroInt, zeroInt));
        var texLast = b.let("texLast", max(texZero, sub(cast(IVEC2, size), i2(oneInt, oneInt))));
        var minTexel = b.let("minTexel", clamp(cast(IVEC2, floor(mul(min(xy(shape), zw(shape)), size))), texZero, texLast));
        var maxTexel = b.let("maxTexel", clamp(max(minTexel, sub(cast(IVEC2, ceil(mul(max(xy(shape), zw(shape)), size))), i2(oneInt, oneInt))), minTexel, texLast));
        var tint = b.let("tint", mul(paint, x(extra)));
        // A single initialized result avoids FXC's uninitialized early-return diagnostic.
        var result = b.let("result", v4(ZERO));
        var linear = new Body();
        linear.add(set(p, sub(p, HALF)));
        var lo = linear.let("lo", clamp(cast(IVEC2, floor(p)), minTexel, maxTexel));
        var hi = linear.let("hi", clamp(cast(IVEC2, ceil(p)), minTexel, maxTexel));
        var fraction = linear.let("fraction", fract(p));
        Expr top = mix(call("imageTap", VEC4, lo, flags),
                call("imageTap", VEC4, i2(x(hi), y(lo)), flags), x(fraction));
        Expr bottom = mix(call("imageTap", VEC4, i2(x(lo), y(hi)), flags),
                call("imageTap", VEC4, hi, flags), x(fraction));
        linear.add(set(result, mix(top, bottom, y(fraction))));
        b.add(new Stmt.If(eq(bits(cast(UINT, w(PARAMS)), u(1)), u(0)),
                List.of(set(result, call("imageTap", VEC4, clamp(cast(IVEC2, p), minTexel, maxTexel), flags))), linear.body));
        return b.helper("sampleImage", mul(result, tint));
    }

    /// Fractional edge area for axis-aligned image quads.
    private static ShaderFunction imageCoverage() {
        var b = new Body();
        Expr box = b.param("box", VEC4), extra = b.param("extra", VEC4), p = b.param("p", VEC2);
        b.guard(any(ne(zw(extra), ZERO)), ONE);
        var end = b.let("end", add(xy(box), zw(box)));
        var area = b.let("area", saturate(sub(min(add(p, HALF), max(xy(box), end)),
                max(sub(p, HALF), min(xy(box), end)))));
        return b.helper("imageCoverage", mul(x(area), y(area)));
    }

    /// Writes a fragment and terminates its block.
    private static Stmt finish(Expr condition, Expr value) {
        return when(condition, new Stmt.StageOutputWrite(COLOR, value), new Stmt.Return(null));
    }

    /// Color glyphs follow the image path, monochrome glyphs use the coverage atlas.
    private static Expr image(Body b, Fragment v, boolean glyph) {
        var coverage = b.let("coverage", call("imageCoverage", FLOAT, v.box, v.extra, v.pixel()));
        Expr image = mul(call("sampleImage", VEC4, v.shape, v.uv, v.paint, v.extra), coverage);
        if (!glyph) return image;
        b.add(finish(lt(w(PARAMS), f(4)), image));
        Expr uv = call("safeUV", VEC2, v.shape, v.uv, dimensions());
        var alpha = b.let("alpha", x(new Expr.TexSampleLod(SOURCE, FILTER, uv, ZERO)));
        Expr corrected = call("glyphCoverage", FLOAT, alpha, v.paint, max(y(v.extra), ZERO));
        return mul(mul(mul(corrected, v.paint), x(v.extra)), coverage);
    }

    /// Composites separable blend modes against a snapshot of the destination.
    private static Expr layer(Body b, Fragment v) {
        Expr mode = z(PARAMS);
        b.add(finish(eq(mode, f(-1)), v4(ZERO, ZERO, ZERO, x(v.paint))));
        var s = b.let("s", mul(new Expr.TexSampleLod(SOURCE, FILTER, v.uv, ZERO), x(v.paint)));
        b.add(when(has(cast(UINT, w(v.paint)), 1), set(s, mul(s, a(new Expr.TexSampleLod(AUX, AUX_FILTER, v.uv, ZERO))))));
        return compositeColor(b, v, s);
    }

    /// Advanced blend colors read the destination before the draw.
    private static Expr compositeColor(Body b, Fragment v, Expr s) {
        Expr mode = z(PARAMS);
        b.add(finish(eq(mode, ZERO), s));
        var d = b.let("d", new Expr.TexLoad(BACKDROP, cast(IVEC2, xy(v.position))));
        b.add(finish(eq(mode, f(5)), add(s, mul(d, sub(ONE, a(s))))));
        var product = b.let("product", mul(rgb(s), rgb(d)));
        var left = b.let("left", mul(rgb(s), a(d)));
        var right = b.let("right", mul(rgb(d), a(s)));
        var overlap = b.let("overlap", product);
        Expr bright = sub(mul(f(2), sub(add(left, right), product)), mul(a(s), a(d)));
        b.add(when(eq(mode, f(2)), set(overlap, mix(mul(f(2), product), bright, step(a(d), mul(f(2), rgb(d)))))));
        b.add(when(eq(mode, f(3)), set(overlap, min(left, right))));
        b.add(when(eq(mode, f(4)), set(overlap, max(left, right))));
        Expr outside = add(mul(rgb(s), sub(ONE, a(d))), mul(rgb(d), sub(ONE, a(s))));
        return v4(add(outside, overlap), add(a(s), mul(a(d), sub(ONE, a(s)))));
    }

    /// Clamped tap in a pooled render target.
    private static ShaderFunction blurTap() {
        var b = new Body();
        Expr shape = b.param("shape", VEC4), uv = b.param("uv", VEC2);
        Expr delta = b.param("delta", VEC2), size = b.param("size", VEC2);
        Expr sample = call("safeUV", VEC2, shape, add(uv, delta), size);
        return b.helper("blurTap", new Expr.TexSampleLod(SOURCE, FILTER, sample, ZERO));
    }

    /// Nine-tap separable-equivalent Gaussian tent blur clamped to valid attachment UVs.
    private static Expr kawase(Body b, Fragment v) {
        var d = b.let("d", sw(v.paint, "yz"));
        var size = b.let("size", dimensions());
        var bounds = b.let("bounds", choose(ne(z(v.extra), ZERO), v.extra, v.shape));
        var dx = b.let("dx", v2(x(d), ZERO));
        var dy = b.let("dy", v2(ZERO, y(d)));
        var diag = b.let("diag", v2(neg(x(d)), y(d)));
        Expr axial = add(
                add(call("blurTap", VEC4, bounds, v.uv, dx, size), call("blurTap", VEC4, bounds, v.uv, neg(dx), size)),
                add(call("blurTap", VEC4, bounds, v.uv, dy, size), call("blurTap", VEC4, bounds, v.uv, neg(dy), size)));
        Expr corners = add(
                add(call("blurTap", VEC4, bounds, v.uv, d, size), call("blurTap", VEC4, bounds, v.uv, neg(d), size)),
                add(call("blurTap", VEC4, bounds, v.uv, diag, size), call("blurTap", VEC4, bounds, v.uv, neg(diag), size)));
        Expr sum = add(add(mul(f(4), call("blurTap", VEC4, bounds, v.uv, v2(ZERO, ZERO), size)),
                mul(f(2), axial)), corners);
        return mul(sum, div(x(v.paint), f(16)));
    }

    /// Converts a packed straight sRGB vertex to premultiplied linear light.
    private static ShaderFunction meshColor() {
        var b = new Body();
        var packed = b.let("packedColor", new Expr.Bitcast(UINT, b.param("rawColor", FLOAT)));
        var c = b.let("channels", div(v3(cast(FLOAT, bits(packed, u(255))),
                cast(FLOAT, bits(shr(packed, u(8)), u(255))),
                cast(FLOAT, bits(shr(packed, u(16)), u(255)))), f(255)));
        var alpha = b.let("opacity", div(cast(FLOAT, shr(packed, u(24))), f(255)));
        Expr gamma = pow(abs(div(add(c, f(0.055f)), f(1.055f))), f(2.4f));
        return b.helper("meshColor", v4(mul(mix(div(c, f(12.92f)), gamma, step(f(0.04045f), c)), alpha), alpha));
    }

    /// Smooth barycentric weights interpolate both color and UV.
    private static Expr mesh(Body b, Fragment v) {
        b.add(finish(eq(z(PARAMS), f(-1)), v4(ZERO, ZERO, ZERO, w(v.extra))));
        Expr r = x(v.uv), s = y(v.uv);
        var t = b.let("third", sub(sub(ONE, r), s));
        var tint = b.let("tint", mul(w(v.extra), add(add(mul(r, call("meshColor", VEC4, x(v.extra))),
                mul(s, call("meshColor", VEC4, y(v.extra)))), mul(t, call("meshColor", VEC4, z(v.extra))))));
        Expr flags = cast(UINT, w(PARAMS));
        Expr uv = add(add(mul(r, xy(v.paint)), mul(s, zw(v.paint))), mul(t, zw(v.shape)));
        b.add(when(has(flags, 4), set(tint, call("sampleImage", VEC4, v4(ZERO, ZERO, ONE, ONE),
                uv, tint, v4(ONE, choose(has(flags, 8), ONE, ZERO), ZERO, ZERO)))));
        return compositeColor(b, v, tint);
    }

    /// Symmetric half-pixel gradient of the rounded boundary.
    private static Expr gradient(Fragment v, Expr local, Expr step) {
        return sub(call("boxDistance", FLOAT, add(local, step), zw(v.box), v.shape),
                call("boxDistance", FLOAT, sub(local, step), zw(v.box), v.shape));
    }

    /// Physical 3D convex squircle bevel refraction, continuous dispersion, vibrancy, and dual-lobe specular.
    private static Expr glass(Body b, Fragment v) {
        var local = b.let("lensPoint", sub(v.pixel(), xy(v.box)));
        var boxSize = b.let("boxSize", zw(v.box));
        var d = b.let("distanceToEdge", call("boxDistance", FLOAT, local, boxSize, v.shape));
        var alpha = b.let("coverage", call("boxCoverage", FLOAT, local, boxSize, v.shape, d));
        b.add(when(le(alpha, ZERO), new Stmt.Discard()));
        var grad = b.let("grad", v2(gradient(v, local, v2(HALF, ZERO)), gradient(v, local, v2(ZERO, HALF))));
        var n = b.let("normalDir", div(grad, max(length(grad), f(1e-5f))));
        // Superellipse bevel profile and Snell refraction (IOR 1.52 -> 1/IOR = 0.6578947).
        var t = b.let("bevelT", saturate(add(ONE, div(d, max(ONE, w(v.extra))))));
        var t2 = b.let("bevelT2", mul(t, t));
        var t4 = b.let("bevelT4", mul(t2, t2));
        var slope = b.let("bevelSlope", div(t2, sqrt(max(f(0.10f), sub(ONE, mul(f(0.90f), t4))))));
        var sg = b.let("surfaceGrad", mul(f(0.68f), slope));
        var invLen = b.let("cosThetaI", div(ONE, sqrt(add(ONE, mul(sg, sg)))));
        var sinT = b.let("sinThetaT", mul(mul(sg, invLen), f(0.6578947f)));
        var cosT = b.let("cosThetaT", sqrt(max(f(1e-4f), sub(ONE, mul(sinT, sinT)))));
        var refract = b.let("refractMag", saturate(mul(div(sinT, cosT), f(1.346f))));
        // Steep rim bending plus subtle convex dome magnification toward the center.
        var halfSize = b.let("halfSize", mul(boxSize, HALF));
        var rel = b.let("relPos", sub(local, halfSize));
        var maxHalf = b.let("maxHalf", max(max(x(halfSize), y(halfSize)), ONE));
        var cVec = b.let("centerDir", div(rel, max(length(rel), maxHalf)));
        var dir = b.let("bendDir", sub(mul(neg(n), refract), mul(cVec, mul(f(0.14f), sub(ONE, refract)))));
        var size = b.let("texSize", dimensions());
        var uv = b.let("centerUV", div(add(xy(v.position), mul(dir, x(v.extra))), size));
        var dispScale = b.let("dispScale", mul(refract, add(f(0.45f), mul(f(0.55f), refract))));
        var disp = b.let("disp", div(mul(neg(n), mul(dispScale, y(v.extra))), size));
        // Five-tap continuous spectral dispersion strictly within the declared dispersion halo.
        var vp = new Expr.UniformFieldRef(FRAME, VIEWPORT);
        var bounds = b.let("validBounds", v4(ZERO, ZERO, min(ONE, div(x(vp), x(size))), min(ONE, div(y(vp), y(size)))));
        var halfDisp = b.let("halfDisp", mul(disp, HALF));
        var s0 = b.let("spec0", call("blurTap", VEC4, bounds, uv, disp, size));
        var s1 = b.let("spec1", call("blurTap", VEC4, bounds, uv, halfDisp, size));
        var s2 = b.let("spec2", call("blurTap", VEC4, bounds, uv, v2(ZERO, ZERO), size));
        var s3 = b.let("spec3", call("blurTap", VEC4, bounds, uv, neg(halfDisp), size));
        var s4 = b.let("spec4", call("blurTap", VEC4, bounds, uv, neg(disp), size));
        var sample = b.let("refracted", v4(
                add(add(mul(f(0.55f), x(s0)), mul(f(0.35f), x(s1))), mul(f(0.10f), x(s2))),
                add(add(mul(f(0.25f), y(s1)), mul(f(0.50f), y(s2))), mul(f(0.25f), y(s3))),
                add(add(mul(f(0.10f), z(s2)), mul(f(0.35f), z(s3))), mul(f(0.55f), z(s4))),
                add(add(mul(f(0.25f), a(s1)), mul(f(0.50f), a(s2))), mul(f(0.25f), a(s3)))));
        // Vibrancy boost, sculpted Fresnel grazing depth contrast, and premultiplied tint.
        var lum = b.let("luma", dot(rgb(sample), v3(f(0.2126f), f(0.7152f), f(0.0722f))));
        var sat = b.let("satBoost", add(f(1.18f), mul(f(0.14f), refract)));
        var vibrant = b.let("vibrant", clamp(mix(v3(lum), rgb(sample), v3(sat)), v3(ZERO), v3(a(sample))));
        var fresnelBase = b.let("fresnelBase", sub(ONE, invLen));
        var fresnel = b.let("fresnel", mul(fresnelBase, fresnelBase));
        var fresnel2 = b.let("fresnel2", mul(fresnel, fresnel));
        var align = b.let("lightAlign", dot(n, v2(f(-0.6f), f(-0.8f))));
        var rimStrength = b.let("rimStrength", z(v.extra));
        var rimDepth = b.let("rimDepth", mul(mul(fresnel, add(f(0.24f), mul(f(0.28f), saturate(neg(align))))), rimStrength));
        var body = b.let("bodyRgb", mul(vibrant, sub(ONE, rimDepth)));
        var tintedRgb = b.let("tintedRgb", add(rgb(v.paint), mul(body, sub(ONE, a(v.paint)))));
        var tintedA = b.let("tintedA", add(a(v.paint), mul(a(sample), sub(ONE, a(v.paint)))));
        // Linear-calibrated crystal catchlights, tight Fresnel lip glint, and whisper top gloss.
        var top = b.let("lobeTop", saturate(align));
        var top2 = b.let("lobeTop2", mul(top, top));
        var top3 = b.let("lobeTop3", mul(top2, top));
        var bot = b.let("lobeBot", saturate(neg(align)));
        var bot2 = b.let("lobeBot2", mul(bot, bot));
        var bot3 = b.let("lobeBot3", mul(bot2, bot));
        var edgeBand = b.let("edgeBand", saturate(sub(ONE, div(abs(add(d, f(0.85f))), f(1.25f)))));
        var edgeCurve = b.let("edgeCurve", mul(mul(edgeBand, edgeBand), sub(f(3), mul(f(2), edgeBand))));
        var rimSpec = b.let("rimSpec", mul(edgeCurve, add(add(f(0.025f), mul(f(0.975f), top3)), mul(f(0.65f), bot3))));
        var bevelSheen = b.let("bevelSheen", mul(fresnel2, add(add(f(0.18f), mul(f(0.95f), top2)), mul(f(0.45f), bot2))));
        var topSlope = b.let("topSlope", saturate(sub(f(0.42f), div(y(local), max(y(boxSize), ONE)))));
        var domeGloss = b.let("domeGloss", mul(mul(mul(topSlope, topSlope), f(0.045f)), sub(ONE, fresnel)));
        var spec = b.let("specular", mul(add(add(mul(rimSpec, f(0.85f)), mul(bevelSheen, f(0.42f))), domeGloss), rimStrength));
        var litRgb = b.let("litRgb", clamp(add(tintedRgb, mul(v3(spec), sub(v3(ONE), mul(tintedRgb, f(0.48f))))), v3(ZERO), v3(ONE)));
        var outA = b.let("outA", saturate(add(tintedA, mul(mul(spec, f(0.35f)), sub(ONE, tintedA)))));
        return mul(alpha, v4(litRgb, outA));
    }

    /// Tone-maps, gamut-maps, and encodes the extended-linear intermediate target for presentation.
    private static Expr outputResolve(Body b, Fragment v) {
        var src = b.let("src", new Expr.TexLoad(SOURCE, cast(IVEC2, xy(v.position))));
        var alpha = b.let("alpha", saturate(a(src)));
        var invA = b.let("invA", choose(lt(f(1e-6f), alpha), div(ONE, alpha), ZERO));
        var color = b.let("resolvedRgb", mul(rgb(src), invA));
        var modeFlags = b.let("modeFlags", cast(UINT, w(v.paint)));
        var toneMode = b.let("toneMode", bits(modeFlags, u(3)));
        var bypass = b.let("bypass", has(modeFlags, 4));
        var targetEncoding = b.let("targetEncoding", bits(shr(modeFlags, u(3)), u(7)));
        var managed = new Body();
        var headroom = managed.let("headroom", max(ONE, x(v.paint)));
        var contentPeak = managed.let("contentPeak", y(v.paint));
        var luma709 = managed.let("luma709", v3(f(0.2126f), f(0.7152f), f(0.0722f)));
        var lumaP3 = managed.let("lumaP3", v3(f(0.22897f), f(0.69174f), f(0.07929f)));
        var luma2020 = managed.let("luma2020", v3(f(0.2627f), f(0.6780f), f(0.0593f)));
        var bt = new Body();
        var luma = bt.let("luma", dot(color, luma709));
        var d = bt.let("d", sub(luma, ONE));
        var range = bt.let("range", sub(headroom, ONE));
        var mapped = bt.let("mapped", choose(le(headroom, ONE), ONE,
                add(ONE, mul(range, div(d, max(add(d, range), f(1e-8f)))))));
        bt.add(when(and(lt(headroom, contentPeak), lt(ONE, luma)),
                set(color, mul(color, div(mapped, max(luma, f(1e-8f)))))));
        var aces = new Body();
        var uVal = aces.let("uVal", div(max(color, v3(ZERO)), headroom));
        var acesCurve = aces.let("acesCurve", mul(saturate(div(
                mul(uVal, add(mul(f(2.51f), uVal), f(0.03f))),
                add(mul(uVal, add(mul(f(2.51f), uVal), f(0.59f))), f(0.14f)))), headroom));
        aces.add(set(color, choose(lt(color, v3(ZERO)), color, acesCurve)));
        managed.add(new Stmt.If(eq(toneMode, u(0)), bt.body, List.of(
                new Stmt.If(eq(toneMode, u(1)), aces.body, List.of(
                        when(eq(toneMode, u(2)), set(color, min(color, v3(headroom)))))))));
        var pqEncode = new Body();
        var rec = pqEncode.let("rec", call("linearSrgbToRec2020", VEC3, color));
        var whiteNits = pqEncode.let("whiteNits", max(x(v.extra), f(1f)));
        var maxLin = pqEncode.let("maxLin", min(headroom, div(f(10000f), whiteNits)));
        var mappedRec = pqEncode.let("mappedRec", call("gamutMapRange", VEC3, rec, maxLin, luma2020));
        pqEncode.add(set(color, call("nitsToPq", VEC3, mul(mappedRec, whiteNits))));
        managed.add(when(eq(targetEncoding, u(0)),
                set(color, call("gamutMapRange", VEC3, color, ONE, luma709))));
        managed.add(when(eq(targetEncoding, u(1)),
                set(color, call("gamutMapRange", VEC3, call("linearSrgbToP3", VEC3, color), ONE, lumaP3))));
        managed.add(when(eq(targetEncoding, u(2)),
                set(color, mul(color, z(v.paint)))));
        managed.add(new Stmt.If(eq(targetEncoding, u(3)), pqEncode.body, List.of(
                when(eq(targetEncoding, u(4)),
                        set(color, call("gamutMapRange", VEC3, call("linearSrgbToRec2020", VEC3, color), ONE, luma2020))))));
        b.add(new Stmt.If(bypass, List.of(), managed.body));
        return v4(mul(color, alpha), alpha);
    }
}
