package org.glavo.oruto.scene3d;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Ergonomic immutable facade for metallic-roughness physically-based {@link Material3D} instances.
///
/// Every {@link PBRMaterial3D} guarantees {@link Material3D#pbr()} is {@code true} and {@link Material3D#lit()} is
/// {@code true}, exposing concise factory presets and a dedicated fluent builder.
@NotNullByDefault
public final class PBRMaterial3D {
    /// Underlying immutable material descriptor with {@code pbr == true}.
    private final Material3D material;

    /// Wraps a material guaranteed to have {@code lit == true} and {@code pbr == true}.
    private PBRMaterial3D(Material3D material) {
        this.material = (material.lit() && material.pbr())
                ? material
                : material.toBuilder().lit(true).pbr(true).build();
    }

    /// Converts an existing {@link Material3D} into a {@link PBRMaterial3D}, enabling PBR shading if needed.
    public static PBRMaterial3D of(Material3D material) {
        Objects.requireNonNull(material, "material");
        return new PBRMaterial3D(material);
    }

    /// Creates a metallic-roughness material preset with explicit {@code baseColor}, {@code metallic}, and {@code roughness}.
    public static PBRMaterial3D metallic(Color baseColor, float metallic, float roughness) {
        return builder()
                .baseColor(baseColor)
                .metallic(metallic)
                .roughness(roughness)
                .build();
    }

    /// Creates a non-metallic dielectric material preset ({@code metallic = 0}).
    public static PBRMaterial3D dielectric(Color baseColor, float roughness) {
        return builder()
                .baseColor(baseColor)
                .metallic(0f)
                .roughness(roughness)
                .build();
    }

    /// Creates an emissive dielectric PBR material preset.
    public static PBRMaterial3D emissive(Color baseColor, Color emissiveColor, float emissiveIntensity) {
        return builder()
                .baseColor(baseColor)
                .metallic(0f)
                .roughness(0.5f)
                .emissiveColor(emissiveColor)
                .emissiveIntensity(emissiveIntensity)
                .build();
    }

    /// Creates a new builder initialized to lit metallic-roughness PBR defaults.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns the underlying {@link Material3D} ready for assignment to {@link Node3D} or {@link MeshNode3D}.
    public Material3D toMaterial3D() {
        return material;
    }

    /// Returns a builder pre-populated with this material's parameters.
    public Builder toBuilder() {
        return new Builder(material.toBuilder());
    }

    /// Base tint color (multiplied with vertex colors and optional albedo texture).
    public Color baseColor() { return material.baseColor(); }

    /// Metallic factor in {@code [0, 1]}.
    public float metallic() { return material.metallic(); }

    /// Perceptual roughness factor in {@code [0.04, 1]}.
    public float roughness() { return material.roughness(); }

    /// Dielectric index of refraction ({@code >= 1}).
    public float ior() { return material.ior(); }

    /// Normal-incidence dielectric Fresnel reflectance {@code ((ior - 1) / (ior + 1))^2}.
    public float dielectricF0() { return material.dielectricF0(); }

    /// Emissive tint color.
    public Color emissiveColor() { return material.emissiveColor(); }

    /// Non-negative emissive intensity multiplier.
    public float emissiveIntensity() { return material.emissiveIntensity(); }

    /// Tangent-space normal map scale multiplier.
    public float normalScale() { return material.normalScale(); }

    /// Ambient occlusion strength in {@code [0, 1]}.
    public float occlusionStrength() { return material.occlusionStrength(); }

    /// Optional sRGB albedo texture.
    public @Nullable Texture3D albedoTexture() { return material.albedoTexture(); }

    /// Optional linear metallic-roughness texture (G = roughness, B = metallic).
    public @Nullable Texture3D metallicRoughnessTexture() { return material.metallicRoughnessTexture(); }

    /// Optional linear tangent-space normal map texture.
    public @Nullable Texture3D normalTexture() { return material.normalTexture(); }

    /// Optional linear ambient occlusion texture (R channel).
    public @Nullable Texture3D occlusionTexture() { return material.occlusionTexture(); }

    /// Optional sRGB emissive texture.
    public @Nullable Texture3D emissiveTexture() { return material.emissiveTexture(); }

    /// Alpha rendering mode.
    public Material3D.AlphaMode alphaMode() { return material.alphaMode(); }

    /// Alpha cutout threshold in {@code [0, 1]}.
    public float alphaCutoff() { return material.alphaCutoff(); }

    /// Face culling mode.
    public GPUCullMode cullMode() { return material.cullMode(); }

    /// Whether backface culling is disabled.
    public boolean doubleSided() { return material.doubleSided(); }

    /// Whether rendered in the translucent back-to-front pass.
    public boolean transparent() { return material.transparent(); }

