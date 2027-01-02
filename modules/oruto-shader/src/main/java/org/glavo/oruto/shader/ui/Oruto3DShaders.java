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

    /// Entry-point name for the metallic-roughness PBR vertex shader (80-byte vertex layout).
    public static final String VS_PBR = "vs_mesh3d_pbr";
    /// Entry-point name for the metallic-roughness PBR fragment shader.
    public static final String FS_PBR = "fs_mesh3d_pbr";
    /// Entry-point name for the world-normal inspection fragment shader (pairs with {@link #VS_PBR} and {@link #VS_PBR_INSTANCED}).
    public static final String FS_NORMALS = "fs_mesh3d_normals";
    /// Entry-point name for the infinite ground-plane grid vertex shader.
    public static final String VS_INFINITE_GRID = "vs_mesh3d_infinite_grid";
    /// Entry-point name for the anti-aliased infinite ground-plane grid fragment shader.
    public static final String FS_INFINITE_GRID = "fs_mesh3d_infinite_grid";
    /// Entry-point name for the instanced metallic-roughness PBR vertex shader (pairs with {@link #FS_PBR}).
    public static final String VS_PBR_INSTANCED = "vs_mesh3d_pbr_instanced";
    /// Entry-point name for the depth-only shadow-map vertex shader.
    public static final String VS_SHADOW_DEPTH = "vs_mesh3d_shadow_depth";
    /// Entry-point name for the instanced depth-only shadow-map vertex shader.
    public static final String VS_SHADOW_DEPTH_INSTANCED = "vs_mesh3d_shadow_depth_instanced";
    /// Entry-point name for the octahedral IBL prefilter compute shader.
    public static final String CS_IBL_PREFILTER = "cs_mesh3d_ibl_prefilter";

    /// Total byte size of {@code PBRSceneUniforms} (set 0, binding 0, {@code b0}: 30 x vec4 std140).
    public static final int PBR_SCENE_UNIFORM_SIZE_BYTES = 480;
    /// Byte offset of {@code vp0..vp3} (view-projection matrix, or light VP in shadow pass).
    public static final int PBR_SCENE_OFFSET_VP = 0;
    /// Byte offset of {@code shadowMat0..shadowMat3} (world to shadow light clip matrix).
    public static final int PBR_SCENE_OFFSET_SHADOW_MAT = 64;
    /// Byte offset of {@code cameraPosAndLightCount} ({@code .xyz} camera position, {@code .w} light count 0..4).
    public static final int PBR_SCENE_OFFSET_CAMERA_POS = 128;
    /// Byte offset of {@code hemiSky} ({@code .rgb} linear sky color, {@code .w} hemisphere intensity).
    public static final int PBR_SCENE_OFFSET_HEMI_SKY = 144;
    /// Byte offset of {@code hemiGround} ({@code .rgb} linear ground color, {@code .w} IBL intensity).
    public static final int PBR_SCENE_OFFSET_HEMI_GROUND = 160;
    /// Byte offset of {@code shadowParams} ({@code .x} enabled, {@code .y} depth bias, {@code .z} normal offset, {@code .w} texel size).
    public static final int PBR_SCENE_OFFSET_SHADOW_PARAMS = 176;
    /// Byte offset of {@code fogColor} ({@code .rgb} linear fog color, {@code .w} fog mode).
    public static final int PBR_SCENE_OFFSET_FOG_COLOR = 192;
    /// Byte offset of {@code fogAndToneParams} ({@code .x} fogNear, {@code .y} fogFar, {@code .z} fogDensity, {@code .w} tone mapping mode).
    public static final int PBR_SCENE_OFFSET_FOG_TONE_PARAMS = 208;
    /// Byte offset of the 4-light block ({@code light0PosType..light3ConeShadow}).
    public static final int PBR_SCENE_OFFSET_LIGHTS = 224;
    /// Byte stride of each punctual light entry ({@code posType}, {@code dirRange}, {@code colorInt}, {@code coneShadow}).
    ///
    /// Convention: {@code dirRange.xyz} is the normalized ray travel direction pointing FROM the light
    /// toward the scene for both directional and spot lights (so {@code L = -dirRange.xyz} for directional
    /// lights, and spot cone alignment is {@code dot(-L, dirRange.xyz)}).
    public static final int PBR_LIGHT_STRIDE_BYTES = 64;
    /// Maximum number of punctual lights evaluated per PBR pass.
    public static final int PBR_MAX_LIGHTS = 4;

    /// Total byte size of {@code PBRDrawUniforms} (set 1, binding 0, {@code b1}: 12 x vec4 std140).
    public static final int PBR_DRAW_UNIFORM_SIZE_BYTES = 192;
    /// Byte offset of {@code model0..model3} (world model matrix; identity when instanced).
    public static final int PBR_DRAW_OFFSET_MODEL = 0;
    /// Byte offset of {@code normalMat0..normalMat2} (inverse-transpose upper 3x3 rows).
    public static final int PBR_DRAW_OFFSET_NORMAL_MAT = 64;
    /// Byte offset of {@code baseColor} (linear RGBA factor).
    public static final int PBR_DRAW_OFFSET_BASE_COLOR = 112;
    /// Byte offset of {@code pbrParams} ({@code .x} metallic, {@code .y} roughness, {@code .z} normalScale, {@code .w} occlusionStrength).
    public static final int PBR_DRAW_OFFSET_PBR_PARAMS = 128;
    /// Byte offset of {@code emissiveAndIor} ({@code .rgb} emissive * intensity, {@code .w} dielectric F0).
    public static final int PBR_DRAW_OFFSET_EMISSIVE_IOR = 144;
    /// Byte offset of {@code uvTransform0} ({@code .x} offsetX, {@code .y} offsetY, {@code .z} scaleX, {@code .w} scaleY).
    public static final int PBR_DRAW_OFFSET_UV_TRANSFORM0 = 160;
    /// Byte offset of {@code uvTransform1} ({@code .x} cosRot, {@code .y} sinRot, {@code .z} alphaCutoff, {@code .w} flags bitmask).
    public static final int PBR_DRAW_OFFSET_UV_TRANSFORM1 = 176;

    /// {@code uvTransform1.w} bit 0: material provides a tangent-space normal map.
    public static final int PBR_FLAG_HAS_NORMAL_MAP = 1;
    /// {@code uvTransform1.w} bit 1: bypass PBR lighting while retaining fog and tone mapping.
    public static final int PBR_FLAG_UNLIT = 2;
    /// {@code uvTransform1.w} bit 2: flip back-facing geometric normals toward the viewer.
    public static final int PBR_FLAG_DOUBLE_SIDED = 4;

    /// Punctual light slot disabled.
    public static final int LIGHT_TYPE_OFF = 0;
    /// Directional light using {@code -dirRange.xyz} as the surface-to-light vector.
    public static final int LIGHT_TYPE_DIRECTIONAL = 1;
    /// Point light with windowed inverse-square attenuation.
    public static final int LIGHT_TYPE_POINT = 2;
    /// Spot light with windowed inverse-square attenuation and smooth cone falloff.
    public static final int LIGHT_TYPE_SPOT = 3;

    /// Disable atmospheric fog.
    public static final int FOG_MODE_NONE = 0;
    /// Linear fog ramp between {@code fogNear} and {@code fogFar}.
    public static final int FOG_MODE_LINEAR = 1;
    /// Exponential fog using {@code 1 - exp(-fogDensity * dist)}.
    public static final int FOG_MODE_EXPONENTIAL = 2;

    /// Disable tone mapping (pass through linear HDR).
    public static final int TONE_MAPPING_NONE = 0;
    /// ACES Filmic (Narkowicz approximation) tone mapping.
    public static final int TONE_MAPPING_ACES_FILMIC = 1;
    /// Khronos PBR Neutral tone mapping preserving UI and brand color accuracy.
    public static final int TONE_MAPPING_NEUTRAL_KHR = 2;

    /// Total byte size of {@code IBLPrefilterUniforms} (set 0, binding 0, {@code b0}: 6 x vec4 std140).
    public static final int IBL_PREFILTER_UNIFORM_SIZE_BYTES = 96;
    /// Default width of the compact octahedral IBL atlas in texels.
    ///
    /// Tile packing (normalized UV rects {@code [u0, v0, u1, v1]}):
    /// - Specular mip 0 ({@code r = 0.0}): {@code [0.00, 0.00, 0.50, 1.00]} ({@code 128 x 128})
    /// - Specular mip 1 ({@code r = 1/3}): {@code [0.50, 0.00, 0.75, 0.50]} ({@code 64 x 64})
    /// - Specular mip 2 ({@code r = 2/3}): {@code [0.75, 0.00, 1.00, 0.50]} ({@code 64 x 64})
    /// - Specular mip 3 ({@code r = 1.0}): {@code [0.50, 0.50, 0.75, 1.00]} ({@code 64 x 64})
    /// - Diffuse irradiance:              {@code [0.75, 0.50, 1.00, 1.00]} ({@code 64 x 64})
    public static final int IBL_ATLAS_WIDTH = 256;
    /// Default height of the compact octahedral IBL atlas in texels.
    public static final int IBL_ATLAS_HEIGHT = 128;
    /// Procedural softbox studio environment mode (three.js {@code RoomEnvironment}-style).
    public static final int IBL_MODE_STUDIO = 0;
    /// Clean soft neutral dome environment mode for CAD and product inspection.
    public static final int IBL_MODE_NEUTRAL = 1;

    /// Total byte size of {@code InfiniteGridUniforms} (set 0, binding 0, {@code b0}: 10 x vec4 std140).
    public static final int INFINITE_GRID_UNIFORM_SIZE_BYTES = 160;
    /// Byte offset of {@code vp0..vp3} (camera view-projection matrix rows).
    public static final int INFINITE_GRID_OFFSET_VP = 0;
    /// Byte offset of {@code cameraAndPlane} ({@code .xyz} camera world position, {@code .w} ground plane Y).
    public static final int INFINITE_GRID_OFFSET_CAMERA_AND_PLANE = 64;
    /// Byte offset of {@code gridParams} ({@code .x} minorStep, {@code .y} majorStep, {@code .z} fadeRadius, {@code .w} lineWidthScale).
    public static final int INFINITE_GRID_OFFSET_GRID_PARAMS = 80;
    /// Byte offset of {@code minorColor} (linear RGBA).
    public static final int INFINITE_GRID_OFFSET_MINOR_COLOR = 96;
    /// Byte offset of {@code majorColor} (linear RGBA).
    public static final int INFINITE_GRID_OFFSET_MAJOR_COLOR = 112;
    /// Byte offset of {@code axisXColor} (linear RGBA, X-axis line along {@code z = 0}).
    public static final int INFINITE_GRID_OFFSET_AXIS_X_COLOR = 128;
    /// Byte offset of {@code axisZColor} (linear RGBA, Z-axis line along {@code x = 0}).
    public static final int INFINITE_GRID_OFFSET_AXIS_Z_COLOR = 144;

    /// Static shader library.
    private Oruto3DShaders() {}

    /// Canonical, validated 3D shader module.
    public static ShaderModule module() { return Source.MODULE; }

    /// All targets compiled once on demand.
    public static ShaderBundle compileBundle() { return Compiled.BUNDLE; }

    /// Canonical, validated Slice 218 PBR & shadow-depth graphics shader module.
    public static ShaderModule pbrModule() { return PBRSource.MODULE; }

    /// Compiled Slice 218 PBR & shadow-depth bundle across all 7 graphics targets.
    public static ShaderBundle compilePBRBundle() { return PBRCompiled.BUNDLE; }

    /// Canonical, validated Slice 218 octahedral IBL prefilter compute shader module.
    public static ShaderModule iblComputeModule() { return IBLSource.MODULE; }

    /// Compiled Slice 218 octahedral IBL prefilter bundle across all 6 compute targets.
    public static ShaderBundle compileIBLComputeBundle() { return IBLCompiled.BUNDLE; }

    /// Canonical, validated Slice 219 infinite ground-plane grid shader module.
    public static ShaderModule infiniteGridModule() { return InfiniteGridSource.MODULE; }

    /// Compiled Slice 219 infinite ground-plane grid bundle across all 7 graphics targets.
    public static ShaderBundle compileInfiniteGridBundle() { return InfiniteGridCompiled.BUNDLE; }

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

    /// Lazy IR construction for the PBR & shadow-depth graphics module.
    @NotNullByDefault
    private static final class PBRSource {
        /// Validated PBR & shadow-depth shader library.
        static final ShaderModule MODULE = Oruto3DPBRShaders.buildPBRModule();
    }

    /// Lazy thread-safe compilation for the PBR & shadow-depth bundle across all 7 graphics targets.
    @NotNullByDefault
    private static final class PBRCompiled {
        /// Compiled PBR & shadow-depth bundle.
        static final ShaderBundle BUNDLE = ShaderBundle.compile("Oruto3DPBR", PBRSource.MODULE);
    }

    /// Lazy IR construction for the octahedral IBL prefilter compute module.
    @NotNullByDefault
    private static final class IBLSource {
        /// Validated IBL prefilter compute shader library.
        static final ShaderModule MODULE = Oruto3DPBRShaders.buildIBLComputeModule();
    }

    /// Lazy thread-safe compilation for the octahedral IBL prefilter bundle across all 6 compute targets.
    @NotNullByDefault
    private static final class IBLCompiled {
        /// Compiled IBL prefilter compute bundle.
        static final ShaderBundle BUNDLE = ShaderBundle.compile("Oruto3DIBL", IBLSource.MODULE);
    }

    /// Lazy IR construction for the infinite ground-plane grid module.
    @NotNullByDefault
    private static final class InfiniteGridSource {
        /// Validated infinite ground-plane grid shader library.
        static final ShaderModule MODULE = buildInfiniteGridModule();
    }

    /// Lazy thread-safe compilation for the infinite ground-plane grid bundle across all 7 graphics targets.
    @NotNullByDefault
    private static final class InfiniteGridCompiled {
        /// Compiled infinite ground-plane grid bundle.
        static final ShaderBundle BUNDLE = ShaderBundle.compile("Oruto3DInfiniteGrid", InfiniteGridSource.MODULE);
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

    // --- Infinite ground-plane grid uniforms: 10 x vec4 = 160 bytes std140 ---
    private static final UniformField G_VP0 = new UniformField("vp0", VEC4);
    private static final UniformField G_VP1 = new UniformField("vp1", VEC4);
    private static final UniformField G_VP2 = new UniformField("vp2", VEC4);
    private static final UniformField G_VP3 = new UniformField("vp3", VEC4);
    private static final UniformField G_CAM_PLANE = new UniformField("cameraAndPlane", VEC4);
    private static final UniformField G_PARAMS = new UniformField("gridParams", VEC4);
    private static final UniformField G_MINOR_COLOR = new UniformField("minorColor", VEC4);
    private static final UniformField G_MAJOR_COLOR = new UniformField("majorColor", VEC4);
    private static final UniformField G_AXIS_X_COLOR = new UniformField("axisXColor", VEC4);
    private static final UniformField G_AXIS_Z_COLOR = new UniformField("axisZColor", VEC4);

    /// Shared 160-byte std140 uniform block for {@code InfiniteGrid3D} at set 0, binding 0, HLSL register {@code b0}.
    private static final UniformBlock GRID_UNIFORMS = new UniformBlock("InfiniteGridUniforms", 0, 0, 0, List.of(
            G_VP0, G_VP1, G_VP2, G_VP3,
            G_CAM_PLANE, G_PARAMS,
            G_MINOR_COLOR, G_MAJOR_COLOR, G_AXIS_X_COLOR, G_AXIS_Z_COLOR));

    /// World position varying passed from {@link #VS_INFINITE_GRID} to {@link #FS_INFINITE_GRID}.
    private static final StageOutput GRID_OUT_WORLD_POS = new StageOutput("worldPos", VEC4, null, 0, "TEXCOORD", 0, false, false);
    /// World position varying received by {@link #FS_INFINITE_GRID}.
    private static final StageInput GRID_IN_WORLD_POS = new StageInput("worldPos", VEC4, null, 0, "TEXCOORD", 0, false, false);

    /// Uniform field reference shorthand for {@link #GRID_UNIFORMS}.
    private static Expr gf(UniformField field) {
        return new Expr.UniformFieldRef(GRID_UNIFORMS, field);
    }

    /// Builds {@value #VS_INFINITE_GRID} expanding a unit quad in {@code (-1,0,-1)..(+1,0,+1)} to {@code fadeRadius}.
    private static ShaderFunction vsInfiniteGrid() {
        var pos = new Expr.StageInputRef(IN_POS);
        var camPlane = gf(G_CAM_PLANE);
        var params = gf(G_PARAMS);
        var radius = new Expr.VarRef("radius", FLOAT);
        var wp = new Expr.VarRef("wp", VEC4);
        var body = List.<Stmt>of(
                new Stmt.VarDecl("radius", FLOAT, max(z(params), f(1e-3f))),
                new Stmt.VarDecl("wp", VEC4, v4(
                        add(x(camPlane), mul(x(pos), radius)),
                        w(camPlane),
                        add(z(camPlane), mul(z(pos), radius)),
                        f(1f))),
                new Stmt.StageOutputWrite(OUT_CLIP, mulRows4(gf(G_VP0), gf(G_VP1), gf(G_VP2), gf(G_VP3), wp)),
                new Stmt.StageOutputWrite(GRID_OUT_WORLD_POS, wp));
        return new ShaderFunction(VS_INFINITE_GRID, VERTEX, List.of(), null,
                List.of(IN_POS),
                List.of(OUT_CLIP, GRID_OUT_WORLD_POS),
                body);
    }

    /// Computes anti-aliased grid line coverage using screen-space derivatives ({@code fwidth}).
    private static List<Stmt> gridLineCoverage(String prefix, Expr xz, Expr step, Expr lineWidth) {
        var coord = new Expr.VarRef(prefix + "Coord", VEC2);
        var rawDeriv = new Expr.VarRef(prefix + "RawDeriv", VEC2);
        var deriv = new Expr.VarRef(prefix + "Deriv", VEC2);
        var dist = new Expr.VarRef(prefix + "Dist", VEC2);
        var maxDeriv = new Expr.VarRef(prefix + "MaxDeriv", FLOAT);
        var moireFade = new Expr.VarRef(prefix + "MoireFade", FLOAT);
        var line = new Expr.VarRef(prefix + "Line", FLOAT);
        return List.of(
                new Stmt.VarDecl(coord.name(), VEC2, div(xz, step)),
                new Stmt.VarDecl(rawDeriv.name(), VEC2, fwidth(coord)),
                new Stmt.VarDecl(deriv.name(), VEC2, max(rawDeriv, v2(f(1e-5f), f(1e-5f)))),
                new Stmt.VarDecl(dist.name(), VEC2,
                        div(abs(sub(fract(sub(coord, f(0.5f))), f(0.5f))), mul(deriv, lineWidth))),
                // Gently fade lines once cell frequency exceeds ~0.5 cells/pixel to avoid horizon moire wash.
                new Stmt.VarDecl(maxDeriv.name(), FLOAT, max(x(rawDeriv), y(rawDeriv))),
                new Stmt.VarDecl(moireFade.name(), FLOAT, saturate(sub(f(1.5f), maxDeriv))),
                new Stmt.VarDecl(line.name(), FLOAT,
                        mul(sub(f(1f), min(min(x(dist), y(dist)), f(1f))), moireFade)));
    }

    /// Builds {@value #FS_INFINITE_GRID} emitting premultiplied linear RGBA with hardware depth intersection.
    private static ShaderFunction fsInfiniteGrid() {
        var inWp = new Expr.StageInputRef(GRID_IN_WORLD_POS);
        var camPlane = gf(G_CAM_PLANE);
        var params = gf(G_PARAMS);
        var minorCol = gf(G_MINOR_COLOR);
        var majorCol = gf(G_MAJOR_COLOR);
        var axisXCol = gf(G_AXIS_X_COLOR);
        var axisZCol = gf(G_AXIS_Z_COLOR);

        var xz = new Expr.VarRef("xz", VEC2);
        var minorStep = new Expr.VarRef("minorStep", FLOAT);
        var majorStep = new Expr.VarRef("majorStep", FLOAT);
        var fadeRadius = new Expr.VarRef("fadeRadius", FLOAT);
        var lineWidth = new Expr.VarRef("lineWidth", FLOAT);
        var minorLine = new Expr.VarRef("minorLine", FLOAT);
        var majorLine = new Expr.VarRef("majorLine", FLOAT);
        var axisXw = new Expr.VarRef("axisXw", FLOAT);
        var axisZw = new Expr.VarRef("axisZw", FLOAT);
        var axisXLine = new Expr.VarRef("axisXLine", FLOAT);
        var axisZLine = new Expr.VarRef("axisZLine", FLOAT);
        var minorA = new Expr.VarRef("minorA", FLOAT);
        var majorA = new Expr.VarRef("majorA", FLOAT);
        var axisZA = new Expr.VarRef("axisZA", FLOAT);
        var axisXA = new Expr.VarRef("axisXA", FLOAT);
        var outRgb = new Expr.VarRef("outRgb", VEC3);
        var outA = new Expr.VarRef("outA", FLOAT);
        var distXZ = new Expr.VarRef("distXZ", FLOAT);
        var fadeT = new Expr.VarRef("fadeT", FLOAT);
        var fade = new Expr.VarRef("fade", FLOAT);

        var body = new ArrayList<Stmt>();
        body.add(new Stmt.VarDecl("xz", VEC2, v2(x(inWp), z(inWp))));
        body.add(new Stmt.VarDecl("minorStep", FLOAT, max(x(params), f(1e-4f))));
        body.add(new Stmt.VarDecl("majorStep", FLOAT, max(y(params), f(1e-4f))));
        body.add(new Stmt.VarDecl("fadeRadius", FLOAT, max(z(params), f(1e-3f))));
        body.add(new Stmt.VarDecl("lineWidth", FLOAT, max(w(params), f(0.25f))));

        body.addAll(gridLineCoverage("minor", xz, minorStep, lineWidth));
        body.addAll(gridLineCoverage("major", xz, majorStep, lineWidth));

        // Anti-aliased X-axis (z = 0) and Z-axis (x = 0) highlights.
        body.add(new Stmt.VarDecl("axisXw", FLOAT, mul(max(fwidth(z(inWp)), f(1e-5f)), mul(lineWidth, f(1.5f)))));
        body.add(new Stmt.VarDecl("axisXLine", FLOAT, sub(f(1f), min(div(abs(z(inWp)), axisXw), f(1f)))));
        body.add(new Stmt.VarDecl("axisZw", FLOAT, mul(max(fwidth(x(inWp)), f(1e-5f)), mul(lineWidth, f(1.5f)))));
        body.add(new Stmt.VarDecl("axisZLine", FLOAT, sub(f(1f), min(div(abs(x(inWp)), axisZw), f(1f)))));

        // Premultiplied Porter-Duff SRC_OVER layering: minor -> major -> Z-axis -> X-axis.
        body.add(new Stmt.VarDecl("minorA", FLOAT, mul(a(minorCol), minorLine)));
        body.add(new Stmt.VarDecl("majorA", FLOAT, mul(a(majorCol), majorLine)));
        body.add(new Stmt.VarDecl("axisZA", FLOAT, mul(a(axisZCol), axisZLine)));
        body.add(new Stmt.VarDecl("axisXA", FLOAT, mul(a(axisXCol), axisXLine)));

        body.add(new Stmt.VarDecl("outRgb", VEC3, mul(rgb(minorCol), minorA)));
        body.add(new Stmt.VarDecl("outA", FLOAT, minorA));

        body.add(set(outRgb, add(mul(rgb(majorCol), majorA), mul(outRgb, sub(f(1f), majorA)))));
        body.add(set(outA, add(majorA, mul(outA, sub(f(1f), majorA)))));

        body.add(set(outRgb, add(mul(rgb(axisZCol), axisZA), mul(outRgb, sub(f(1f), axisZA)))));
        body.add(set(outA, add(axisZA, mul(outA, sub(f(1f), axisZA)))));

        body.add(set(outRgb, add(mul(rgb(axisXCol), axisXA), mul(outRgb, sub(f(1f), axisXA)))));
        body.add(set(outA, add(axisXA, mul(outA, sub(f(1f), axisXA)))));

        // Smooth radial fade around (cameraX, cameraZ) using cubic Hermite smoothstep.
        body.add(new Stmt.VarDecl("distXZ", FLOAT, length(sub(xz, v2(x(camPlane), z(camPlane))))));
        body.add(new Stmt.VarDecl("fadeT", FLOAT,
                saturate(div(sub(distXZ, mul(fadeRadius, f(0.2f))), mul(fadeRadius, f(0.8f))))));
        body.add(new Stmt.VarDecl("fade", FLOAT,
                sub(f(1f), mul(mul(fadeT, fadeT), sub(f(3f), mul(f(2f), fadeT))))));

        body.add(set(outRgb, mul(outRgb, fade)));
        body.add(set(outA, mul(outA, fade)));
        body.add(when(lt(outA, f(0.002f)), new Stmt.Discard()));
        body.add(new Stmt.StageOutputWrite(OUT_FRAG, v4(x(outRgb), y(outRgb), z(outRgb), outA)));

        return new ShaderFunction(FS_INFINITE_GRID, FRAGMENT, List.of(), null,
                List.of(IN_FRAG_POS, GRID_IN_WORLD_POS),
                List.of(OUT_FRAG),
                body);
    }

    /// Assembles and validates the Slice 219 infinite ground-plane grid shader module.
    private static ShaderModule buildInfiniteGridModule() {
        return ShaderModule.builder("Oruto3DInfiniteGrid")
                .uniform(GRID_UNIFORMS)
                .function(vsInfiniteGrid())
                .function(fsInfiniteGrid())
                .build();
    }
}
