package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable surface shading and pipeline state parameters for a {@link Node3D} or {@link MeshNode3D}.
///
/// Carries both legacy Blinn-Phong parameters and glTF 2.0 metallic-roughness PBR metadata.
@NotNullByDefault
public final class Material3D {
    /// glTF 2.0 alpha rendering mode controlling opacity, cutout discard, or blending.
    @NotNullByDefault
    public enum AlphaMode {
        /// Fully opaque rendering ignoring texture alpha.
        OPAQUE,
        /// Binary alpha-test discard using {@link Material3D#alphaCutoff()}.
        MASK,
        /// Back-to-front translucent alpha blending.
        BLEND
    }

    /// Default lit opaque white matte-gloss material.
    public static final Material3D DEFAULT_LIT = builder().build();
    /// Default unlit opaque material for wireframe lines and flat indicators.
    public static final Material3D DEFAULT_UNLIT = builder().lit(false).cullMode(GPUCullMode.NONE).build();

    /// Whether hemisphere/Lambert/Blinn-Phong lighting is applied.
    private final boolean lit;
    /// Whether metallic-roughness PBR shading is enabled (false selects legacy Blinn-Phong).
    private final boolean pbr;
    /// Base tint color multiplying vertex colors and optional albedo texture.
    private final Color baseColor;
    /// Specular highlight intensity.
    private final float specularStrength;
    /// Blinn-Phong specular exponent.
    private final float shininess;
    /// Optional RGBA8 albedo texture (sRGB).
    private final @Nullable Texture3D albedoTexture;
    /// Face culling mode (counter-clockwise front face).
    private final GPUCullMode cullMode;
    /// Whether this material renders in the back-to-front translucent pass.
    private final boolean transparent;
    /// Alpha discard threshold in {@code [0, 1]} ({@code 0} disables discard).
    private final float alphaCutoff;
    /// Resolved glTF 2.0 alpha mode.
    private final AlphaMode alphaMode;
    /// Hardware/software depth testing and write state.
    private final GPUDepthState depthState;
    /// PBR metalness factor in {@code [0, 1]}.
    private final float metallic;
    /// PBR perceptual roughness factor in {@code [0.04, 1]}.
    private final float roughness;
    /// Emissive tint color (linear or sRGB color value; default transparent black).
    private final Color emissiveColor;
    /// Emissive intensity multiplier ({@code >= 0}).
    private final float emissiveIntensity;
    /// Tangent-space normal map scale multiplier.
    private final float normalScale;
    /// Ambient occlusion strength in {@code [0, 1]}.
    private final float occlusionStrength;
    /// Dielectric index of refraction ({@code >= 1}).
    private final float ior;
    /// Optional linear metallic-roughness map (glTF: G = roughness, B = metallic).
    private final @Nullable Texture3D metallicRoughnessTexture;
    /// Optional linear tangent-space normal map.
    private final @Nullable Texture3D normalTexture;
    /// Optional linear ambient occlusion map (R channel).
    private final @Nullable Texture3D occlusionTexture;
    /// Optional sRGB emissive texture.
    private final @Nullable Texture3D emissiveTexture;
    /// {@code KHR_texture_transform} UV U-axis translation offset.
    private final float uvOffsetX;
    /// {@code KHR_texture_transform} UV V-axis translation offset.
    private final float uvOffsetY;
    /// {@code KHR_texture_transform} UV U-axis scale factor.
    private final float uvScaleX;
    /// {@code KHR_texture_transform} UV V-axis scale factor.
    private final float uvScaleY;
    /// {@code KHR_texture_transform} UV rotation in radians.
    private final float uvRotation;

    /// Constructs an immutable material from builder fields.
    private Material3D(Builder b) {
        this.lit = b.lit;
        this.pbr = b.pbr;
        this.baseColor = b.baseColor;
        this.specularStrength = b.specularStrength;
        this.shininess = b.shininess;
        this.albedoTexture = b.albedoTexture;
        this.cullMode = b.cullMode;
        this.transparent = b.transparent;
        this.alphaCutoff = b.alphaCutoff;
        this.alphaMode = b.alphaMode != null
                ? b.alphaMode
                : (b.transparent ? AlphaMode.BLEND : (b.alphaCutoff > 0f ? AlphaMode.MASK : AlphaMode.OPAQUE));
        this.depthState = b.depthState != null
                ? b.depthState
                : (b.transparent ? GPUDepthState.READ_ONLY_LESS_EQUAL : GPUDepthState.READ_WRITE_LESS);
        this.metallic = b.metallic;
        this.roughness = b.roughness;
        this.emissiveColor = b.emissiveColor;
        this.emissiveIntensity = b.emissiveIntensity;
        this.normalScale = b.normalScale;
        this.occlusionStrength = b.occlusionStrength;
        this.ior = b.ior;
        this.metallicRoughnessTexture = b.metallicRoughnessTexture;
        this.normalTexture = b.normalTexture;
        this.occlusionTexture = b.occlusionTexture;
        this.emissiveTexture = b.emissiveTexture;
        this.uvOffsetX = b.uvOffsetX;
        this.uvOffsetY = b.uvOffsetY;
        this.uvScaleX = b.uvScaleX;
        this.uvScaleY = b.uvScaleY;
        this.uvRotation = b.uvRotation;
    }

