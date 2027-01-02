package org.glavo.oruto.shader.ui;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.shader.ir.*;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.shader.ir.ShaderBuiltIn.*;
import static org.glavo.oruto.shader.ir.ShaderStage.*;
import static org.glavo.oruto.shader.ir.ShaderType.*;
import static org.glavo.oruto.shader.ui.UIExpressions.*;

/// Package-private IR builders for the Slice 218 metallic-roughness PBR, shadow-depth,
/// and procedural IBL octahedral prefilter compute shader modules exposed on {@link Oruto3DShaders}.
@NotNullByDefault
final class Oruto3DPBRShaders {
    /// Static IR builder only.
    private Oruto3DPBRShaders() {}

    /// Constant {@code PI}.
    private static final float PI = 3.14159265f;
    /// Constant {@code 1 / PI}.
    private static final float INV_PI = 0.31830989f;

    // --- Group 0: Scene-wide uniform block (32 x vec4 = 512 bytes std140, b0) ---
    private static final UniformField S_VP0 = new UniformField("vp0", VEC4);
    private static final UniformField S_VP1 = new UniformField("vp1", VEC4);
    private static final UniformField S_VP2 = new UniformField("vp2", VEC4);
    private static final UniformField S_VP3 = new UniformField("vp3", VEC4);
    private static final UniformField S_SH0 = new UniformField("shadowMat0", VEC4);
    private static final UniformField S_SH1 = new UniformField("shadowMat1", VEC4);
    private static final UniformField S_SH2 = new UniformField("shadowMat2", VEC4);
    private static final UniformField S_SH3 = new UniformField("shadowMat3", VEC4);
    private static final UniformField S_CAM_LIGHTS = new UniformField("cameraPosAndLightCount", VEC4);
    private static final UniformField S_HEMI_SKY = new UniformField("hemiSky", VEC4);
    private static final UniformField S_HEMI_GROUND = new UniformField("hemiGround", VEC4);
    private static final UniformField S_SHADOW_PARAMS = new UniformField("shadowParams", VEC4);
    private static final UniformField S_FOG_COLOR = new UniformField("fogColor", VEC4);
    private static final UniformField S_FOG_TONE = new UniformField("fogAndToneParams", VEC4);

    private static final UniformField L0_POS = new UniformField("light0PosType", VEC4);
    private static final UniformField L0_DIR = new UniformField("light0DirRange", VEC4);
    private static final UniformField L0_COL = new UniformField("light0ColorInt", VEC4);
    private static final UniformField L0_CONE = new UniformField("light0ConeShadow", VEC4);
    private static final UniformField L1_POS = new UniformField("light1PosType", VEC4);
    private static final UniformField L1_DIR = new UniformField("light1DirRange", VEC4);
    private static final UniformField L1_COL = new UniformField("light1ColorInt", VEC4);
    private static final UniformField L1_CONE = new UniformField("light1ConeShadow", VEC4);
    private static final UniformField L2_POS = new UniformField("light2PosType", VEC4);
    private static final UniformField L2_DIR = new UniformField("light2DirRange", VEC4);
    private static final UniformField L2_COL = new UniformField("light2ColorInt", VEC4);
    private static final UniformField L2_CONE = new UniformField("light2ConeShadow", VEC4);
    private static final UniformField L3_POS = new UniformField("light3PosType", VEC4);
    private static final UniformField L3_DIR = new UniformField("light3DirRange", VEC4);
    private static final UniformField L3_COL = new UniformField("light3ColorInt", VEC4);
    private static final UniformField L3_CONE = new UniformField("light3ConeShadow", VEC4);

    /// Scene-wide std140 uniform block (480 bytes) at set 0, binding 0, register b0.
    private static final UniformBlock SCENE_UNIFORMS = new UniformBlock("PBRSceneUniforms", 0, 0, 0, List.of(
            S_VP0, S_VP1, S_VP2, S_VP3,
            S_SH0, S_SH1, S_SH2, S_SH3,
            S_CAM_LIGHTS, S_HEMI_SKY, S_HEMI_GROUND, S_SHADOW_PARAMS, S_FOG_COLOR, S_FOG_TONE,
            L0_POS, L0_DIR, L0_COL, L0_CONE,
            L1_POS, L1_DIR, L1_COL, L1_CONE,
            L2_POS, L2_DIR, L2_COL, L2_CONE,
            L3_POS, L3_DIR, L3_COL, L3_CONE));

    // --- Group 0: IBL & shadow textures/samplers ---
    private static final TextureBinding IBL_ATLAS_TEX = new TextureBinding("iblAtlasTex", 0, 1, 0, FLOAT);
    private static final SamplerBinding IBL_SAMPLER = new SamplerBinding("iblSampler", 0, 2, 0);
    private static final TextureBinding SHADOW_DEPTH_TEX = new TextureBinding("shadowDepthTex", 0, 3, 1, FLOAT, true);
    private static final SamplerBinding SHADOW_SAMPLER = new SamplerBinding("shadowSampler", 0, 4, 1, true);

    // --- Group 1: Per-draw / per-material uniform block (12 x vec4 = 192 bytes std140, b1) ---
    private static final UniformField D_M0 = new UniformField("model0", VEC4);
    private static final UniformField D_M1 = new UniformField("model1", VEC4);
    private static final UniformField D_M2 = new UniformField("model2", VEC4);
    private static final UniformField D_M3 = new UniformField("model3", VEC4);
    private static final UniformField D_N0 = new UniformField("normalMat0", VEC4);
    private static final UniformField D_N1 = new UniformField("normalMat1", VEC4);
    private static final UniformField D_N2 = new UniformField("normalMat2", VEC4);
    private static final UniformField D_BASE_COLOR = new UniformField("baseColor", VEC4);
    private static final UniformField D_PBR_PARAMS = new UniformField("pbrParams", VEC4);
    private static final UniformField D_EMISSIVE_IOR = new UniformField("emissiveAndIor", VEC4);
    private static final UniformField D_UV0 = new UniformField("uvTransform0", VEC4);
    private static final UniformField D_UV1 = new UniformField("uvTransform1", VEC4);

    /// Per-draw/material std140 uniform block (192 bytes) at set 1, binding 0, register b1.
    private static final UniformBlock DRAW_UNIFORMS = new UniformBlock("PBRDrawUniforms", 1, 0, 1, List.of(
            D_M0, D_M1, D_M2, D_M3,
            D_N0, D_N1, D_N2,
            D_BASE_COLOR, D_PBR_PARAMS, D_EMISSIVE_IOR, D_UV0, D_UV1));

    // --- Group 1: PBR textures & shared sampler ---
    private static final TextureBinding ALBEDO_TEX = new TextureBinding("pbrAlbedoTex", 1, 1, 2, FLOAT);
    private static final TextureBinding METAL_ROUGH_TEX = new TextureBinding("pbrMetalRoughTex", 1, 2, 3, FLOAT);
    private static final TextureBinding NORMAL_TEX = new TextureBinding("pbrNormalTex", 1, 3, 4, FLOAT);
    private static final TextureBinding OCCLUSION_TEX = new TextureBinding("pbrOcclusionTex", 1, 4, 5, FLOAT);
    private static final TextureBinding EMISSIVE_TEX = new TextureBinding("pbrEmissiveTex", 1, 5, 6, FLOAT);
    private static final SamplerBinding PBR_SAMPLER = new SamplerBinding("pbrSampler", 1, 6, 2);

    // --- Vertex inputs: slot 0 per-vertex (80 bytes, 5 x vec4, locations 0..4) ---
    private static final StageInput V_POS = new StageInput("position", VEC4, null, 0, "POSITION", 0, false, false);
    private static final StageInput V_NORMAL = new StageInput("normal", VEC4, null, 1, "NORMAL", 0, false, false);
    private static final StageInput V_TANGENT = new StageInput("tangent", VEC4, null, 2, "TANGENT", 0, false, false);
    private static final StageInput V_UV = new StageInput("uv", VEC4, null, 3, "TEXCOORD", 0, false, false);
    private static final StageInput V_COLOR = new StageInput("color", VEC4, null, 4, "COLOR", 0, false, false);

