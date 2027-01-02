package org.glavo.oruto.shader.ui;

import org.glavo.oruto.shader.bundle.ShaderBundle;
import org.glavo.oruto.shader.bundle.ShaderTarget;
import org.glavo.oruto.shader.ir.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.shader.ir.ShaderBuiltIn.*;
import static org.glavo.oruto.shader.ir.ShaderStage.*;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.glavo.oruto.shader.ui.UIExpressions.*;

/// Single-source hardware Z-buffered 3D mesh shaders sharing a fixed 64-byte vertex layout
/// ({@code 4 x vec4}) and 256-byte std140 uniform block ({@code 16 x vec4}).
///
/// Instanced variants ({@link #VS_LIT_INSTANCED} and {@link #VS_UNLIT_INSTANCED}) add a second
/// 80-byte per-instance vertex stream ({@code 5 x vec4} at locations 4..8: four row-major world
/// matrix rows plus a linear RGBA tint) while pairing directly with {@link #FS_LIT} and
/// {@link #FS_UNLIT}. For instanced draws, {@code mvp0..mvp3} holds the view-projection matrix.
///
/// Vertex positions output canonical clip-space depth {@code z_ndc in [0, 1]} with Y-up coordinates;
/// {@code GLSLEmitter} automatically flips Y and remaps {@code z_gl = 2*z - w} for OpenGL / GLES3 / WebGL2.
/// Fragment outputs are premultiplied linear RGBA.
@NotNullByDefault
public final class Oruto3DShaders {
    /// Entry-point name for the lit vertex shader.
    public static final String VS_LIT = "vs_mesh3d_lit";
    /// Entry-point name for the lit fragment shader.
    public static final String FS_LIT = "fs_mesh3d_lit";
    /// Entry-point name for the unlit vertex shader.
    public static final String VS_UNLIT = "vs_mesh3d_unlit";
    /// Entry-point name for the unlit fragment shader.
    public static final String FS_UNLIT = "fs_mesh3d_unlit";
    /// Entry-point name for the instanced lit vertex shader (pairs with {@link #FS_LIT}).
    public static final String VS_LIT_INSTANCED = "vs_mesh3d_lit_instanced";
    /// Entry-point name for the instanced unlit vertex shader (pairs with {@link #FS_UNLIT}).
    public static final String VS_UNLIT_INSTANCED = "vs_mesh3d_unlit_instanced";

    /// Static shader library.
    private Oruto3DShaders() {}

    /// Canonical, validated 3D shader module.
    public static ShaderModule module() { return Source.MODULE; }

    /// All targets compiled once on demand.
    public static ShaderBundle compileBundle() { return Compiled.BUNDLE; }

    /// Combined HLSL SM 5.0 translation unit containing all 6 entry points.
    public static String hlslSource() { return Compiled.HLSL; }

    /// Combined Metal 2.1 translation unit containing all 6 entry points.
    public static String mslSource() { return Compiled.MSL; }

    /// Combined WebGPU WGSL translation unit containing all 6 entry points.
    public static String wgslSource() { return Compiled.WGSL; }

    /// Standalone Vulkan 1.1 SPIR-V module for the requested entry point.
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

    /// Standalone OpenGL ES 3.0 / WebGL2 ESSL source for the requested entry point.
    public static String essl300Source(String entryName) {
        return new String(compileBundle().payload(entryName, ShaderTarget.ESSL_3_0), StandardCharsets.UTF_8);
    }

    /// Lazy IR construction.
    @NotNullByDefault
    private static final class Source {
        /// Validated 3D shader library.
        static final ShaderModule MODULE = build();
    }

    /// Lazy thread-safe compilation for all 7 shader targets.
    @NotNullByDefault
    private static final class Compiled {
        /// Compiled bundle across SPIR-V, DXBC, HLSL, MSL, WGSL, GLSL 330, and ESSL 300.
        static final ShaderBundle BUNDLE = ShaderBundle.compile("Oruto3D", module());
        /// Shared HLSL source.
        static final String HLSL = new String(BUNDLE.payload(VS_LIT, ShaderTarget.HLSL_SM_5_0), StandardCharsets.UTF_8);
        /// Shared Metal source.
        static final String MSL = new String(BUNDLE.payload(VS_LIT, ShaderTarget.MSL_2_1), StandardCharsets.UTF_8);
        /// Shared WebGPU source.
        static final String WGSL = new String(BUNDLE.payload(VS_LIT, ShaderTarget.WGSL), StandardCharsets.UTF_8);
    }