    /// Creates a new material builder initialized to lit opaque white defaults.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns a copy builder seeded with this material's values.
    public Builder toBuilder() {
        return new Builder()
                .lit(lit)
                .pbr(pbr)
                .baseColor(baseColor)
                .specularStrength(specularStrength)
                .shininess(shininess)
                .albedoTexture(albedoTexture)
                .cullMode(cullMode)
                .transparent(transparent)
                .alphaCutoff(alphaCutoff)
                .alphaModeExplicit(alphaMode)
                .depthState(depthState)
                .metallic(metallic)
                .roughness(roughness)
                .emissiveColor(emissiveColor)
                .emissiveIntensity(emissiveIntensity)
                .normalScale(normalScale)
                .occlusionStrength(occlusionStrength)
                .ior(ior)
                .metallicRoughnessTexture(metallicRoughnessTexture)
                .normalTexture(normalTexture)
                .occlusionTexture(occlusionTexture)
                .emissiveTexture(emissiveTexture)
                .uvOffset(uvOffsetX, uvOffsetY)
                .uvScale(uvScaleX, uvScaleY)
                .uvRotation(uvRotation);
    }

    /// Pipeline kind mapped from {@link #lit()}.
    public GPU3DPipelineKind pipelineKind() {
        return lit ? GPU3DPipelineKind.MESH_LIT : GPU3DPipelineKind.MESH_UNLIT;
    }

    /// Whether lighting is enabled.
    public boolean lit() { return lit; }

    /// Whether metallic-roughness physically-based shading is used instead of legacy Blinn-Phong.
    public boolean pbr() { return pbr; }

    /// Normal-incidence dielectric Fresnel reflectance {@code ((ior - 1) / (ior + 1))^2}.
    public float dielectricF0() {
        float t = (ior - 1f) / (ior + 1f);
        return t * t;
    }

    /// Base tint color (multiplied with vertex color).
    public Color baseColor() { return baseColor; }

    /// Specular highlight strength.
    public float specularStrength() { return specularStrength; }

    /// Blinn-Phong shininess exponent.
    public float shininess() { return shininess; }

    /// Optional sRGB albedo texture.
    public @Nullable Texture3D albedoTexture() { return albedoTexture; }

    /// Triangle culling mode.
    public GPUCullMode cullMode() { return cullMode; }

    /// Whether this material disables backface culling ({@code cullMode() == GPUCullMode.NONE}).
    public boolean doubleSided() { return cullMode == GPUCullMode.NONE; }

    /// Whether rendered with premultiplied alpha blending back-to-front.
    public boolean transparent() { return transparent; }

    /// Alpha discard threshold ({@code 0} disables discard).
    public float alphaCutoff() { return alphaCutoff; }

    /// Resolved glTF 2.0 alpha rendering mode.
    public AlphaMode alphaMode() { return alphaMode; }

    /// Depth test and write configuration.
    public GPUDepthState depthState() { return depthState; }

    /// PBR metallic factor in {@code [0, 1]}.
    public float metallic() { return metallic; }

    /// PBR perceptual roughness factor in {@code [0.04, 1]}.
    public float roughness() { return roughness; }

    /// Emissive tint color (default {@link Color#TRANSPARENT}).
    public Color emissiveColor() { return emissiveColor; }

    /// Non-negative emissive intensity multiplier.
    public float emissiveIntensity() { return emissiveIntensity; }

    /// Tangent-space normal map scale multiplier.
    public float normalScale() { return normalScale; }

    /// Ambient occlusion strength in {@code [0, 1]}.
    public float occlusionStrength() { return occlusionStrength; }

    /// Dielectric index of refraction ({@code >= 1}).
    public float ior() { return ior; }