    @Override
    public boolean equals(@Nullable Object obj) {
        return this == obj || (obj instanceof PBRMaterial3D other && material.equals(other.material));
    }

    @Override
    public int hashCode() {
        return material.hashCode();
    }

    @Override
    public String toString() {
        return "PBRMaterial3D[baseColor=" + material.baseColor()
                + ", metallic=" + material.metallic()
                + ", roughness=" + material.roughness()
                + ", ior=" + material.ior() + "]";
    }

    /// Fluent builder producing immutable {@link PBRMaterial3D} and {@link Material3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Delegate builder enforcing {@code lit = true} and {@code pbr = true}.
        private final Material3D.Builder delegate;

        /// Starts a builder with PBR defaults.
        private Builder() {
            this(Material3D.builder().lit(true).pbr(true));
        }

        /// Starts a builder wrapping an existing delegate builder.
        private Builder(Material3D.Builder delegate) {
            this.delegate = delegate.lit(true).pbr(true);
        }

        /// Sets the base color factor.
        public Builder baseColor(Color color) { delegate.baseColor(color); return this; }

        /// Sets the metallic factor clamped to {@code [0, 1]}.
        public Builder metallic(float value) { delegate.metallic(value); return this; }

        /// Sets the perceptual roughness factor clamped to {@code [0.04, 1]}.
        public Builder roughness(float value) { delegate.roughness(value); return this; }

        /// Sets the emissive color factor.
        public Builder emissiveColor(Color color) { delegate.emissiveColor(color); return this; }

        /// Sets the non-negative emissive intensity multiplier.
        public Builder emissiveIntensity(float value) { delegate.emissiveIntensity(value); return this; }

        /// Sets the tangent-space normal map scale multiplier.
        public Builder normalScale(float value) { delegate.normalScale(value); return this; }

        /// Sets the ambient occlusion strength clamped to {@code [0, 1]}.
        public Builder occlusionStrength(float value) { delegate.occlusionStrength(value); return this; }

        /// Sets the dielectric index of refraction ({@code >= 1}).
        public Builder ior(float value) { delegate.ior(value); return this; }

        /// Sets the optional sRGB albedo texture.
        public Builder albedoTexture(@Nullable Texture3D texture) { delegate.albedoTexture(texture); return this; }

        /// Sets the optional linear metallic-roughness texture (G = roughness, B = metallic).
        public Builder metallicRoughnessTexture(@Nullable Texture3D texture) {
            delegate.metallicRoughnessTexture(texture);
            return this;
        }

        /// Sets the optional linear tangent-space normal map texture.
        public Builder normalTexture(@Nullable Texture3D texture) { delegate.normalTexture(texture); return this; }

        /// Sets the optional linear ambient occlusion texture (R channel).
        public Builder occlusionTexture(@Nullable Texture3D texture) { delegate.occlusionTexture(texture); return this; }

        /// Sets the optional sRGB emissive texture.
        public Builder emissiveTexture(@Nullable Texture3D texture) { delegate.emissiveTexture(texture); return this; }

        /// Sets {@code KHR_texture_transform} UV translation offset.
        public Builder uvOffset(float offsetX, float offsetY) { delegate.uvOffset(offsetX, offsetY); return this; }

        /// Sets {@code KHR_texture_transform} UV scale factors.
        public Builder uvScale(float scaleX, float scaleY) { delegate.uvScale(scaleX, scaleY); return this; }

        /// Sets {@code KHR_texture_transform} UV rotation in radians.
        public Builder uvRotation(float radians) { delegate.uvRotation(radians); return this; }

        /// Sets face culling mode.
        public Builder cullMode(GPUCullMode mode) { delegate.cullMode(mode); return this; }

        /// Toggles double-sided rendering.
        public Builder doubleSided(boolean value) { delegate.doubleSided(value); return this; }

        /// Toggles translucent blending.
        public Builder transparent(boolean value) { delegate.transparent(value); return this; }

        /// Sets alpha mask cutoff threshold in {@code [0, 1]}.
        public Builder alphaCutoff(float value) { delegate.alphaCutoff(value); return this; }

        /// Sets the alpha rendering mode.
        public Builder alphaMode(Material3D.AlphaMode mode) { delegate.alphaMode(mode); return this; }

        /// Overrides the default depth state.
        public Builder depthState(@Nullable GPUDepthState state) { delegate.depthState(state); return this; }

        /// Builds the immutable {@link PBRMaterial3D}.
        public PBRMaterial3D build() {
            return new PBRMaterial3D(delegate.build());
        }

        /// Builds directly into a {@link Material3D} with {@code pbr() == true}.
        public Material3D buildMaterial3D() {
            return delegate.build();
        }
    }
}