    // --- Uniform block: 16 x vec4 = 256 bytes std140 ---
    private static final UniformField MVP0 = new UniformField("mvp0", VEC4);
    private static final UniformField MVP1 = new UniformField("mvp1", VEC4);
    private static final UniformField MVP2 = new UniformField("mvp2", VEC4);
    private static final UniformField MVP3 = new UniformField("mvp3", VEC4);
    private static final UniformField MODEL0 = new UniformField("model0", VEC4);
    private static final UniformField MODEL1 = new UniformField("model1", VEC4);
    private static final UniformField MODEL2 = new UniformField("model2", VEC4);
    private static final UniformField MODEL3 = new UniformField("model3", VEC4);
    /// Normal matrix rows in `.xyz`; optional world-space camera position packed in `normalMat0..2.w`.
    private static final UniformField NORMAL0 = new UniformField("normalMat0", VEC4);
    private static final UniformField NORMAL1 = new UniformField("normalMat1", VEC4);
    private static final UniformField NORMAL2 = new UniformField("normalMat2", VEC4);
    private static final UniformField LIGHT_DIR = new UniformField("lightDir", VEC4);
    private static final UniformField LIGHT_COLOR = new UniformField("lightColor", VEC4);
    private static final UniformField AMBIENT_SKY = new UniformField("ambientSky", VEC4);
    private static final UniformField AMBIENT_GROUND = new UniformField("ambientGround", VEC4);
    private static final UniformField MATERIAL_PARAMS = new UniformField("materialParams", VEC4);

    /// Shared 256-byte uniform buffer block at set 0, binding 0, HLSL register b0.
    private static final UniformBlock UNIFORMS = new UniformBlock("Mesh3dUniforms", 0, 0, 0, List.of(
            MVP0, MVP1, MVP2, MVP3,
            MODEL0, MODEL1, MODEL2, MODEL3,
            NORMAL0, NORMAL1, NORMAL2,
            LIGHT_DIR, LIGHT_COLOR, AMBIENT_SKY, AMBIENT_GROUND, MATERIAL_PARAMS));

    /// Optional albedo texture at set 0, binding 1, HLSL register t0.
    private static final TextureBinding ALBEDO_TEX = new TextureBinding("albedoTex", 0, 1, 0, FLOAT);
    /// Albedo sampler at set 0, binding 2, HLSL register s0.
    private static final SamplerBinding ALBEDO_SAMPLER = new SamplerBinding("albedoSampler", 0, 2, 0);

    // --- Vertex inputs: slot 0 per-vertex (64 bytes, 4 x vec4) ---
    private static final StageInput IN_POS = new StageInput("position", VEC4, null, 0, "POSITION", 0, false, false);
    private static final StageInput IN_NORMAL = new StageInput("normal", VEC4, null, 1, "NORMAL", 0, false, false);
    private static final StageInput IN_UV = new StageInput("uv", VEC4, null, 2, "TEXCOORD", 0, false, false);
    private static final StageInput IN_COLOR = new StageInput("color", VEC4, null, 3, "COLOR", 0, false, false);

    // --- Vertex inputs: slot 1 per-instance (80 bytes, 5 x vec4) ---
    private static final StageInput IN_INST_ROW0 = new StageInput("instRow0", VEC4, null, 4, "TEXCOORD", 4, false, true);
    private static final StageInput IN_INST_ROW1 = new StageInput("instRow1", VEC4, null, 5, "TEXCOORD", 5, false, true);
    private static final StageInput IN_INST_ROW2 = new StageInput("instRow2", VEC4, null, 6, "TEXCOORD", 6, false, true);
    private static final StageInput IN_INST_ROW3 = new StageInput("instRow3", VEC4, null, 7, "TEXCOORD", 7, false, true);
    private static final StageInput IN_INST_TINT = new StageInput("instTint", VEC4, null, 8, "COLOR", 1, false, true);