    // --- Vertex inputs: slot 1 per-instance (80 bytes, 5 x vec4, locations 5..9) ---
    private static final StageInput I_ROW0 = new StageInput("instRow0", VEC4, null, 5, "TEXCOORD", 5, false, true);
    private static final StageInput I_ROW1 = new StageInput("instRow1", VEC4, null, 6, "TEXCOORD", 6, false, true);
    private static final StageInput I_ROW2 = new StageInput("instRow2", VEC4, null, 7, "TEXCOORD", 7, false, true);
    private static final StageInput I_ROW3 = new StageInput("instRow3", VEC4, null, 8, "TEXCOORD", 8, false, true);
    private static final StageInput I_TINT = new StageInput("instTint", VEC4, null, 9, "COLOR", 1, false, true);

    private static final List<StageInput> PBR_VERTEX_INPUTS = List.of(V_POS, V_NORMAL, V_TANGENT, V_UV, V_COLOR);
    private static final List<StageInput> PBR_INSTANCED_INPUTS = List.of(
            V_POS, V_NORMAL, V_TANGENT, V_UV, V_COLOR, I_ROW0, I_ROW1, I_ROW2, I_ROW3, I_TINT);

    // --- Stage outputs & fragment inputs ---
    private static final StageOutput OUT_CLIP = new StageOutput("clipPos", VEC4, POSITION, 0, "SV_Position", 0, false, false);
    private static final StageOutput OUT_FRAG = new StageOutput("color", VEC4, FRAG_COLOR, 0, "SV_Target", 0, false, false);
    private static final StageInput IN_FRAG_POS = new StageInput("position", VEC4, FRAG_COORD, 0, "SV_Position", 0, false, false);

    private static final StageOutput O_WORLD_POS = new StageOutput("worldPos", VEC4, null, 0, "TEXCOORD", 0, false, false);
    private static final StageOutput O_WORLD_NORMAL = new StageOutput("worldNormal", VEC4, null, 1, "NORMAL", 0, false, false);
    private static final StageOutput O_WORLD_TANGENT = new StageOutput("worldTangent", VEC4, null, 2, "TANGENT", 0, false, false);
    private static final StageOutput O_UV = new StageOutput("uv", VEC4, null, 3, "TEXCOORD", 1, false, false);
    private static final StageOutput O_COLOR = new StageOutput("vColor", VEC4, null, 4, "COLOR", 0, false, false);

    private static final StageInput I_WORLD_POS = new StageInput("worldPos", VEC4, null, 0, "TEXCOORD", 0, false, false);
    private static final StageInput I_WORLD_NORMAL = new StageInput("worldNormal", VEC4, null, 1, "NORMAL", 0, false, false);
    private static final StageInput I_WORLD_TANGENT = new StageInput("worldTangent", VEC4, null, 2, "TANGENT", 0, false, false);
    private static final StageInput I_UV = new StageInput("uv", VEC4, null, 3, "TEXCOORD", 1, false, false);
    private static final StageInput I_COLOR = new StageInput("vColor", VEC4, null, 4, "COLOR", 0, false, false);

    // --- IBL Prefilter Compute resources ---
    private static final UniformField IBL_ATLAS = new UniformField("atlasParams", VEC4);
    private static final UniformField IBL_SKY = new UniformField("skyColor", VEC4);
    private static final UniformField IBL_GROUND = new UniformField("groundColor", VEC4);
    private static final UniformField IBL_KEY = new UniformField("keyPanelColor", VEC4);
    private static final UniformField IBL_FILL = new UniformField("fillPanelColor", VEC4);
    private static final UniformField IBL_RIM = new UniformField("rimPanelColor", VEC4);

    /// IBL prefilter compute uniform block (96 bytes std140) at set 0, binding 0, register b0.
    private static final UniformBlock IBL_UNIFORMS = new UniformBlock("IBLPrefilterUniforms", 0, 0, 0, List.of(
            IBL_ATLAS, IBL_SKY, IBL_GROUND, IBL_KEY, IBL_FILL, IBL_RIM));
    /// Output RGBA8 octahedral atlas texture at set 0, binding 1, register u0.
    private static final StorageTextureBinding IBL_OUT_TEX = new StorageTextureBinding("iblAtlasOut", 0, 1, 0, FLOAT);
    private static final StageInput CS_GID = new StageInput("gid", UVEC3, GLOBAL_INVOCATION_ID, -1, "", 0, false, false);

    // --- Shorthands ---
    private static Expr sf(UniformField field) { return new Expr.UniformFieldRef(SCENE_UNIFORMS, field); }
    private static Expr df(UniformField field) { return new Expr.UniformFieldRef(DRAW_UNIFORMS, field); }
    private static Expr iblf(UniformField field) { return new Expr.UniformFieldRef(IBL_UNIFORMS, field); }
    private static Expr gt(Expr a, Expr b) { return new Expr.Binary(BinaryOp.GT, a, b); }
    private static Expr mulRows4(Expr r0, Expr r1, Expr r2, Expr r3, Expr v) {
        return v4(dot(r0, v), dot(r1, v), dot(r2, v), dot(r3, v));
    }
    private static Expr mulRows3(Expr r0, Expr r1, Expr r2, Expr v3val) {
        return v3(dot(rgb(r0), v3val), dot(rgb(r1), v3val), dot(rgb(r2), v3val));
    }
    private static Expr cross(Expr a, Expr b) {
        return sub(mul(sw(a, "yzx"), sw(b, "zxy")), mul(sw(a, "zxy"), sw(b, "yzx")));
    }

