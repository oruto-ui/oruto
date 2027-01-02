package org.glavo.oruto.shader.ir;

import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable program shared between emitters.
@NotNullByDefault
public record ShaderModule(String name,
        @Unmodifiable List<UniformBlock> uniforms,
        @Unmodifiable List<TextureBinding> textures,
        @Unmodifiable List<SamplerBinding> samplers,
        @Unmodifiable List<ShaderFunction> functions,
        @Unmodifiable List<StorageBufferBinding> storageBuffers,
        @Unmodifiable List<StorageTextureBinding> storageTextures) {
    /// Backward-compatible constructor for graphics modules without storage resources.
    public ShaderModule(String name,
            @Unmodifiable List<UniformBlock> uniforms,
            @Unmodifiable List<TextureBinding> textures,
            @Unmodifiable List<SamplerBinding> samplers,
            @Unmodifiable List<ShaderFunction> functions) {
        this(name, uniforms, textures, samplers, functions, List.of(), List.of());
    }

    /// Takes a snapshot in declaration order.
    public ShaderModule {
        uniforms = List.copyOf(uniforms);
        textures = List.copyOf(textures);
        samplers = List.copyOf(samplers);
        functions = List.copyOf(functions);
        storageBuffers = List.copyOf(storageBuffers);
        storageTextures = List.copyOf(storageTextures);
    }

    /// Opens an ordered declaration builder.
    public static Builder builder(String name) { return new Builder(name); }

    /// Accumulates declarations and validates each finished snapshot.
    @NotNullByDefault
    public static final class Builder {
        /// Program label.
        private final String name;
        /// Ordered uniforms.
        private final List<UniformBlock> uniforms = new java.util.ArrayList<>();
        /// Ordered textures.
        private final List<TextureBinding> textures = new java.util.ArrayList<>();
        /// Ordered samplers.
        private final List<SamplerBinding> samplers = new java.util.ArrayList<>();
        /// Ordered functions.
        private final List<ShaderFunction> functions = new java.util.ArrayList<>();
        /// Ordered storage buffers.
        private final List<StorageBufferBinding> storageBuffers = new java.util.ArrayList<>();
        /// Ordered storage textures.
        private final List<StorageTextureBinding> storageTextures = new java.util.ArrayList<>();

        /// Starts an empty module.
        private Builder(String name) { this.name = name; }
        /// Appends one declaration.
        public Builder uniform(UniformBlock value) { uniforms.add(value); return this; }
        /// Appends one declaration.
        public Builder texture(TextureBinding value) { textures.add(value); return this; }
        /// Appends one declaration.
        public Builder sampler(SamplerBinding value) { samplers.add(value); return this; }
        /// Appends one declaration.
        public Builder function(ShaderFunction value) { functions.add(value); return this; }
        /// Appends one storage buffer declaration.
        public Builder storageBuffer(StorageBufferBinding value) { storageBuffers.add(value); return this; }
        /// Appends one storage texture declaration.
        public Builder storageTexture(StorageTextureBinding value) { storageTextures.add(value); return this; }

        /// Rejects invalid programs before code generation.
        public ShaderModule build() {
            var module = new ShaderModule(name, uniforms, textures, samplers, functions,
                    storageBuffers, storageTextures);
            ShaderValidator.validate(module);
            return module;
        }
    }
}
