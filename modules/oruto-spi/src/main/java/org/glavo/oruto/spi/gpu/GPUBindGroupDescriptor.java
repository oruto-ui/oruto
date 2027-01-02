package org.glavo.oruto.spi.gpu;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable description of resources populating a {@link GPUBindGroupLayout}.
@NotNullByDefault
public record GPUBindGroupDescriptor(
        String label,
        GPUBindGroupLayout layout,
        @Unmodifiable List<GPUBindGroupEntry> entries
) {
    /// Performs strict fail-fast validation of entry counts, uniqueness, resource kinds, and usage flags.
    public GPUBindGroupDescriptor {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(entries, "entries");
        entries = List.copyOf(entries);

        var layoutDesc = layout.descriptor();
        if (entries.size() != layoutDesc.entries().size()) {
            throw new IllegalArgumentException(
                    "Bind group '" + label + "' entry count " + entries.size()
                            + " does not match layout '" + layoutDesc.label()
                            + "' count " + layoutDesc.entries().size());
        }

        var seenBindings = new HashSet<Integer>(entries.size() * 2);
        for (var entry : entries) {
            int binding = entry.binding();
            if (!seenBindings.add(binding)) {
                throw new IllegalArgumentException(
                        "Duplicate binding " + binding + " in bind group '" + label + "'");
            }
            @Nullable GPUBindGroupLayoutEntry layoutEntry = layoutDesc.entry(binding);
            if (layoutEntry == null) {
                throw new IllegalArgumentException(
                        "Binding " + binding + " in bind group '" + label
                                + "' is not declared by layout '" + layoutDesc.label() + "'");
            }
            validateEntryCompatibility(label, layoutEntry, entry);
        }
    }

    /// Ensures the concrete entry matches the layout entry's binding type and required resource capabilities.
    private static void validateEntryCompatibility(
            String label,
            GPUBindGroupLayoutEntry layoutEntry,
            GPUBindGroupEntry entry
    ) {
        int binding = layoutEntry.binding();
        switch (layoutEntry.type()) {
            case UNIFORM_BUFFER, DYNAMIC_UNIFORM_BUFFER -> {
                if (!(entry instanceof GPUBindGroupEntry.BufferBinding bufferBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "BufferBinding", entry);
                }
                if ((bufferBinding.buffer().usageMask() & GPUBufferUsage.UNIFORM.mask()) == 0) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a buffer with UNIFORM usage");
                }
            }
            case READ_ONLY_STORAGE_BUFFER -> {
                if (!(entry instanceof GPUBindGroupEntry.BufferBinding bufferBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "BufferBinding", entry);
                }
                int allowedStorage = GPUBufferUsage.STORAGE_READ.mask() | GPUBufferUsage.STORAGE.mask();
                if ((bufferBinding.buffer().usageMask() & allowedStorage) == 0) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a buffer with STORAGE_READ or STORAGE usage");
                }
            }
            case STORAGE_BUFFER -> {
                if (!(entry instanceof GPUBindGroupEntry.BufferBinding bufferBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "BufferBinding", entry);
                }
                if ((bufferBinding.buffer().usageMask() & GPUBufferUsage.STORAGE.mask()) == 0) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a buffer with STORAGE usage");
                }
            }
            case SAMPLED_TEXTURE -> {
                if (!(entry instanceof GPUBindGroupEntry.TextureBinding textureBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "TextureBinding", entry);
                }
                if ((textureBinding.texture().usageMask() & GPUTextureUsage.SAMPLED.mask()) == 0) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a texture with SAMPLED usage");
                }
            }
            case DEPTH_TEXTURE -> {
                if (!(entry instanceof GPUBindGroupEntry.TextureBinding textureBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "TextureBinding", entry);
                }
                var texture = textureBinding.texture();
                if ((texture.usageMask() & GPUTextureUsage.SAMPLED.mask()) == 0) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a depth texture with SAMPLED usage");
                }
                if (texture.format() != GPUTextureFormat.DEPTH32_FLOAT) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires DEPTH32_FLOAT format, got " + texture.format());
                }
            }
            case STORAGE_TEXTURE -> {
                if (!(entry instanceof GPUBindGroupEntry.TextureBinding textureBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "TextureBinding", entry);
                }
                var texture = textureBinding.texture();
                if ((texture.usageMask() & GPUTextureUsage.STORAGE.mask()) == 0) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a texture with STORAGE usage");
                }
                if (texture.format() == GPUTextureFormat.DEPTH32_FLOAT) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' must not bind a DEPTH32_FLOAT texture as STORAGE_TEXTURE");
                }
            }
            case SAMPLER -> {
                if (!(entry instanceof GPUBindGroupEntry.SamplerBinding samplerBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "SamplerBinding", entry);
                }
                if (samplerBinding.sampler().descriptor().compareOp() != null) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a non-comparison sampler");
                }
            }
            case COMPARISON_SAMPLER -> {
                if (!(entry instanceof GPUBindGroupEntry.SamplerBinding samplerBinding)) {
                    throw typeMismatch(label, binding, layoutEntry.type(), "SamplerBinding", entry);
                }
                if (samplerBinding.sampler().descriptor().compareOp() == null) {
                    throw new IllegalArgumentException(
                            "Binding " + binding + " in bind group '" + label
                                    + "' requires a comparison sampler with a non-null compareOp");
                }
            }
        }
    }

    /// Formats a consistent resource-kind mismatch exception.
    private static IllegalArgumentException typeMismatch(
            String label,
            int binding,
            GPUBindingType expectedType,
            String expectedKind,
            GPUBindGroupEntry actual
    ) {
        return new IllegalArgumentException(
                "Binding " + binding + " in bind group '" + label + "' expects " + expectedKind
                        + " for " + expectedType + ", got " + actual.getClass().getSimpleName());
    }
}