    // --- Shared helper functions ---
    private static ShaderFunction safeNormHelper() {
        var v = new Expr.VarRef("v", VEC3);
        var len = new Expr.VarRef("len", FLOAT);
        return new ShaderFunction("pbrSafeNorm", null, List.of(new Parameter("v", VEC3)), VEC3,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("len", FLOAT, length(v)),
                        new Stmt.If(lt(len, f(1e-6f)),
                                List.of(ret(v3(f(0f), f(0f), f(1f)))),
                                List.of(ret(div(v, len))))));
    }

    private static Expr safeNorm(Expr v) {
        return new Expr.Call("pbrSafeNorm", VEC3, List.of(v));
    }

    /// Encodes a unit direction vector into normalized octahedral coordinates in {@code [0, 1]^2}.
    private static ShaderFunction octEncodeHelper() {
        var n = new Expr.VarRef("n", VEC3);
        var sum = new Expr.VarRef("sum", FLOAT);
        var p = new Expr.VarRef("p", VEC2);
        var sx = new Expr.VarRef("sx", FLOAT);
        var sy = new Expr.VarRef("sy", FLOAT);
        var fx = new Expr.VarRef("fx", FLOAT);
        var fy = new Expr.VarRef("fy", FLOAT);
        return new ShaderFunction("octEncode", null, List.of(new Parameter("n", VEC3)), VEC2,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("sum", FLOAT, max(add(add(abs(x(n)), abs(y(n))), abs(z(n))), f(1e-6f))),
                        new Stmt.VarDecl("p", VEC2, div(xy(n), sum)),
                        new Stmt.If(lt(z(n), f(0f)), List.of(
                                new Stmt.VarDecl("sx", FLOAT, choose(ge(x(p), f(0f)), f(1f), f(-1f))),
                                new Stmt.VarDecl("sy", FLOAT, choose(ge(y(p), f(0f)), f(1f), f(-1f))),
                                new Stmt.VarDecl("fx", FLOAT, mul(sub(f(1f), abs(y(p))), sx)),
                                new Stmt.VarDecl("fy", FLOAT, mul(sub(f(1f), abs(x(p))), sy)),
                                set(p, v2(fx, fy))), List.of()),
                        ret(add(mul(p, f(0.5f)), f(0.5f)))));
    }

    /// Decodes normalized octahedral coordinates in {@code [0, 1]^2} back to a unit direction vector.
    private static ShaderFunction octDecodeHelper() {
        var uv = new Expr.VarRef("uv", VEC2);
        var fvec = new Expr.VarRef("fvec", VEC2);
        var n = new Expr.VarRef("n", VEC3);
        var sx = new Expr.VarRef("sx", FLOAT);
        var sy = new Expr.VarRef("sy", FLOAT);
        var fx = new Expr.VarRef("fx", FLOAT);
        var fy = new Expr.VarRef("fy", FLOAT);
        return new ShaderFunction("octDecode", null, List.of(new Parameter("uv", VEC2)), VEC3,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("fvec", VEC2, sub(mul(uv, f(2f)), f(1f))),
                        new Stmt.VarDecl("n", VEC3, v3(x(fvec), y(fvec),
                                sub(sub(f(1f), abs(x(fvec))), abs(y(fvec))))),
                        new Stmt.If(lt(z(n), f(0f)), List.of(
                                new Stmt.VarDecl("sx", FLOAT, choose(ge(x(n), f(0f)), f(1f), f(-1f))),
                                new Stmt.VarDecl("sy", FLOAT, choose(ge(y(n), f(0f)), f(1f), f(-1f))),
                                new Stmt.VarDecl("fx", FLOAT, mul(sub(f(1f), abs(y(fvec))), sx)),
                                new Stmt.VarDecl("fy", FLOAT, mul(sub(f(1f), abs(x(fvec))), sy)),
                                set(n, v3(fx, fy, z(n)))), List.of()),
                        ret(safeNorm(n))));
    }

    /// Samples a single tile inside the {@code 256 x 128} octahedral IBL atlas with half-texel inset clamp.
    private static ShaderFunction sampleIBLTileHelper() {
        var dir = new Expr.VarRef("dir", VEC3);
        var rect = new Expr.VarRef("rect", VEC4);
        var oct = new Expr.VarRef("oct", VEC2);
        var tilePx = new Expr.VarRef("tilePx", VEC2);
        var invPx = new Expr.VarRef("invPx", VEC2);
        var inner = new Expr.VarRef("inner", VEC2);
        var uv = new Expr.VarRef("uv", VEC2);
        return new ShaderFunction("sampleIBLTile", null,
                List.of(new Parameter("dir", VEC3), new Parameter("rect", VEC4)), VEC3,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("oct", VEC2, new Expr.Call("octEncode", VEC2, List.of(dir))),
                        new Stmt.VarDecl("tilePx", VEC2, mul(zw(rect),
                                v2(f(Oruto3DShaders.IBL_ATLAS_WIDTH), f(Oruto3DShaders.IBL_ATLAS_HEIGHT)))),
                        new Stmt.VarDecl("invPx", VEC2, div(v2(f(1f), f(1f)), max(tilePx, v2(f(1f), f(1f))))),
                        new Stmt.VarDecl("inner", VEC2, add(mul(sub(v2(f(1f), f(1f)), invPx), oct), mul(invPx, f(0.5f)))),
                        new Stmt.VarDecl("uv", VEC2, add(xy(rect), mul(inner, zw(rect)))),
                        ret(rgb(new Expr.TexSampleLod(IBL_ATLAS_TEX, IBL_SAMPLER, uv, f(0f))))));
    }

    private static Expr sampleIBLTile(Expr dir, float ox, float oy, float sx, float sy) {
        return new Expr.Call("sampleIBLTile", VEC3, List.of(dir, v4(f(ox), f(oy), f(sx), f(sy))));
    }

    /// Analytical split-sum environment BRDF approximation (Karis 2013).
    private static ShaderFunction envBRDFApproxHelper() {
        var roughness = new Expr.VarRef("roughness", FLOAT);
        var ndotv = new Expr.VarRef("ndotv", FLOAT);
        var r = new Expr.VarRef("r", VEC4);
        var a004 = new Expr.VarRef("a004", FLOAT);
        return new ShaderFunction("envBRDFApprox", null,
                List.of(new Parameter("roughness", FLOAT), new Parameter("ndotv", FLOAT)), VEC2,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("r", VEC4, add(
                                mul(roughness, v4(f(-1f), f(-0.0275f), f(-0.572f), f(0.022f))),
                                v4(f(1f), f(0.0425f), f(1.04f), f(-0.04f)))),
                        new Stmt.VarDecl("a004", FLOAT, add(
                                mul(min(mul(x(r), x(r)), pow(f(2f), mul(f(-9.28f), ndotv))), x(r)), y(r))),
                        ret(add(mul(v2(f(-1.04f), f(1.04f)), a004), zw(r)))));
    }

    /// Schlick Fresnel approximation using pure multiplications (no {@code pow}).
    private static ShaderFunction fresnelSchlickHelper() {
        var cosTheta = new Expr.VarRef("cosTheta", FLOAT);
        var f0 = new Expr.VarRef("f0", VEC3);
        var om = new Expr.VarRef("om", FLOAT);
        var om2 = new Expr.VarRef("om2", FLOAT);
        var om5 = new Expr.VarRef("om5", FLOAT);
        return new ShaderFunction("fresnelSchlick", null,
                List.of(new Parameter("cosTheta", FLOAT), new Parameter("f0", VEC3)), VEC3,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("om", FLOAT, saturate(sub(f(1f), cosTheta))),
                        new Stmt.VarDecl("om2", FLOAT, mul(om, om)),
                        new Stmt.VarDecl("om5", FLOAT, mul(mul(om2, om2), om)),
                        ret(add(f0, mul(sub(v3(f(1f), f(1f), f(1f)), f0), om5)))));
    }

    /// 3x3 (9-tap) hardware PCF shadow lookup using {@code TexSampleCompare}.
    private static ShaderFunction sampleShadowPCFHelper() {
        var worldPos = new Expr.VarRef("worldPos", VEC3);
        var n = new Expr.VarRef("n", VEC3);
        var params = sf(S_SHADOW_PARAMS);
        var biasedPos = new Expr.VarRef("biasedPos", VEC4);
        var lp = new Expr.VarRef("lp", VEC4);
        var invW = new Expr.VarRef("invW", FLOAT);
        var ndc = new Expr.VarRef("ndc", VEC3);
        var uv = new Expr.VarRef("uv", VEC2);
        var refZ = new Expr.VarRef("refZ", FLOAT);
        var sum = new Expr.VarRef("sum", FLOAT);
        var t = new Expr.VarRef("t", FLOAT);
        var ix = new Expr.VarRef("ix", INT);
        var iy = new Expr.VarRef("iy", INT);
        var tapUv = new Expr.VarRef("tapUv", VEC2);

        Expr outOfBounds = or(
                or(lt(x(uv), f(0f)), gt(x(uv), f(1f))),
                or(or(lt(y(uv), f(0f)), gt(y(uv), f(1f))),
                        or(lt(z(ndc), f(0f)), gt(z(ndc), f(1f)))));

        var body = List.<Stmt>of(
                new Stmt.VarDecl("biasedPos", VEC4, v4(
                        add(x(worldPos), mul(x(n), z(params))),
                        add(y(worldPos), mul(y(n), z(params))),
                        add(z(worldPos), mul(z(n), z(params))),
                        f(1f))),
                new Stmt.VarDecl("lp", VEC4, mulRows4(sf(S_SH0), sf(S_SH1), sf(S_SH2), sf(S_SH3), biasedPos)),
                new Stmt.VarDecl("invW", FLOAT, div(f(1f), max(w(lp), f(1e-6f)))),
                new Stmt.VarDecl("ndc", VEC3, mul(rgb(lp), invW)),
                // Canonical clip space is Y-up; shadow texture UV is top-left Y-down.
                new Stmt.VarDecl("uv", VEC2, v2(
                        add(mul(x(ndc), f(0.5f)), f(0.5f)),
                        add(mul(neg(y(ndc)), f(0.5f)), f(0.5f)))),
                new Stmt.If(outOfBounds, List.of(ret(f(1f))), List.of()),
                new Stmt.VarDecl("refZ", FLOAT, sub(z(ndc), y(params))),
                new Stmt.VarDecl("sum", FLOAT, f(0f)),
                new Stmt.VarDecl("t", FLOAT, w(params)),
                new Stmt.ForRange("iy", -1, 2, List.of(
                        new Stmt.ForRange("ix", -1, 2, List.of(
                                new Stmt.VarDecl("tapUv", VEC2, clamp(
                                        add(uv, v2(mul(cast(FLOAT, ix), t), mul(cast(FLOAT, iy), t))),
                                        v2(f(0f), f(0f)), v2(f(1f), f(1f)))),
                                set(sum, add(sum, new Expr.TexSampleCompare(
                                        SHADOW_DEPTH_TEX, SHADOW_SAMPLER, tapUv, refZ))))))),
                ret(mul(sum, f(1f / 9f))));
        return new ShaderFunction("sampleShadowPCF", null,
                List.of(new Parameter("worldPos", VEC3), new Parameter("n", VEC3)), FLOAT,
                List.of(), List.of(), body);
    }

    /// Khronos PBR Neutral tone mapper preserving UI and brand color accuracy.
    private static ShaderFunction toneMapNeutralHelper() {
        var color = new Expr.VarRef("color", VEC3);
        var xMin = new Expr.VarRef("xMin", FLOAT);
        var offset = new Expr.VarRef("offset", FLOAT);
        var c = new Expr.VarRef("c", VEC3);
        var peak = new Expr.VarRef("peak", FLOAT);
        var d = new Expr.VarRef("d", FLOAT);
        var newPeak = new Expr.VarRef("newPeak", FLOAT);
        var g = new Expr.VarRef("g", FLOAT);
        return new ShaderFunction("toneMapNeutralKHR", null, List.of(new Parameter("color", VEC3)), VEC3,
                List.of(), List.of(), List.of(
                        new Stmt.VarDecl("xMin", FLOAT, min(x(color), min(y(color), z(color)))),
                        new Stmt.VarDecl("offset", FLOAT, choose(lt(xMin, f(0.08f)),
                                sub(xMin, mul(mul(f(6.25f), xMin), xMin)), f(0.04f))),
                        new Stmt.VarDecl("c", VEC3, max(sub(color, offset), v3(f(0f), f(0f), f(0f)))),
                        new Stmt.VarDecl("peak", FLOAT, max(x(c), max(y(c), z(c)))),
                        new Stmt.If(lt(peak, f(0.76f)), List.of(ret(saturate(c))), List.of()),
                        new Stmt.VarDecl("d", FLOAT, f(0.24f)),
                        new Stmt.VarDecl("newPeak", FLOAT, sub(f(1f),
                                div(mul(d, d), max(sub(add(peak, d), f(0.76f)), f(1e-5f))))),
                        set(c, mul(c, div(newPeak, max(peak, f(1e-5f))))),
                        new Stmt.VarDecl("g", FLOAT, sub(f(1f),
                                div(f(1f), add(mul(f(0.15f), sub(peak, newPeak)), f(1f))))),
                        ret(saturate(mix(c, v3(newPeak, newPeak, newPeak), g)))));
    }

    // --- Vertex shaders ---
    private static ShaderFunction vsPBR() {
        var pos = new Expr.StageInputRef(V_POS);
        var nrm = new Expr.StageInputRef(V_NORMAL);
        var tan = new Expr.StageInputRef(V_TANGENT);
        var uv = new Expr.StageInputRef(V_UV);
        var col = new Expr.StageInputRef(V_COLOR);

        var p = new Expr.VarRef("p", VEC4);
        var wp = new Expr.VarRef("wp", VEC4);
        var wn = new Expr.VarRef("wn", VEC3);
        var wt = new Expr.VarRef("wt", VEC3);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.VarDecl("wp", VEC4, mulRows4(df(D_M0), df(D_M1), df(D_M2), df(D_M3), p)),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(sf(S_VP0), sf(S_VP1), sf(S_VP2), sf(S_VP3), wp)),
                new Stmt.StageOutputWrite(O_WORLD_POS, wp),
                new Stmt.VarDecl("wn", VEC3, safeNorm(mulRows3(df(D_N0), df(D_N1), df(D_N2), rgb(nrm)))),
                new Stmt.StageOutputWrite(O_WORLD_NORMAL, v4(x(wn), y(wn), z(wn), f(0f))),
                new Stmt.VarDecl("wt", VEC3, safeNorm(mulRows3(df(D_M0), df(D_M1), df(D_M2), rgb(tan)))),
                new Stmt.StageOutputWrite(O_WORLD_TANGENT, v4(x(wt), y(wt), z(wt), w(tan))),
                new Stmt.StageOutputWrite(O_UV, uv),
                new Stmt.StageOutputWrite(O_COLOR, col));
        return new ShaderFunction(Oruto3DShaders.VS_PBR, VERTEX, List.of(), null,
                PBR_VERTEX_INPUTS,
                List.of(OUT_CLIP, O_WORLD_POS, O_WORLD_NORMAL, O_WORLD_TANGENT, O_UV, O_COLOR),
                body);
    }

    private static ShaderFunction vsPBRInstanced() {
        var pos = new Expr.StageInputRef(V_POS);
        var nrm = new Expr.StageInputRef(V_NORMAL);
        var tan = new Expr.StageInputRef(V_TANGENT);
        var uv = new Expr.StageInputRef(V_UV);
        var col = new Expr.StageInputRef(V_COLOR);
        var row0 = new Expr.StageInputRef(I_ROW0);
        var row1 = new Expr.StageInputRef(I_ROW1);
        var row2 = new Expr.StageInputRef(I_ROW2);
        var row3 = new Expr.StageInputRef(I_ROW3);
        var tint = new Expr.StageInputRef(I_TINT);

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
        var wt = new Expr.VarRef("wt", VEC3);

        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.VarDecl("wp", VEC4, mulRows4(row0, row1, row2, row3, p)),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(sf(S_VP0), sf(S_VP1), sf(S_VP2), sf(S_VP3), wp)),
                new Stmt.StageOutputWrite(O_WORLD_POS, wp),
                new Stmt.VarDecl("r0", VEC3, rgb(row0)),
                new Stmt.VarDecl("r1", VEC3, rgb(row1)),
                new Stmt.VarDecl("r2", VEC3, rgb(row2)),
                new Stmt.VarDecl("c0", VEC3, cross(r1, r2)),
                new Stmt.VarDecl("c1", VEC3, cross(r2, r0)),
                new Stmt.VarDecl("c2", VEC3, cross(r0, r1)),
                new Stmt.VarDecl("detSign", FLOAT, choose(lt(dot(r0, c0), f(0f)), f(-1f), f(1f))),
                new Stmt.VarDecl("wn", VEC3, safeNorm(mul(
                        v3(dot(c0, rgb(nrm)), dot(c1, rgb(nrm)), dot(c2, rgb(nrm))), detSign))),
                new Stmt.StageOutputWrite(O_WORLD_NORMAL, v4(x(wn), y(wn), z(wn), f(0f))),
                new Stmt.VarDecl("wt", VEC3, safeNorm(mulRows3(row0, row1, row2, rgb(tan)))),
                new Stmt.StageOutputWrite(O_WORLD_TANGENT, v4(x(wt), y(wt), z(wt), mul(w(tan), detSign))),
                new Stmt.StageOutputWrite(O_UV, uv),
                new Stmt.StageOutputWrite(O_COLOR, mul(col, tint)));
        return new ShaderFunction(Oruto3DShaders.VS_PBR_INSTANCED, VERTEX, List.of(), null,
                PBR_INSTANCED_INPUTS,
                List.of(OUT_CLIP, O_WORLD_POS, O_WORLD_NORMAL, O_WORLD_TANGENT, O_UV, O_COLOR),
                body);
    }

    private static ShaderFunction vsShadowDepth() {
        var pos = new Expr.StageInputRef(V_POS);
        var p = new Expr.VarRef("p", VEC4);
        var wp = new Expr.VarRef("wp", VEC4);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.VarDecl("wp", VEC4, mulRows4(df(D_M0), df(D_M1), df(D_M2), df(D_M3), p)),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(sf(S_VP0), sf(S_VP1), sf(S_VP2), sf(S_VP3), wp)));
        return new ShaderFunction(Oruto3DShaders.VS_SHADOW_DEPTH, VERTEX, List.of(), null,
                PBR_VERTEX_INPUTS, List.of(OUT_CLIP), body);
    }

    private static ShaderFunction vsShadowDepthInstanced() {
        var pos = new Expr.StageInputRef(V_POS);
        var row0 = new Expr.StageInputRef(I_ROW0);
        var row1 = new Expr.StageInputRef(I_ROW1);
        var row2 = new Expr.StageInputRef(I_ROW2);
        var row3 = new Expr.StageInputRef(I_ROW3);
        var p = new Expr.VarRef("p", VEC4);
        var wp = new Expr.VarRef("wp", VEC4);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("p", VEC4, v4(x(pos), y(pos), z(pos), f(1f))),
                new Stmt.VarDecl("wp", VEC4, mulRows4(row0, row1, row2, row3, p)),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(sf(S_VP0), sf(S_VP1), sf(S_VP2), sf(S_VP3), wp)));
        return new ShaderFunction(Oruto3DShaders.VS_SHADOW_DEPTH_INSTANCED, VERTEX, List.of(), null,
                PBR_INSTANCED_INPUTS, List.of(OUT_CLIP), body);
    }

    // --- Fragment shader: Metallic-roughness PBR + 4-light loop + 3x3 PCF + octahedral IBL + fog + tone map ---
    private static ShaderFunction fsPBR() {
        var inWp = new Expr.StageInputRef(I_WORLD_POS);
        var inN = new Expr.StageInputRef(I_WORLD_NORMAL);
        var inT = new Expr.StageInputRef(I_WORLD_TANGENT);
        var inUv = new Expr.StageInputRef(I_UV);
        var inCol = new Expr.StageInputRef(I_COLOR);

        var uv0 = df(D_UV0);
        var uv1 = df(D_UV1);
        var pbrP = df(D_PBR_PARAMS);
        var emisIor = df(D_EMISSIVE_IOR);
        var camLights = sf(S_CAM_LIGHTS);
        var fogTone = sf(S_FOG_TONE);

        var flags = new Expr.VarRef("flags", UINT);
        var scaledUv = new Expr.VarRef("scaledUv", VEC2);
        var uv = new Expr.VarRef("uv", VEC2);
        var base = new Expr.VarRef("base", VEC4);
        var alpha = new Expr.VarRef("alpha", FLOAT);
        var color = new Expr.VarRef("color", VEC3);
        var mr = new Expr.VarRef("mr", VEC4);
        var metallic = new Expr.VarRef("metallic", FLOAT);
        var roughness = new Expr.VarRef("roughness", FLOAT);
        var ao = new Expr.VarRef("ao", FLOAT);
        var emissive = new Expr.VarRef("emissive", VEC3);
        var n = new Expr.VarRef("n", VEC3);
        var vDir = new Expr.VarRef("vDir", VEC3);
        var tVec = new Expr.VarRef("tVec", VEC3);
        var handed = new Expr.VarRef("handed", FLOAT);
        var bVec = new Expr.VarRef("bVec", VEC3);
        var nTex = new Expr.VarRef("nTex", VEC3);
        var f0 = new Expr.VarRef("f0", VEC3);
        var aRough = new Expr.VarRef("aRough", FLOAT);
        var a2 = new Expr.VarRef("a2", FLOAT);
        var ndotv = new Expr.VarRef("ndotv", FLOAT);
        var direct = new Expr.VarRef("direct", VEC3);
        var lightCount = new Expr.VarRef("lightCount", INT);
        var li = new Expr.VarRef("li", INT);
        var lPosType = new Expr.VarRef("lPosType", VEC4);
        var lDirRange = new Expr.VarRef("lDirRange", VEC4);
        var lColorInt = new Expr.VarRef("lColorInt", VEC4);
        var lConeSh = new Expr.VarRef("lConeSh", VEC4);
        var lType = new Expr.VarRef("lType", INT);
        var lVec = new Expr.VarRef("lVec", VEC3);
        var dist = new Expr.VarRef("dist", FLOAT);
        var atten = new Expr.VarRef("atten", FLOAT);
        var ratio = new Expr.VarRef("ratio", FLOAT);
        var r2 = new Expr.VarRef("r2", FLOAT);
        var win = new Expr.VarRef("win", FLOAT);
        var cosAng = new Expr.VarRef("cosAng", FLOAT);
        var spot = new Expr.VarRef("spot", FLOAT);
        var ndotl = new Expr.VarRef("ndotl", FLOAT);
        var hVec = new Expr.VarRef("hVec", VEC3);
        var ndoth = new Expr.VarRef("ndoth", FLOAT);
        var vdoth = new Expr.VarRef("vdoth", FLOAT);
        var denom = new Expr.VarRef("denom", FLOAT);
        var dGgx = new Expr.VarRef("dGgx", FLOAT);
        var ggxv = new Expr.VarRef("ggxv", FLOAT);
        var ggxl = new Expr.VarRef("ggxl", FLOAT);
        var vis = new Expr.VarRef("vis", FLOAT);
        var fres = new Expr.VarRef("fres", VEC3);
        var kD = new Expr.VarRef("kD", VEC3);
        var spec = new Expr.VarRef("spec", VEC3);
        var shadow = new Expr.VarRef("shadow", FLOAT);
        var radiance = new Expr.VarRef("radiance", VEC3);
        var refl = new Expr.VarRef("refl", VEC3);
        var mipF = new Expr.VarRef("mipF", FLOAT);
        var mipT = new Expr.VarRef("mipT", FLOAT);
        var pref = new Expr.VarRef("pref", VEC3);
        var diffIbl = new Expr.VarRef("diffIbl", VEC3);
        var brdf = new Expr.VarRef("brdf", VEC2);
        var fEnv = new Expr.VarRef("fEnv", VEC3);
        var kDEnv = new Expr.VarRef("kDEnv", VEC3);
        var hemi = new Expr.VarRef("hemi", VEC3);
        var iblAmt = new Expr.VarRef("iblAmt", FLOAT);
        var ambient = new Expr.VarRef("ambient", VEC3);
        var fogDist = new Expr.VarRef("fogDist", FLOAT);
        var fogF = new Expr.VarRef("fogF", FLOAT);
        var fogMode = new Expr.VarRef("fogMode", INT);
        var toneMode = new Expr.VarRef("toneMode", INT);

        var body = new ArrayList<Stmt>();
        body.add(new Stmt.VarDecl("flags", UINT, cast(UINT, w(uv1))));

        // Apply KHR_texture_transform: scale -> rotate -> translate.
        body.add(new Stmt.VarDecl("scaledUv", VEC2, mul(xy(inUv), zw(uv0))));
        body.add(new Stmt.VarDecl("uv", VEC2, add(v2(
                sub(mul(x(scaledUv), x(uv1)), mul(y(scaledUv), y(uv1))),
                add(mul(x(scaledUv), y(uv1)), mul(y(scaledUv), x(uv1)))),
                xy(uv0))));

        // Albedo + alpha mask discard.
        body.add(new Stmt.VarDecl("base", VEC4, mul(
                mul(new Expr.TexSampleLod(ALBEDO_TEX, PBR_SAMPLER, uv, f(0f)), df(D_BASE_COLOR)),
                inCol)));
        body.add(when(and(gt(z(uv1), f(0f)), lt(a(base), z(uv1))), new Stmt.Discard()));
        body.add(new Stmt.VarDecl("alpha", FLOAT, a(base)));
        body.add(new Stmt.VarDecl("color", VEC3, rgb(base)));

        // Unlit fast path skips PBR lighting while keeping fog & tone mapping.
        var pbrBody = new ArrayList<Stmt>();
        pbrBody.add(new Stmt.VarDecl("mr", VEC4, new Expr.TexSampleLod(METAL_ROUGH_TEX, PBR_SAMPLER, uv, f(0f))));
        pbrBody.add(new Stmt.VarDecl("roughness", FLOAT, clamp(mul(y(pbrP), y(mr)), f(0.04f), f(1f))));
        pbrBody.add(new Stmt.VarDecl("metallic", FLOAT, clamp(mul(x(pbrP), z(mr)), f(0f), f(1f))));
        pbrBody.add(new Stmt.VarDecl("ao", FLOAT, mix(f(1f),
                x(new Expr.TexSampleLod(OCCLUSION_TEX, PBR_SAMPLER, uv, f(0f))), w(pbrP))));
        pbrBody.add(new Stmt.VarDecl("emissive", VEC3, mul(
                rgb(new Expr.TexSampleLod(EMISSIVE_TEX, PBR_SAMPLER, uv, f(0f))), rgb(emisIor))));

        pbrBody.add(new Stmt.VarDecl("vDir", VEC3, safeNorm(sub(rgb(camLights), rgb(inWp)))));
        pbrBody.add(new Stmt.VarDecl("n", VEC3, safeNorm(rgb(inN))));
        pbrBody.add(when(and(has(flags, Oruto3DShaders.PBR_FLAG_DOUBLE_SIDED), lt(dot(n, vDir), f(0f))),
                set(n, neg(n))));

        // Tangent-space normal mapping when enabled.
        pbrBody.add(when(has(flags, Oruto3DShaders.PBR_FLAG_HAS_NORMAL_MAP),
                new Stmt.VarDecl("tVec", VEC3, safeNorm(sub(rgb(inT), mul(n, dot(n, rgb(inT)))))),
                new Stmt.VarDecl("handed", FLOAT, choose(lt(abs(w(inT)), f(0.5f)), f(1f), w(inT))),
                new Stmt.VarDecl("bVec", VEC3, mul(cross(n, tVec), handed)),
                new Stmt.VarDecl("nTex", VEC3, sub(mul(
                        rgb(new Expr.TexSampleLod(NORMAL_TEX, PBR_SAMPLER, uv, f(0f))), f(2f)), f(1f))),
                set(nTex, v3(mul(x(nTex), z(pbrP)), mul(y(nTex), z(pbrP)), z(nTex))),
                set(n, safeNorm(add(add(mul(tVec, x(nTex)), mul(bVec, y(nTex))), mul(n, z(nTex)))))));

        // Base reflectance F0 from dielectric IOR blended with metallic albedo.
        pbrBody.add(new Stmt.VarDecl("f0", VEC3, mix(v3(w(emisIor), w(emisIor), w(emisIor)), color, metallic)));
        pbrBody.add(new Stmt.VarDecl("aRough", FLOAT, mul(roughness, roughness)));
        pbrBody.add(new Stmt.VarDecl("a2", FLOAT, max(mul(aRough, aRough), f(1e-4f))));
        pbrBody.add(new Stmt.VarDecl("ndotv", FLOAT, max(dot(n, vDir), f(1e-4f))));
        pbrBody.add(new Stmt.VarDecl("direct", VEC3, v3(f(0f), f(0f), f(0f))));
        pbrBody.add(new Stmt.VarDecl("lightCount", INT, cast(INT, w(camLights))));

        // 4-light punctual loop (directional / point / spot).
        var loopBody = new ArrayList<Stmt>();
        loopBody.add(new Stmt.VarDecl("lPosType", VEC4, sf(L0_POS)));
        loopBody.add(new Stmt.VarDecl("lDirRange", VEC4, sf(L0_DIR)));
        loopBody.add(new Stmt.VarDecl("lColorInt", VEC4, sf(L0_COL)));
        loopBody.add(new Stmt.VarDecl("lConeSh", VEC4, sf(L0_CONE)));
        loopBody.add(new Stmt.If(eq(li, new Expr.IntLit(1)),
                List.of(set(lPosType, sf(L1_POS)), set(lDirRange, sf(L1_DIR)),
                        set(lColorInt, sf(L1_COL)), set(lConeSh, sf(L1_CONE))),
                List.of(new Stmt.If(eq(li, new Expr.IntLit(2)),
                        List.of(set(lPosType, sf(L2_POS)), set(lDirRange, sf(L2_DIR)),
                                set(lColorInt, sf(L2_COL)), set(lConeSh, sf(L2_CONE))),
                        List.of(when(eq(li, new Expr.IntLit(3)),
                                set(lPosType, sf(L3_POS)), set(lDirRange, sf(L3_DIR)),
                                set(lColorInt, sf(L3_COL)), set(lConeSh, sf(L3_CONE))))))));

        loopBody.add(new Stmt.VarDecl("lType", INT, cast(INT, w(lPosType))));
        var evalLight = new ArrayList<Stmt>();
        evalLight.add(new Stmt.VarDecl("lVec", VEC3, safeNorm(neg(rgb(lDirRange)))));
        evalLight.add(new Stmt.VarDecl("atten", FLOAT, f(1f)));
        // Point or spot light: windowed inverse-square attenuation.
        evalLight.add(when(ge(lType, new Expr.IntLit(Oruto3DShaders.LIGHT_TYPE_POINT)),
                new Stmt.VarDecl("dist", FLOAT, length(sub(rgb(lPosType), rgb(inWp)))),
                set(lVec, safeNorm(sub(rgb(lPosType), rgb(inWp)))),
                set(atten, div(f(1f), add(mul(dist, dist), f(1f)))),
                when(gt(w(lDirRange), f(0f)),
                        new Stmt.VarDecl("ratio", FLOAT, div(dist, w(lDirRange))),
                        new Stmt.VarDecl("r2", FLOAT, mul(ratio, ratio)),
                        new Stmt.VarDecl("win", FLOAT, saturate(sub(f(1f), mul(r2, r2)))),
                        set(atten, mul(atten, mul(win, win)))),
                // Spot light smooth cone falloff.
                when(eq(lType, new Expr.IntLit(Oruto3DShaders.LIGHT_TYPE_SPOT)),
                        new Stmt.VarDecl("cosAng", FLOAT, dot(neg(lVec), safeNorm(rgb(lDirRange)))),
                        new Stmt.VarDecl("spot", FLOAT, saturate(mul(sub(cosAng, x(lConeSh)), y(lConeSh)))),
                        set(atten, mul(atten, mul(spot, spot))))));

        evalLight.add(new Stmt.VarDecl("ndotl", FLOAT, max(dot(n, lVec), f(0f))));
        var shadeLit = new ArrayList<Stmt>();
        shadeLit.add(new Stmt.VarDecl("hVec", VEC3, safeNorm(add(lVec, vDir))));
        shadeLit.add(new Stmt.VarDecl("ndoth", FLOAT, max(dot(n, hVec), f(0f))));
        shadeLit.add(new Stmt.VarDecl("vdoth", FLOAT, max(dot(vDir, hVec), f(0f))));
        shadeLit.add(new Stmt.VarDecl("denom", FLOAT, add(mul(mul(ndoth, ndoth), sub(a2, f(1f))), f(1f))));
        shadeLit.add(new Stmt.VarDecl("dGgx", FLOAT, div(a2, max(mul(mul(f(PI), denom), denom), f(1e-6f)))));
        shadeLit.add(new Stmt.VarDecl("ggxv", FLOAT, mul(ndotl, sqrt(add(mul(mul(ndotv, ndotv), sub(f(1f), a2)), a2)))));
        shadeLit.add(new Stmt.VarDecl("ggxl", FLOAT, mul(ndotv, sqrt(add(mul(mul(ndotl, ndotl), sub(f(1f), a2)), a2)))));
        shadeLit.add(new Stmt.VarDecl("vis", FLOAT, div(f(0.5f), max(add(ggxv, ggxl), f(1e-5f)))));
        shadeLit.add(new Stmt.VarDecl("fres", VEC3, new Expr.Call("fresnelSchlick", VEC3, List.of(vdoth, f0))));
        shadeLit.add(new Stmt.VarDecl("kD", VEC3, mul(mul(sub(v3(f(1f), f(1f), f(1f)), fres),
                sub(f(1f), metallic)), mul(color, f(INV_PI)))));
        shadeLit.add(new Stmt.VarDecl("spec", VEC3, mul(fres, mul(dGgx, vis))));
        shadeLit.add(new Stmt.VarDecl("shadow", FLOAT, f(1f)));
        shadeLit.add(when(and(gt(x(sf(S_SHADOW_PARAMS)), f(0.5f)), gt(z(lConeSh), f(0.5f))),
                set(shadow, new Expr.Call("sampleShadowPCF", FLOAT, List.of(rgb(inWp), n)))));
        shadeLit.add(new Stmt.VarDecl("radiance", VEC3, mul(rgb(lColorInt),
                mul(mul(w(lColorInt), atten), mul(shadow, ndotl)))));
        shadeLit.add(set(direct, add(direct, mul(add(kD, spec), radiance))));
        evalLight.add(new Stmt.If(and(gt(ndotl, f(0f)), gt(atten, f(0f))), shadeLit, List.of()));

        loopBody.add(new Stmt.If(and(lt(li, lightCount), gt(lType, new Expr.IntLit(0))), evalLight, List.of()));
        pbrBody.add(new Stmt.ForRange("li", 0, Oruto3DShaders.PBR_MAX_LIGHTS, loopBody));

        // Octahedral IBL sampling across 4 roughness bands + diffuse irradiance + analytical split-sum.
        pbrBody.add(new Stmt.VarDecl("refl", VEC3, safeNorm(sub(mul(n, mul(f(2f), dot(n, vDir))), vDir))));
        pbrBody.add(new Stmt.VarDecl("mipF", FLOAT, mul(roughness, f(3f))));
        pbrBody.add(new Stmt.VarDecl("pref", VEC3, v3(f(0f), f(0f), f(0f))));
        pbrBody.add(new Stmt.If(lt(mipF, f(1f)),
                List.of(set(pref, mix(
                        sampleIBLTile(refl, 0f, 0f, 0.5f, 1f),
                        sampleIBLTile(refl, 0.5f, 0f, 0.25f, 0.5f),
                        mipF))),
                List.of(new Stmt.If(lt(mipF, f(2f)),
                        List.of(new Stmt.VarDecl("mipT", FLOAT, sub(mipF, f(1f))),
                                set(pref, mix(
                                        sampleIBLTile(refl, 0.5f, 0f, 0.25f, 0.5f),
                                        sampleIBLTile(refl, 0.75f, 0f, 0.25f, 0.5f),
                                        mipT))),
                        List.of(set(pref, mix(
                                sampleIBLTile(refl, 0.75f, 0f, 0.25f, 0.5f),
                                sampleIBLTile(refl, 0.5f, 0.5f, 0.25f, 0.5f),
                                saturate(sub(mipF, f(2f))))))))));

        pbrBody.add(new Stmt.VarDecl("diffIbl", VEC3, sampleIBLTile(n, 0.75f, 0.5f, 0.25f, 0.5f)));
        pbrBody.add(new Stmt.VarDecl("brdf", VEC2, new Expr.Call("envBRDFApprox", VEC2, List.of(roughness, ndotv))));
        pbrBody.add(new Stmt.VarDecl("fEnv", VEC3, add(f0, mul(sub(max(
                v3(sub(f(1f), roughness), sub(f(1f), roughness), sub(f(1f), roughness)), f0), f0),
                mul(mul(sub(f(1f), ndotv), sub(f(1f), ndotv)),
                        mul(mul(sub(f(1f), ndotv), sub(f(1f), ndotv)), sub(f(1f), ndotv)))))));
        pbrBody.add(new Stmt.VarDecl("kDEnv", VEC3, mul(sub(v3(f(1f), f(1f), f(1f)), fEnv), sub(f(1f), metallic))));
        pbrBody.add(new Stmt.VarDecl("iblAmt", FLOAT, w(sf(S_HEMI_GROUND))));
        pbrBody.add(new Stmt.VarDecl("hemi", VEC3, mul(
                mix(rgb(sf(S_HEMI_GROUND)), rgb(sf(S_HEMI_SKY)), saturate(add(mul(y(n), f(0.5f)), f(0.5f)))),
                w(sf(S_HEMI_SKY)))));
        pbrBody.add(new Stmt.VarDecl("ambient", VEC3, add(
                mul(add(mul(mul(kDEnv, color), diffIbl), mul(pref, add(mul(fEnv, x(brdf)), y(brdf)))), iblAmt),
                mul(color, hemi))));
        pbrBody.add(set(color, add(add(direct, mul(ambient, ao)), emissive)));

        body.add(new Stmt.If(new Expr.Unary(UnaryOp.NOT, has(flags, Oruto3DShaders.PBR_FLAG_UNLIT)),
                pbrBody, List.of()));

        // Fog3D (LINEAR / EXPONENTIAL).
        body.add(new Stmt.VarDecl("fogMode", INT, cast(INT, w(sf(S_FOG_COLOR)))));
        body.add(when(gt(fogMode, new Expr.IntLit(0)),
                new Stmt.VarDecl("fogDist", FLOAT, length(sub(rgb(inWp), rgb(camLights)))),
                new Stmt.VarDecl("fogF", FLOAT, f(0f)),
                new Stmt.If(eq(fogMode, new Expr.IntLit(Oruto3DShaders.FOG_MODE_LINEAR)),
                        List.of(set(fogF, saturate(div(sub(fogDist, x(fogTone)),
                                max(sub(y(fogTone), x(fogTone)), f(1e-4f)))))),
                        List.of(set(fogF, saturate(sub(f(1f),
                                pow(f(2.7182818f), mul(neg(z(fogTone)), fogDist))))))),
                set(color, mix(color, rgb(sf(S_FOG_COLOR)), fogF))));

        // ToneMapping3D (NONE / ACES_FILMIC / NEUTRAL_KHR).
        body.add(new Stmt.VarDecl("toneMode", INT, cast(INT, w(fogTone))));
        body.add(new Stmt.If(eq(toneMode, new Expr.IntLit(Oruto3DShaders.TONE_MAPPING_ACES_FILMIC)),
                List.of(set(color, saturate(div(
                        mul(color, add(mul(color, f(2.51f)), f(0.03f))),
                        add(mul(color, add(mul(color, f(2.43f)), f(0.59f))), f(0.14f)))))),
                List.of(when(eq(toneMode, new Expr.IntLit(Oruto3DShaders.TONE_MAPPING_NEUTRAL_KHR)),
                        set(color, new Expr.Call("toneMapNeutralKHR", VEC3, List.of(color)))))));

        // Premultiplied linear RGBA output.
        body.add(new Stmt.StageOutputWrite(OUT_FRAG, v4(mul(color, alpha), alpha)));

        return new ShaderFunction(Oruto3DShaders.FS_PBR, FRAGMENT, List.of(), null,
                List.of(IN_FRAG_POS, I_WORLD_POS, I_WORLD_NORMAL, I_WORLD_TANGENT, I_UV, I_COLOR),
                List.of(OUT_FRAG), body);
    }

    /// World-normal visualization fragment shader matching {@code VS_PBR} and {@code VS_PBR_INSTANCED} varyings 1:1.
    private static ShaderFunction fsNormals() {
        var inWp = new Expr.StageInputRef(I_WORLD_POS);
        var inN = new Expr.StageInputRef(I_WORLD_NORMAL);
        var flags = new Expr.VarRef("flags", UINT);
        var n = new Expr.VarRef("n", VEC3);
        var vDir = new Expr.VarRef("vDir", VEC3);
        var enc = new Expr.VarRef("enc", VEC3);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("flags", UINT, cast(UINT, w(df(D_UV1)))),
                new Stmt.VarDecl("n", VEC3, safeNorm(rgb(inN))),
                new Stmt.VarDecl("vDir", VEC3, safeNorm(sub(rgb(sf(S_CAM_LIGHTS)), rgb(inWp)))),
                when(and(has(flags, Oruto3DShaders.PBR_FLAG_DOUBLE_SIDED), lt(dot(n, vDir), f(0f))),
                        set(n, neg(n))),
                new Stmt.VarDecl("enc", VEC3, saturate(add(mul(n, f(0.5f)), f(0.5f)))),
                new Stmt.StageOutputWrite(OUT_FRAG, v4(x(enc), y(enc), z(enc), f(1f))));
        return new ShaderFunction(Oruto3DShaders.FS_NORMALS, FRAGMENT, List.of(), null,
                List.of(IN_FRAG_POS, I_WORLD_POS, I_WORLD_NORMAL, I_WORLD_TANGENT, I_UV, I_COLOR),
                List.of(OUT_FRAG), body);
    }

    // --- Compute shader: Procedural RoomEnvironment / Neutral Dome octahedral IBL prefilter ---
    private static ShaderFunction evalEnvRadianceHelper() {
        var dir = new Expr.VarRef("dir", VEC3);
        var roughness = new Expr.VarRef("roughness", FLOAT);
        var mode = new Expr.VarRef("mode", INT);
        var sky = new Expr.VarRef("sky", VEC3);
        var ground = new Expr.VarRef("ground", VEC3);
        var base = new Expr.VarRef("base", VEC3);
        var invR = new Expr.VarRef("invR", FLOAT);
        var sharp = new Expr.VarRef("sharp", FLOAT);
        var kDir = new Expr.VarRef("kDir", VEC3);
        var fDir = new Expr.VarRef("fDir", VEC3);
        var rDir = new Expr.VarRef("rDir", VEC3);
        var kLobe = new Expr.VarRef("kLobe", FLOAT);
        var fLobe = new Expr.VarRef("fLobe", FLOAT);
        var rLobe = new Expr.VarRef("rLobe", FLOAT);

        var body = List.<Stmt>of(
                new Stmt.VarDecl("sky", VEC3, rgb(iblf(IBL_SKY))),
                new Stmt.VarDecl("ground", VEC3, rgb(iblf(IBL_GROUND))),
                new Stmt.VarDecl("base", VEC3, mul(
                        mix(ground, sky, saturate(add(mul(y(dir), f(0.5f)), f(0.5f)))),
                        w(iblf(IBL_SKY)))),
                new Stmt.VarDecl("invR", FLOAT, saturate(sub(f(1f), roughness))),
                new Stmt.VarDecl("sharp", FLOAT, add(f(1.5f), mul(mul(invR, invR), f(22f)))),
                new Stmt.VarDecl("kDir", VEC3, safeNorm(v3(f(0.55f), f(0.68f), f(0.48f)))),
                new Stmt.VarDecl("fDir", VEC3, safeNorm(v3(f(-0.72f), f(0.32f), f(0.61f)))),
                new Stmt.VarDecl("rDir", VEC3, safeNorm(v3(f(-0.15f), f(0.45f), f(-0.88f)))),
                new Stmt.VarDecl("kLobe", FLOAT, pow(max(dot(dir, kDir), f(1e-6f)), sharp)),
                new Stmt.VarDecl("fLobe", FLOAT, pow(max(dot(dir, fDir), f(1e-6f)), mul(sharp, f(0.5f)))),
                new Stmt.VarDecl("rLobe", FLOAT, pow(max(dot(dir, rDir), f(1e-6f)), mul(sharp, f(0.75f)))),
                new Stmt.If(eq(mode, new Expr.IntLit(Oruto3DShaders.IBL_MODE_STUDIO)),
                        List.of(set(base, add(base, add(
                                mul(rgb(iblf(IBL_KEY)), mul(kLobe, w(iblf(IBL_KEY)))),
                                add(mul(rgb(iblf(IBL_FILL)), mul(fLobe, w(iblf(IBL_FILL)))),
                                        mul(rgb(iblf(IBL_RIM)), mul(rLobe, w(iblf(IBL_RIM))))))))),
                        List.of(set(base, add(base, mul(rgb(iblf(IBL_KEY)),
                                mul(mul(kLobe, f(0.35f)), w(iblf(IBL_KEY)))))))),
                ret(clamp(mul(base, w(iblf(IBL_ATLAS))), v3(f(0f), f(0f), f(0f)), v3(f(1f), f(1f), f(1f)))));
        return new ShaderFunction("evalEnvRadiance", null,
                List.of(new Parameter("dir", VEC3), new Parameter("roughness", FLOAT), new Parameter("mode", INT)),
                VEC3, List.of(), List.of(), body);
    }

    private static ShaderFunction csIBLPrefilter() {
        var gid = new Expr.StageInputRef(CS_GID);
        var atlas = iblf(IBL_ATLAS);
        var px = new Expr.VarRef("px", UINT);
        var py = new Expr.VarRef("py", UINT);
        var width = new Expr.VarRef("width", UINT);
        var height = new Expr.VarRef("height", UINT);
        var halfW = new Expr.VarRef("halfW", UINT);
        var qW = new Expr.VarRef("qW", UINT);
        var halfH = new Expr.VarRef("halfH", UINT);
        var tileUv = new Expr.VarRef("tileUv", VEC2);
        var rough = new Expr.VarRef("rough", FLOAT);
        var dir = new Expr.VarRef("dir", VEC3);
        var rad = new Expr.VarRef("rad", VEC3);
        var mode = new Expr.VarRef("mode", INT);

        var body = List.<Stmt>of(
                new Stmt.VarDecl("px", UINT, x(gid)),
                new Stmt.VarDecl("py", UINT, y(gid)),
                new Stmt.VarDecl("width", UINT, cast(UINT, x(atlas))),
                new Stmt.VarDecl("height", UINT, cast(UINT, y(atlas))),
                when(and(lt(px, width), lt(py, height)),
                        new Stmt.VarDecl("halfW", UINT, shr(width, u(1))),
                        new Stmt.VarDecl("qW", UINT, shr(width, u(2))),
                        new Stmt.VarDecl("halfH", UINT, shr(height, u(1))),
                        new Stmt.VarDecl("tileUv", VEC2, v2(f(0.5f), f(0.5f))),
                        new Stmt.VarDecl("rough", FLOAT, f(0f)),
                        // Tile map matches sampleIBLTile in FS_PBR:
                        // [0, 0.5) x [0, 1)         = specular mip 0 (r = 0.0)
                        // [0.5, 0.75) x [0, 0.5)    = specular mip 1 (r = 1/3)
                        // [0.75, 1.0) x [0, 0.5)    = specular mip 2 (r = 2/3)
                        // [0.5, 0.75) x [0.5, 1.0)  = specular mip 3 (r = 1.0)
                        // [0.75, 1.0) x [0.5, 1.0)  = diffuse irradiance (r = 1.0)
                        new Stmt.If(lt(px, halfW),
                                List.of(
                                        set(tileUv, v2(
                                                div(add(cast(FLOAT, px), f(0.5f)), max(cast(FLOAT, halfW), f(1f))),
                                                div(add(cast(FLOAT, py), f(0.5f)), max(cast(FLOAT, height), f(1f))))),
                                        set(rough, f(0f))),
                                List.of(new Stmt.If(lt(py, halfH),
                                        List.of(new Stmt.If(lt(px, add(halfW, qW)),
                                                List.of(
                                                        set(tileUv, v2(
                                                                div(add(cast(FLOAT, sub(px, halfW)), f(0.5f)), max(cast(FLOAT, qW), f(1f))),
                                                                div(add(cast(FLOAT, py), f(0.5f)), max(cast(FLOAT, halfH), f(1f))))),
                                                        set(rough, f(1f / 3f))),
                                                List.of(
                                                        set(tileUv, v2(
                                                                div(add(cast(FLOAT, sub(px, add(halfW, qW))), f(0.5f)), max(cast(FLOAT, qW), f(1f))),
                                                                div(add(cast(FLOAT, py), f(0.5f)), max(cast(FLOAT, halfH), f(1f))))),
                                                        set(rough, f(2f / 3f))))),
                                        List.of(new Stmt.If(lt(px, add(halfW, qW)),
                                                List.of(
                                                        set(tileUv, v2(
                                                                div(add(cast(FLOAT, sub(px, halfW)), f(0.5f)), max(cast(FLOAT, qW), f(1f))),
                                                                div(add(cast(FLOAT, sub(py, halfH)), f(0.5f)), max(cast(FLOAT, halfH), f(1f))))),
                                                        set(rough, f(1f))),
                                                List.of(
                                                        set(tileUv, v2(
                                                                div(add(cast(FLOAT, sub(px, add(halfW, qW))), f(0.5f)), max(cast(FLOAT, qW), f(1f))),
                                                                div(add(cast(FLOAT, sub(py, halfH)), f(0.5f)), max(cast(FLOAT, halfH), f(1f))))),
                                                        set(rough, f(1f)))))))),
                        new Stmt.VarDecl("dir", VEC3, new Expr.Call("octDecode", VEC3, List.of(tileUv))),
                        new Stmt.VarDecl("mode", INT, cast(INT, z(atlas))),
                        new Stmt.VarDecl("rad", VEC3, new Expr.Call("evalEnvRadiance", VEC3, List.of(dir, rough, mode))),
                        new Stmt.StorageTextureStore(IBL_OUT_TEX, xy(gid), v4(x(rad), y(rad), z(rad), f(1f)))));
        return new ShaderFunction(Oruto3DShaders.CS_IBL_PREFILTER, COMPUTE, List.of(), null,
                List.of(CS_GID), List.of(), body, new WorkgroupSize(8, 8, 1));
    }

    /// Builds and validates the Slice 218 PBR & shadow-depth graphics shader module.
    static ShaderModule buildPBRModule() {
        return ShaderModule.builder("Oruto3DPBR")
                .uniform(SCENE_UNIFORMS)
                .uniform(DRAW_UNIFORMS)
                .texture(IBL_ATLAS_TEX)
                .texture(SHADOW_DEPTH_TEX)
                .texture(ALBEDO_TEX)
                .texture(METAL_ROUGH_TEX)
                .texture(NORMAL_TEX)
                .texture(OCCLUSION_TEX)
                .texture(EMISSIVE_TEX)
                .sampler(IBL_SAMPLER)
                .sampler(SHADOW_SAMPLER)
                .sampler(PBR_SAMPLER)
                .function(safeNormHelper())
                .function(octEncodeHelper())
                .function(sampleIBLTileHelper())
                .function(envBRDFApproxHelper())
                .function(fresnelSchlickHelper())
                .function(sampleShadowPCFHelper())
                .function(toneMapNeutralHelper())
                .function(vsPBR())
                .function(vsPBRInstanced())
                .function(vsShadowDepth())
                .function(vsShadowDepthInstanced())
                .function(fsPBR())
                .function(fsNormals())
                .build();
    }

    /// Builds and validates the Slice 218 octahedral IBL prefilter compute shader module.
    static ShaderModule buildIBLComputeModule() {
        return ShaderModule.builder("Oruto3DIBL")
                .uniform(IBL_UNIFORMS)
                .storageTexture(IBL_OUT_TEX)
                .function(safeNormHelper())
                .function(octDecodeHelper())
                .function(evalEnvRadianceHelper())
                .function(csIBLPrefilter())
                .build();
    }
}