    /// Combined input list for instanced vertex entry points (locations 0..3 per-vertex, 4..8 per-instance).
    private static final List<StageInput> INSTANCED_INPUTS = List.of(
            IN_POS, IN_NORMAL, IN_UV, IN_COLOR,
            IN_INST_ROW0, IN_INST_ROW1, IN_INST_ROW2, IN_INST_ROW3, IN_INST_TINT);

    // --- Stage outputs ---
    private static final StageOutput OUT_CLIP = new StageOutput("clipPos", VEC4, POSITION, 0, "SV_Position", 0, false, false);
    private static final StageOutput OUT_FRAG = new StageOutput("color", VEC4, FRAG_COLOR, 0, "SV_Target", 0, false, false);
    // Required as first fragment input so HLSL/DXBC ISGN register slots align 1:1 with vertex OSGN (o0 = SV_Position).
    private static final StageInput IN_FRAG_POS = new StageInput("position", VEC4, FRAG_COORD, 0, "SV_Position", 0, false, false);

    // Lit varyings
    private static final StageOutput LIT_OUT_WORLD_POS = new StageOutput("worldPos", VEC4, null, 0, "TEXCOORD", 0, false, false);
    private static final StageOutput LIT_OUT_WORLD_NORMAL = new StageOutput("worldNormal", VEC4, null, 1, "NORMAL", 0, false, false);
    private static final StageOutput LIT_OUT_UV = new StageOutput("uv", VEC4, null, 2, "TEXCOORD", 1, false, false);
    private static final StageOutput LIT_OUT_COLOR = new StageOutput("vColor", VEC4, null, 3, "COLOR", 0, false, false);
    private static final StageOutput LIT_OUT_VIEW_DIR = new StageOutput("viewDir", VEC4, null, 4, "TEXCOORD", 2, false, false);

    private static final StageInput LIT_IN_WORLD_POS = new StageInput("worldPos", VEC4, null, 0, "TEXCOORD", 0, false, false);
    private static final StageInput LIT_IN_WORLD_NORMAL = new StageInput("worldNormal", VEC4, null, 1, "NORMAL", 0, false, false);
    private static final StageInput LIT_IN_UV = new StageInput("uv", VEC4, null, 2, "TEXCOORD", 1, false, false);
    private static final StageInput LIT_IN_COLOR = new StageInput("vColor", VEC4, null, 3, "COLOR", 0, false, false);
    private static final StageInput LIT_IN_VIEW_DIR = new StageInput("viewDir", VEC4, null, 4, "TEXCOORD", 2, false, false);

    // Unlit varyings
    private static final StageOutput UNLIT_OUT_UV = new StageOutput("uv", VEC4, null, 0, "TEXCOORD", 0, false, false);
    private static final StageOutput UNLIT_OUT_COLOR = new StageOutput("vColor", VEC4, null, 1, "COLOR", 0, false, false);
    private static final StageInput UNLIT_IN_UV = new StageInput("uv", VEC4, null, 0, "TEXCOORD", 0, false, false);
    private static final StageInput UNLIT_IN_COLOR = new StageInput("vColor", VEC4, null, 1, "COLOR", 0, false, false);

    /// Uniform field reference shorthand.
    private static Expr uf(UniformField field) {
        return new Expr.UniformFieldRef(UNIFORMS, field);
    }

    /// Transforms a vec4 by four row-major matrix rows.
    private static Expr mulRows4(Expr r0, Expr r1, Expr r2, Expr r3, Expr v) {
        return v4(dot(r0, v), dot(r1, v), dot(r2, v), dot(r3, v));
    }

    /// Transforms a vec3 by three padded row-major matrix rows.
    private static Expr mulRows3(Expr r0, Expr r1, Expr r2, Expr v3val) {
        return v3(dot(rgb(r0), v3val), dot(rgb(r1), v3val), dot(rgb(r2), v3val));
    }

