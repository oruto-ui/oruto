package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.spi.gpu.Gpu3dPipelineKind;
import org.glavo.oruto.spi.gpu.GpuCullMode;
import org.glavo.oruto.spi.gpu.GpuDepthState;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable surface shading and pipeline state parameters for a {@link Node3d}.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Material3d {
    /// Default lit opaque white matte-gloss material.
    public static final Material3d DEFAULT_LIT = builder().build();
    /// Default unlit opaque material for wireframe lines and flat indicators.
    public static final Material3d DEFAULT_UNLIT = builder().lit(false).cullMode(GpuCullMode.NONE).build();

    /// Whether hemisphere/Lambert/Blinn-Phong lighting is applied.
    private final boolean lit;
    /// Base tint color multiplying vertex colors and optional albedo texture.
    private final Color baseColor;
    /// Specular highlight intensity.
    private final float specularStrength;
    /// Blinn-Phong specular exponent.
    private final float shininess;
    /// Optional RGBA8 albedo texture.
    private final @Nullable Texture3d albedoTexture;
    /// Face culling mode (counter-clockwise front face).
    private final GpuCullMode cullMode;
    /// Whether this material renders in the back-to-front translucent pass.
    private final boolean transparent;
    /// Alpha discard threshold in {@code [0, 1]} ({@code 0} disables discard).
    private final float alphaCutoff;
    /// Hardware/software depth testing and write state.
    private final GpuDepthState depthState;

    /// Constructs an immutable material from builder fields.
    private Material3d(Builder b) {
        this.lit = b.lit;
        this.baseColor = b.baseColor;
        this.specularStrength = b.specularStrength;
        this.shininess = b.shininess;
        this.albedoTexture = b.albedoTexture;
        this.cullMode = b.cullMode;
        this.transparent = b.transparent;
        this.alphaCutoff = b.alphaCutoff;
        this.depthState = b.depthState != null
                ? b.depthState
                : (b.transparent ? GpuDepthState.READ_ONLY_LESS_EQUAL : GpuDepthState.READ_WRITE_LESS);
    }

    /// Creates a new material builder initialized to lit opaque white defaults.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns a copy builder seeded with this material's values.
    public Builder toBuilder() {
        return new Builder()
                .lit(lit)
                .baseColor(baseColor)
                .specularStrength(specularStrength)
                .shininess(shininess)
                .albedoTexture(albedoTexture)
                .cullMode(cullMode)
                .transparent(transparent)
                .alphaCutoff(alphaCutoff)
                .depthState(depthState);
    }

    /// Pipeline kind mapped from {@link #lit()}.
    public Gpu3dPipelineKind pipelineKind() {
        return lit ? Gpu3dPipelineKind.MESH_LIT : Gpu3dPipelineKind.MESH_UNLIT;
    }

    /// Whether lighting is enabled.
    public boolean lit() { return lit; }

    /// Base tint color (multiplied with vertex color).
    public Color baseColor() { return baseColor; }

    /// Specular highlight strength.
    public float specularStrength() { return specularStrength; }

    /// Blinn-Phong shininess exponent.
    public float shininess() { return shininess; }

    /// Optional albedo texture.
    public @Nullable Texture3d albedoTexture() { return albedoTexture; }

    /// Triangle culling mode.
    public GpuCullMode cullMode() { return cullMode; }

    /// Whether rendered with premultiplied alpha blending back-to-front.
    public boolean transparent() { return transparent; }

    /// Alpha discard threshold ({@code 0} disables discard).
    public float alphaCutoff() { return alphaCutoff; }

    /// Depth test and write configuration.
    public GpuDepthState depthState() { return depthState; }

    /// Fluent builder for {@link Material3d}.
    @NotNullByDefault
    public static final class Builder {
        /// Lighting toggle.
        private boolean lit = true;
        /// Base tint color.
        private Color baseColor = Color.WHITE;
        /// Specular strength.
        private float specularStrength = 0.35f;
        /// Specular exponent.
        private float shininess = 32f;
        /// Optional albedo texture.
        private @Nullable Texture3d albedoTexture;
        /// Face culling mode.
        private GpuCullMode cullMode = GpuCullMode.BACK;
        /// Translucent pass toggle.
        private boolean transparent;
        /// Alpha discard cutoff.
        private float alphaCutoff;
        /// Explicit depth state override, or {@code null} for default based on {@link #transparent}.
        private @Nullable GpuDepthState depthState;

        /// Default constructor.
        private Builder() {}

        /// Enables or disables Blinn-Phong lighting.
        public Builder lit(boolean value) { this.lit = value; return this; }

        /// Sets base tint color.
        public Builder baseColor(Color color) { this.baseColor = Objects.requireNonNull(color); return this; }

        /// Sets specular highlight intensity.
        public Builder specularStrength(float value) { this.specularStrength = Math.max(0f, value); return this; }

        /// Sets Blinn-Phong specular exponent.
        public Builder shininess(float value) { this.shininess = Math.max(1f, value); return this; }

        /// Attaches or clears an RGBA8 albedo texture.
        public Builder albedoTexture(@Nullable Texture3d texture) { this.albedoTexture = texture; return this; }

        /// Sets face culling mode.
        public Builder cullMode(GpuCullMode mode) { this.cullMode = Objects.requireNonNull(mode); return this; }

        /// Enables or disables translucent back-to-front rendering.
        public Builder transparent(boolean value) { this.transparent = value; return this; }

        /// Sets alpha cutoff threshold in {@code [0, 1]}.
        public Builder alphaCutoff(float value) { this.alphaCutoff = Math.clamp(value, 0f, 1f); return this; }

        /// Overrides the default depth state.
        public Builder depthState(@Nullable GpuDepthState state) { this.depthState = state; return this; }

        /// Builds the immutable {@link Material3d}.
        public Material3d build() { return new Material3d(this); }
    }
}