    /// Optional linear metallic-roughness texture (glTF G = roughness, B = metallic).
    public @Nullable Texture3D metallicRoughnessTexture() { return metallicRoughnessTexture; }

    /// Optional linear tangent-space normal map texture.
    public @Nullable Texture3D normalTexture() { return normalTexture; }

    /// Optional linear ambient occlusion texture (R channel).
    public @Nullable Texture3D occlusionTexture() { return occlusionTexture; }

    /// Optional sRGB emissive texture.
    public @Nullable Texture3D emissiveTexture() { return emissiveTexture; }

    /// {@code KHR_texture_transform} UV U-axis offset.
    public float uvOffsetX() { return uvOffsetX; }

    /// {@code KHR_texture_transform} UV V-axis offset.
    public float uvOffsetY() { return uvOffsetY; }

    /// {@code KHR_texture_transform} UV U-axis scale.
    public float uvScaleX() { return uvScaleX; }

    /// {@code KHR_texture_transform} UV V-axis scale.
    public float uvScaleY() { return uvScaleY; }

    /// {@code KHR_texture_transform} UV rotation in radians.
    public float uvRotation() { return uvRotation; }

    /// Fluent builder for {@link Material3D}.
    @NotNullByDefault
    public static final class Builder {
        /// Lighting toggle.
        private boolean lit = true;
        /// Metallic-roughness PBR toggle (defaults to false for legacy Blinn-Phong compatibility).
        private boolean pbr;
        /// Base tint color.
        private Color baseColor = Color.WHITE;
        /// Specular strength.
        private float specularStrength = 0.35f;
        /// Specular exponent.
        private float shininess = 32f;
        /// Optional albedo texture.
        private @Nullable Texture3D albedoTexture;
        /// Face culling mode.
        private GPUCullMode cullMode = GPUCullMode.BACK;
        /// Translucent pass toggle.
        private boolean transparent;
        /// Alpha discard cutoff.
        private float alphaCutoff;
        /// Explicit alpha mode override, or {@code null} to derive from {@link #transparent} and {@link #alphaCutoff}.
        private @Nullable AlphaMode alphaMode;
        /// Explicit depth state override, or {@code null} for default based on {@link #transparent}.
        private @Nullable GPUDepthState depthState;
        /// PBR metallic factor.
        private float metallic = 0f;
        /// PBR perceptual roughness factor.
        private float roughness = 0.5f;
        /// Emissive tint color.
        private Color emissiveColor = Color.TRANSPARENT;
        /// Emissive intensity multiplier.
        private float emissiveIntensity = 1.0f;
        /// Normal map scale factor.
        private float normalScale = 1.0f;
        /// Ambient occlusion strength.
        private float occlusionStrength = 1.0f;
        /// Index of refraction.
        private float ior = 1.5f;
        /// Optional linear metallic-roughness texture.
        private @Nullable Texture3D metallicRoughnessTexture;
        /// Optional linear tangent-space normal texture.
        private @Nullable Texture3D normalTexture;
        /// Optional linear occlusion texture.
        private @Nullable Texture3D occlusionTexture;
        /// Optional sRGB emissive texture.
        private @Nullable Texture3D emissiveTexture;
        /// UV offset X.
        private float uvOffsetX;
        /// UV offset Y.
        private float uvOffsetY;
        /// UV scale X.
        private float uvScaleX = 1.0f;
        /// UV scale Y.
        private float uvScaleY = 1.0f;
        /// UV rotation in radians.
        private float uvRotation;

        /// Default constructor.
        private Builder() {}

        /// Enables or disables lighting.
        public Builder lit(boolean value) { this.lit = value; return this; }

        /// Enables or disables metallic-roughness PBR shading.
        public Builder pbr(boolean value) { this.pbr = value; return this; }

        /// Sets base tint color.
        public Builder baseColor(Color color) { this.baseColor = Objects.requireNonNull(color); return this; }

        /// Sets specular highlight intensity.
        public Builder specularStrength(float value) { this.specularStrength = Math.max(0f, value); return this; }

        /// Sets Blinn-Phong specular exponent.
        public Builder shininess(float value) { this.shininess = Math.max(1f, value); return this; }

        /// Attaches or clears an RGBA8 albedo texture.
        public Builder albedoTexture(@Nullable Texture3D texture) { this.albedoTexture = texture; return this; }

        /// Sets face culling mode.
        public Builder cullMode(GPUCullMode mode) { this.cullMode = Objects.requireNonNull(mode); return this; }

