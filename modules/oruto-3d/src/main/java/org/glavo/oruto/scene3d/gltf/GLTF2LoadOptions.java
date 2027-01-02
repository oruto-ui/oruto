package org.glavo.oruto.scene3d.gltf;

import org.glavo.oruto.image.ImageCodecRegistry;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable resource limits, geometry post-processing flags, and image codec configuration for {@link GLTF2Loader}.
@NotNullByDefault
public final class GLTF2LoadOptions {
    /// Shared default options suitable for general-purpose glTF 2.0 / GLB loading.
    public static final GLTF2LoadOptions DEFAULT = builder().build();

    /// Maximum cumulative buffer, embedded data URI, external file, and GLB stream size in bytes.
    private final long maxTotalBufferBytes;
    /// Maximum number of accessors permitted in a single asset.
    private final int maxAccessorCount;
    /// Maximum number of triangles permitted in a single mesh primitive.
    private final int maxTrianglesPerPrimitive;
    /// Maximum cumulative number of triangles permitted across all mesh primitives.
    private final int maxTotalTriangles;
    /// Maximum decoded texture width or height in texels.
    private final int maxTextureDimension;
    /// Maximum permitted scene-graph nesting depth.
    private final int maxNodeDepth;
    /// Maximum permitted number of nodes in the asset.
    private final int maxNodeCount;
    /// Whether flat face normals are generated when a triangle primitive omits {@code NORMAL}.
    private final boolean generateMissingNormals;
    /// Whether per-vertex tangents are generated when a normal map exists without {@code TANGENT}.
    private final boolean generateMissingTangents;
    /// Optional image codec registry; {@code null} uses {@link ImageCodecRegistry#createDefault()}.
    private final @Nullable ImageCodecRegistry imageCodecRegistry;

    /// Validates and snapshots builder values.
    private GLTF2LoadOptions(Builder builder) {
        if (builder.maxTotalBufferBytes <= 0L) {
            throw new IllegalArgumentException("maxTotalBufferBytes must be positive: " + builder.maxTotalBufferBytes);
        }
        if (builder.maxAccessorCount <= 0) {
            throw new IllegalArgumentException("maxAccessorCount must be positive: " + builder.maxAccessorCount);
        }
        if (builder.maxTrianglesPerPrimitive <= 0) {
            throw new IllegalArgumentException(
                    "maxTrianglesPerPrimitive must be positive: " + builder.maxTrianglesPerPrimitive);
        }
        if (builder.maxTotalTriangles <= 0) {
            throw new IllegalArgumentException("maxTotalTriangles must be positive: " + builder.maxTotalTriangles);
        }
        if (builder.maxTextureDimension <= 0) {
            throw new IllegalArgumentException("maxTextureDimension must be positive: " + builder.maxTextureDimension);
        }
        if (builder.maxNodeDepth <= 0) {
            throw new IllegalArgumentException("maxNodeDepth must be positive: " + builder.maxNodeDepth);
        }
        if (builder.maxNodeCount <= 0) {
            throw new IllegalArgumentException("maxNodeCount must be positive: " + builder.maxNodeCount);
        }
        this.maxTotalBufferBytes = builder.maxTotalBufferBytes;
        this.maxAccessorCount = builder.maxAccessorCount;
        this.maxTrianglesPerPrimitive = builder.maxTrianglesPerPrimitive;
        this.maxTotalTriangles = builder.maxTotalTriangles;
        this.maxTextureDimension = builder.maxTextureDimension;
        this.maxNodeDepth = builder.maxNodeDepth;
        this.maxNodeCount = builder.maxNodeCount;
        this.generateMissingNormals = builder.generateMissingNormals;
        this.generateMissingTangents = builder.generateMissingTangents;
        this.imageCodecRegistry = builder.imageCodecRegistry;
    }

    /// Creates a new builder initialized with default limits and flags.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns a builder initialized with this instance's configuration.
    public Builder toBuilder() {
        return new Builder()
                .maxTotalBufferBytes(maxTotalBufferBytes)
                .maxAccessorCount(maxAccessorCount)
                .maxTrianglesPerPrimitive(maxTrianglesPerPrimitive)
                .maxTotalTriangles(maxTotalTriangles)
                .maxTextureDimension(maxTextureDimension)
                .maxNodeDepth(maxNodeDepth)
                .maxNodeCount(maxNodeCount)
                .generateMissingNormals(generateMissingNormals)
                .generateMissingTangents(generateMissingTangents)
                .imageCodecRegistry(imageCodecRegistry);
    }

    /// Maximum cumulative buffer bytes permitted during loading (default {@code 64 MiB}).
    public long maxTotalBufferBytes() {
        return maxTotalBufferBytes;
    }