    /// Safe normalization helper avoiding division by zero on degenerate vectors.
    private static ShaderFunction safeNormHelper() {
        var vParam = new Parameter("v", VEC3);
        var v = new Expr.VarRef("v", VEC3);
        var len = new Expr.VarRef("len", FLOAT);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("len", FLOAT, length(v)),
                new Stmt.If(lt(len, f(1e-6f)),
                        List.of(ret(v3(f(0f), f(0f), f(1f)))),
                        List.of(ret(div(v, len)))));
        return new ShaderFunction("safeNorm", null, List.of(vParam), VEC3, List.of(), List.of(), body);
    }

    /// Calls {@link #safeNormHelper()}.
    private static Expr safeNorm(Expr v) {
        return new Expr.Call("safeNorm", VEC3, List.of(v));
    }

    /// Builds {@value #VS_LIT}.
    private static ShaderFunction vsLit() {
        var pos = new Expr.StageInputRef(IN_POS);
        var nrm = new Expr.StageInputRef(IN_NORMAL);
        var uv = new Expr.StageInputRef(IN_UV);
        var col = new Expr.StageInputRef(IN_COLOR);
        var p = new Expr.VarRef("p", VEC4);
        var wp = new Expr.VarRef("wp", VEC4);
        var wn = new Expr.VarRef("wn", VEC3);
        var camPos = new Expr.VarRef("camPos", VEC3);
        var vd = new Expr.VarRef("vd", VEC3);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(uf(MVP0), uf(MVP1), uf(MVP2), uf(MVP3), p)),
                new Stmt.VarDecl("wp", VEC4, mulRows4(uf(MODEL0), uf(MODEL1), uf(MODEL2), uf(MODEL3), p)),
                new Stmt.StageOutputWrite(LIT_OUT_WORLD_POS, wp),
                new Stmt.VarDecl("wn", VEC3, safeNorm(mulRows3(uf(NORMAL0), uf(NORMAL1), uf(NORMAL2), rgb(nrm)))),
                new Stmt.StageOutputWrite(LIT_OUT_WORLD_NORMAL, v4(x(wn), y(wn), z(wn), f(0f))),
                new Stmt.StageOutputWrite(LIT_OUT_UV, uv),
                new Stmt.StageOutputWrite(LIT_OUT_COLOR, col),
                // Use explicit world camera position packed in normalMat0..2.w when provided;
                // otherwise fall back to normalMat * (-mvp3.xyz) for callers that leave .w zero.
                new Stmt.VarDecl("camPos", VEC3, v3(w(uf(NORMAL0)), w(uf(NORMAL1)), w(uf(NORMAL2)))),
                new Stmt.VarDecl("vd", VEC3, v3(f(0f), f(0f), f(1f))),
                new Stmt.If(gt(dot(camPos, camPos), f(1e-12f)),
                        List.of(set(vd, safeNorm(sub(camPos, rgb(wp))))),
                        List.of(set(vd, safeNorm(mulRows3(uf(NORMAL0), uf(NORMAL1), uf(NORMAL2), neg(rgb(uf(MVP3)))))))),
                new Stmt.StageOutputWrite(LIT_OUT_VIEW_DIR, v4(x(vd), y(vd), z(vd), f(0f))));
        return new ShaderFunction(VS_LIT, VERTEX, List.of(), null,
                List.of(IN_POS, IN_NORMAL, IN_UV, IN_COLOR),
                List.of(OUT_CLIP, LIT_OUT_WORLD_POS, LIT_OUT_WORLD_NORMAL, LIT_OUT_UV, LIT_OUT_COLOR, LIT_OUT_VIEW_DIR),
                body);
    }

    /// Builds {@value #FS_LIT} with hemisphere ambient, two-sided normal handling, Lambert diffuse, and Blinn-Phong specular.
    private static ShaderFunction fsLit() {
        var inN = new Expr.StageInputRef(LIT_IN_WORLD_NORMAL);
        var inUv = new Expr.StageInputRef(LIT_IN_UV);
        var inCol = new Expr.StageInputRef(LIT_IN_COLOR);
        var inVd = new Expr.StageInputRef(LIT_IN_VIEW_DIR);
        var mp = uf(MATERIAL_PARAMS);

        var albedo = new Expr.VarRef("albedo", VEC4);
        var n = new Expr.VarRef("n", VEC3);
        var vDir = new Expr.VarRef("vDir", VEC3);
        var lDir = new Expr.VarRef("lDir", VEC3);
        var hVec = new Expr.VarRef("hVec", VEC3);
        var hemi = new Expr.VarRef("hemi", VEC3);
        var diff = new Expr.VarRef("diff", VEC3);
        var spec = new Expr.VarRef("spec", VEC3);
        var lit = new Expr.VarRef("lit", VEC3);

        var body = new ArrayList<Stmt>();
        body.add(new Stmt.VarDecl("albedo", VEC4, inCol));
        body.add(when(gt(z(mp), f(0.5f)),
                set(albedo, mul(albedo, new Expr.TexSampleLod(ALBEDO_TEX, ALBEDO_SAMPLER, xy(inUv), f(0f))))));
        body.add(when(and(gt(w(mp), f(0f)), lt(a(albedo), w(mp))), new Stmt.Discard()));

        body.add(new Stmt.VarDecl("n", VEC3, safeNorm(rgb(inN))));
        body.add(new Stmt.VarDecl("vDir", VEC3, safeNorm(rgb(inVd))));
        // Two-sided lighting: flip back-facing normals toward the active viewer ray.
        body.add(when(lt(dot(n, vDir), f(0f)), set(n, neg(n))));
        body.add(new Stmt.VarDecl("lDir", VEC3, safeNorm(rgb(uf(LIGHT_DIR)))));
        body.add(new Stmt.VarDecl("hVec", VEC3, safeNorm(add(lDir, vDir))));

        Expr hemiT = saturate(add(mul(y(n), f(0.5f)), f(0.5f)));
        Expr hemiStrength = w(uf(AMBIENT_SKY));
        body.add(new Stmt.VarDecl("hemi", VEC3,
                mul(mix(rgb(uf(AMBIENT_GROUND)), rgb(uf(AMBIENT_SKY)), hemiT), hemiStrength)));

        Expr ndotl = max(dot(n, lDir), f(0f));
        Expr lightScale = w(uf(LIGHT_COLOR));
        body.add(new Stmt.VarDecl("diff", VEC3, mul(rgb(uf(LIGHT_COLOR)), mul(ndotl, lightScale))));

        Expr ndoth = max(dot(n, hVec), f(0f));
        Expr shininess = max(y(mp), f(1f));
        Expr specAmt = mul(pow(ndoth, shininess), mul(x(mp), lightScale));
        body.add(new Stmt.VarDecl("spec", VEC3, mul(rgb(uf(LIGHT_COLOR)), specAmt)));

        body.add(new Stmt.VarDecl("lit", VEC3, add(mul(rgb(albedo), add(hemi, diff)), spec)));
        body.add(new Stmt.StageOutputWrite(OUT_FRAG, v4(mul(lit, a(albedo)), a(albedo))));

        return new ShaderFunction(FS_LIT, FRAGMENT, List.of(), null,
                List.of(IN_FRAG_POS, LIT_IN_WORLD_POS, LIT_IN_WORLD_NORMAL, LIT_IN_UV, LIT_IN_COLOR, LIT_IN_VIEW_DIR),
                List.of(OUT_FRAG), body);
    }

    /// Builds {@value #VS_UNLIT}.
    private static ShaderFunction vsUnlit() {
        var pos = new Expr.StageInputRef(IN_POS);
        var uv = new Expr.StageInputRef(IN_UV);
        var col = new Expr.StageInputRef(IN_COLOR);
        var p = new Expr.VarRef("p", VEC4);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(uf(MVP0), uf(MVP1), uf(MVP2), uf(MVP3), p)),
                new Stmt.StageOutputWrite(UNLIT_OUT_UV, uv),
                new Stmt.StageOutputWrite(UNLIT_OUT_COLOR, col));
        return new ShaderFunction(VS_UNLIT, VERTEX, List.of(), null,
                List.of(IN_POS, IN_NORMAL, IN_UV, IN_COLOR),
                List.of(OUT_CLIP, UNLIT_OUT_UV, UNLIT_OUT_COLOR), body);
    }

    /// Builds {@value #FS_UNLIT} outputting premultiplied linear RGBA.
    private static ShaderFunction fsUnlit() {
        var inUv = new Expr.StageInputRef(UNLIT_IN_UV);
        var inCol = new Expr.StageInputRef(UNLIT_IN_COLOR);
        var mp = uf(MATERIAL_PARAMS);
        var albedo = new Expr.VarRef("albedo", VEC4);
        var body = new ArrayList<Stmt>();
        body.add(new Stmt.VarDecl("albedo", VEC4, inCol));
        body.add(when(gt(z(mp), f(0.5f)),
                set(albedo, mul(albedo, new Expr.TexSampleLod(ALBEDO_TEX, ALBEDO_SAMPLER, xy(inUv), f(0f))))));
        body.add(when(and(gt(w(mp), f(0f)), lt(a(albedo), w(mp))), new Stmt.Discard()));
        body.add(new Stmt.StageOutputWrite(OUT_FRAG, v4(mul(rgb(albedo), a(albedo)), a(albedo))));
        return new ShaderFunction(FS_UNLIT, FRAGMENT, List.of(), null,
                List.of(IN_FRAG_POS, UNLIT_IN_UV, UNLIT_IN_COLOR), List.of(OUT_FRAG), body);
    }

    /// Computes the 3D cross product {@code a x b} using swizzle multiply-subtract.
    private static Expr cross(Expr a, Expr b) {
        return sub(mul(sw(a, "yzx"), sw(b, "zxy")), mul(sw(a, "zxy"), sw(b, "yzx")));
    }

    /// Builds {@value #VS_LIT_INSTANCED}, pairing 1:1 with {@link #FS_LIT}.
    ///
    /// Transforms local position by the per-instance world matrix ({@code instRow0..instRow3}) and
    /// then by the view-projection matrix packed in {@code mvp0..mvp3}. Transforms normals by the
    /// sign-corrected 3x3 cofactor matrix so uniform, non-uniform, and mirrored scales light accurately
    /// without extra per-instance attributes or divisions.
    private static ShaderFunction vsLitInstanced() {
        var pos = new Expr.StageInputRef(IN_POS);
        var nrm = new Expr.StageInputRef(IN_NORMAL);
        var uv = new Expr.StageInputRef(IN_UV);
        var col = new Expr.StageInputRef(IN_COLOR);
        var row0 = new Expr.StageInputRef(IN_INST_ROW0);
        var row1 = new Expr.StageInputRef(IN_INST_ROW1);
        var row2 = new Expr.StageInputRef(IN_INST_ROW2);
        var row3 = new Expr.StageInputRef(IN_INST_ROW3);
        var tint = new Expr.StageInputRef(IN_INST_TINT);

        var p = new Expr.VarRef("p", VEC4);
        var wp = new Expr.VarRef("wp", VEC4);
        var r0 = new Expr.VarRef("r0", VEC3);
        var r1 = new Expr.VarRef("r1", VEC3);
        var r2 = new Expr.VarRef("r2", VEC3);
        var c0 = new Expr.VarRef("c0", VEC3);
        var c1 = new Expr.VarRef("c1", VEC3);
        var c2 = new Expr.VarRef("c2", VEC3);
        var detSign = new Expr.VarRef("detSign", FLOAT);
        var wn = new Expr.VarRef("wn", VEC3);
        var camPos = new Expr.VarRef("camPos", VEC3);
        var vd = new Expr.VarRef("vd", VEC3);

        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.VarDecl("wp", VEC4, mulRows4(row0, row1, row2, row3, p)),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(uf(MVP0), uf(MVP1), uf(MVP2), uf(MVP3), wp)),
                new Stmt.StageOutputWrite(LIT_OUT_WORLD_POS, wp),
                new Stmt.VarDecl("r0", VEC3, rgb(row0)),
                new Stmt.VarDecl("r1", VEC3, rgb(row1)),
                new Stmt.VarDecl("r2", VEC3, rgb(row2)),
                new Stmt.VarDecl("c0", VEC3, cross(r1, r2)),
                new Stmt.VarDecl("c1", VEC3, cross(r2, r0)),
                new Stmt.VarDecl("c2", VEC3, cross(r0, r1)),
                // Flip the cofactor normal when the instance matrix mirrors handedness (det < 0).
                new Stmt.VarDecl("detSign", FLOAT, choose(lt(dot(r0, c0), f(0f)), f(-1f), f(1f))),
                new Stmt.VarDecl("wn", VEC3,
                        safeNorm(mul(v3(dot(c0, rgb(nrm)), dot(c1, rgb(nrm)), dot(c2, rgb(nrm))), detSign))),
                new Stmt.StageOutputWrite(LIT_OUT_WORLD_NORMAL, v4(x(wn), y(wn), z(wn), f(0f))),
                new Stmt.StageOutputWrite(LIT_OUT_UV, uv),
                new Stmt.StageOutputWrite(LIT_OUT_COLOR, mul(col, tint)),
                // Use explicit world camera position packed in normalMat0..2.w when provided;
                // otherwise fall back to normalMat * (-mvp3.xyz) matching vs_mesh3d_lit.
                new Stmt.VarDecl("camPos", VEC3, v3(w(uf(NORMAL0)), w(uf(NORMAL1)), w(uf(NORMAL2)))),
                new Stmt.VarDecl("vd", VEC3, v3(f(0f), f(0f), f(1f))),
                new Stmt.If(gt(dot(camPos, camPos), f(1e-12f)),
                        List.of(set(vd, safeNorm(sub(camPos, rgb(wp))))),
                        List.of(set(vd, safeNorm(mulRows3(uf(NORMAL0), uf(NORMAL1), uf(NORMAL2), neg(rgb(uf(MVP3)))))))),
                new Stmt.StageOutputWrite(LIT_OUT_VIEW_DIR, v4(x(vd), y(vd), z(vd), f(0f))));
        return new ShaderFunction(VS_LIT_INSTANCED, VERTEX, List.of(), null,
                INSTANCED_INPUTS,
                List.of(OUT_CLIP, LIT_OUT_WORLD_POS, LIT_OUT_WORLD_NORMAL, LIT_OUT_UV, LIT_OUT_COLOR, LIT_OUT_VIEW_DIR),
                body);
    }

    /// Builds {@value #VS_UNLIT_INSTANCED}, pairing 1:1 with {@link #FS_UNLIT}.
    ///
    /// Transforms local position by the per-instance world matrix ({@code instRow0..instRow3}) and
    /// then by the view-projection matrix packed in {@code mvp0..mvp3}, multiplying linear RGBA
    /// vertex color by {@code instTint}.
    private static ShaderFunction vsUnlitInstanced() {
        var pos = new Expr.StageInputRef(IN_POS);
        var uv = new Expr.StageInputRef(IN_UV);
        var col = new Expr.StageInputRef(IN_COLOR);
        var row0 = new Expr.StageInputRef(IN_INST_ROW0);
        var row1 = new Expr.StageInputRef(IN_INST_ROW1);
        var row2 = new Expr.StageInputRef(IN_INST_ROW2);
        var row3 = new Expr.StageInputRef(IN_INST_ROW3);
        var tint = new Expr.StageInputRef(IN_INST_TINT);

        var p = new Expr.VarRef("p", VEC4);
        var wp = new Expr.VarRef("wp", VEC4);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.VarDecl("wp", VEC4, mulRows4(row0, row1, row2, row3, p)),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(uf(MVP0), uf(MVP1), uf(MVP2), uf(MVP3), wp)),
                new Stmt.StageOutputWrite(UNLIT_OUT_UV, uv),
                new Stmt.StageOutputWrite(UNLIT_OUT_COLOR, mul(col, tint)));
        return new ShaderFunction(VS_UNLIT_INSTANCED, VERTEX, List.of(), null,
                INSTANCED_INPUTS,
                List.of(OUT_CLIP, UNLIT_OUT_UV, UNLIT_OUT_COLOR),
                body);
    }

    /// Component-wise {@code >} helper missing from {@link UIExpressions}.
    private static Expr gt(Expr a, Expr b) {
        return new Expr.Binary(BinaryOp.GT, a, b);
    }

    /// Assembles and validates the complete 3D shader module.
    private static ShaderModule build() {
        var module = new ShaderModule("Oruto3D",
                List.of(UNIFORMS),
                List.of(ALBEDO_TEX),
                List.of(ALBEDO_SAMPLER),
                List.of(safeNormHelper(), vsLit(), fsLit(), vsUnlit(), fsUnlit(),
                        vsLitInstanced(), vsUnlitInstanced()));
        ShaderValidator.validate(module);
        return module;
    }
}
