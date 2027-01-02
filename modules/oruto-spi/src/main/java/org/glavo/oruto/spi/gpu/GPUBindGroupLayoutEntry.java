package org.glavo.oruto.spi.gpu;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Single binding slot declaration inside a {@link GPUBindGroupLayoutDescriptor}.
@NotNullByDefault
public record GPUBindGroupLayoutEntry(
        int binding,
        int stageMask,
        GPUBindingType type,
        String name
) {
    /// Validates binding slot index, shader stage visibility mask, type, and non-blank name.
    public GPUBindGroupLayoutEntry {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(name, "name");
        if (binding < 0) {
            throw new IllegalArgumentException("Binding index must be non-negative: " + binding);
        }
        if (stageMask == 0 || (stageMask & ~GPUShaderStage.ALL_BITS) != 0) {
            throw new IllegalArgumentException("Invalid shader stageMask: " + stageMask);
        }
        if (name.isBlank()) {
            throw new IllegalArgumentException("Binding name must not be blank");
        }
    }
}