    /// Maximum accessor count permitted in the asset (default {@code 4096}).
    public int maxAccessorCount() {
        return maxAccessorCount;
    }

    /// Maximum triangles permitted per primitive (default {@code 2_000_000}).
    public int maxTrianglesPerPrimitive() {
        return maxTrianglesPerPrimitive;
    }

    /// Maximum cumulative triangles permitted across the entire asset (default {@code 5_000_000}).
    public int maxTotalTriangles() {
        return maxTotalTriangles;
    }

    /// Maximum decoded texture width or height in texels (default {@code 4096}).
    public int maxTextureDimension() {
        return maxTextureDimension;
    }

    /// Maximum scene-graph hierarchy depth (default {@code 128}).
    public int maxNodeDepth() {
        return maxNodeDepth;
    }

    /// Maximum number of glTF nodes allowed in the asset (default {@code 16_384}).
    public int maxNodeCount() {
        return maxNodeCount;
    }

    /// Whether flat normals are synthesized when a triangle primitive omits {@code NORMAL} (default {@code true}).
    public boolean generateMissingNormals() {
        return generateMissingNormals;
    }

    /// Whether tangents are synthesized when a material uses a normal map and {@code TANGENT} is omitted
    /// (default {@code true}).
    public boolean generateMissingTangents() {
        return generateMissingTangents;
    }

    /// Optional custom {@link ImageCodecRegistry}, or {@code null} to discover codecs via
    /// {@link ImageCodecRegistry#createDefault()}.
    public @Nullable ImageCodecRegistry imageCodecRegistry() {
        return imageCodecRegistry;
    }

    /// Fluent mutable builder for {@link GLTF2LoadOptions}.
    @NotNullByDefault
    public static final class Builder {
        /// Maximum cumulative buffer bytes.
        private long maxTotalBufferBytes = 64L * 1024 * 1024;
        /// Maximum accessor count.
        private int maxAccessorCount = 4096;
        /// Maximum triangles per primitive.
        private int maxTrianglesPerPrimitive = 2_000_000;
        /// Maximum total triangles across the asset.
        private int maxTotalTriangles = 5_000_000;
        /// Maximum decoded texture dimension.
        private int maxTextureDimension = 4096;
        /// Maximum node depth.
        private int maxNodeDepth = 128;
        /// Maximum node count.
        private int maxNodeCount = 16_384;
        /// Whether to generate missing flat normals.
        private boolean generateMissingNormals = true;
        /// Whether to generate missing tangents when a normal texture is present.
        private boolean generateMissingTangents = true;
        /// Optional custom image codec registry.
        private @Nullable ImageCodecRegistry imageCodecRegistry;

        /// Starts with default limits and options.
        private Builder() {}

        /// Sets the maximum cumulative buffer size in bytes.
        public Builder maxTotalBufferBytes(long value) {
            this.maxTotalBufferBytes = value;
            return this;
        }

        /// Sets the maximum permitted accessor count.
        public Builder maxAccessorCount(int value) {
            this.maxAccessorCount = value;
            return this;
        }

        /// Sets the maximum permitted triangle count per primitive.
        public Builder maxTrianglesPerPrimitive(int value) {
            this.maxTrianglesPerPrimitive = value;
            return this;
        }

        /// Sets the maximum permitted cumulative triangle count across all primitives.
        public Builder maxTotalTriangles(int value) {
            this.maxTotalTriangles = value;
            return this;
        }

        /// Sets the maximum permitted texture width or height in texels.
        public Builder maxTextureDimension(int value) {
            this.maxTextureDimension = value;
            return this;
        }

        /// Sets the maximum permitted scene-graph nesting depth.
        public Builder maxNodeDepth(int value) {
            this.maxNodeDepth = value;
            return this;
        }

        /// Sets the maximum permitted node count.
        public Builder maxNodeCount(int value) {
            this.maxNodeCount = value;
            return this;
        }

        /// Enables or disables flat normal generation when {@code NORMAL} is omitted.
        public Builder generateMissingNormals(boolean value) {
            this.generateMissingNormals = value;
            return this;
        }

        /// Enables or disables tangent generation when a material defines a normal map without {@code TANGENT}.
        public Builder generateMissingTangents(boolean value) {
            this.generateMissingTangents = value;
            return this;
        }

        /// Supplies a custom {@link ImageCodecRegistry} for decoding embedded and external textures.
        public Builder imageCodecRegistry(@Nullable ImageCodecRegistry registry) {
            this.imageCodecRegistry = registry;
            return this;
        }

        /// Validates options and builds an immutable {@link GLTF2LoadOptions} snapshot.
        public GLTF2LoadOptions build() {
            return new GLTF2LoadOptions(this);
        }
    }
}