        /// Convenience toggle mapping {@code true} to {@link GPUCullMode#NONE} and {@code false} to {@link GPUCullMode#BACK}.
        public Builder doubleSided(boolean value) {
            this.cullMode = value ? GPUCullMode.NONE : GPUCullMode.BACK;
            return this;
        }

        /// Enables or disables translucent back-to-front rendering.
        public Builder transparent(boolean value) {
            this.transparent = value;
            this.alphaMode = null;
            return this;
        }

        /// Sets alpha cutoff threshold in {@code [0, 1]}.
        public Builder alphaCutoff(float value) {
            this.alphaCutoff = Math.clamp(value, 0f, 1f);
            return this;
        }

        /// Sets the glTF 2.0 alpha mode, updating {@link #transparent} and default {@link #alphaCutoff} accordingly.
        public Builder alphaMode(AlphaMode mode) {
            this.alphaMode = Objects.requireNonNull(mode, "mode");
            switch (mode) {
                case OPAQUE -> {
                    this.transparent = false;
                    this.alphaCutoff = 0f;
                }
                case MASK -> {
                    this.transparent = false;
                    if (this.alphaCutoff <= 0f) {
                        this.alphaCutoff = 0.5f;
                    }
                }
                case BLEND -> this.transparent = true;
            }
            return this;
        }

        /// Preserves an existing alpha mode verbatim inside {@link Material3D#toBuilder()}.
        private Builder alphaModeExplicit(AlphaMode mode) {
            this.alphaMode = mode;
            return this;
        }

        /// Overrides the default depth state.
        public Builder depthState(@Nullable GPUDepthState state) { this.depthState = state; return this; }

        /// Sets the PBR metallic factor clamped to {@code [0, 1]}.
        public Builder metallic(float value) { this.metallic = Math.clamp(value, 0f, 1f); return this; }

        /// Sets the PBR perceptual roughness factor clamped to {@code [0.04, 1]}.
        public Builder roughness(float value) { this.roughness = Math.clamp(value, 0.04f, 1f); return this; }

        /// Sets the emissive tint color.
        public Builder emissiveColor(Color color) { this.emissiveColor = Objects.requireNonNull(color); return this; }

        /// Sets the non-negative emissive intensity multiplier.
        public Builder emissiveIntensity(float value) { this.emissiveIntensity = Math.max(0f, value); return this; }

        /// Sets the tangent-space normal map scale multiplier.
        public Builder normalScale(float value) {
            this.normalScale = Float.isFinite(value) ? value : 1f;
            return this;
        }

        /// Sets the ambient occlusion strength clamped to {@code [0, 1]}.
        public Builder occlusionStrength(float value) { this.occlusionStrength = Math.clamp(value, 0f, 1f); return this; }

        /// Sets the dielectric index of refraction (clamped to {@code >= 1}).
        public Builder ior(float value) { this.ior = Math.max(1f, value); return this; }

        /// Attaches or clears the linear metallic-roughness texture (glTF G = roughness, B = metallic).
        public Builder metallicRoughnessTexture(@Nullable Texture3D texture) {
            this.metallicRoughnessTexture = texture;
            return this;
        }

        /// Attaches or clears the linear tangent-space normal map texture.
        public Builder normalTexture(@Nullable Texture3D texture) {
            this.normalTexture = texture;
            return this;
        }

        /// Attaches or clears the linear ambient occlusion texture (R channel).
        public Builder occlusionTexture(@Nullable Texture3D texture) {
            this.occlusionTexture = texture;
            return this;
        }

        /// Attaches or clears the sRGB emissive texture.
        public Builder emissiveTexture(@Nullable Texture3D texture) {
            this.emissiveTexture = texture;
            return this;
        }

        /// Sets the {@code KHR_texture_transform} UV translation offset.
        public Builder uvOffset(float offsetX, float offsetY) {
            this.uvOffsetX = offsetX;
            this.uvOffsetY = offsetY;
            return this;
        }

        /// Sets the {@code KHR_texture_transform} UV scale factors.
        public Builder uvScale(float scaleX, float scaleY) {
            this.uvScaleX = scaleX;
            this.uvScaleY = scaleY;
            return this;
        }

        /// Sets the {@code KHR_texture_transform} UV rotation in radians.
        public Builder uvRotation(float radians) {
            this.uvRotation = radians;
            return this;
        }

        /// Builds the immutable {@link Material3D}.
        public Material3D build() { return new Material3D(this); }
    }
}
