package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Write-only two-dimensional storage texture binding for compute shaders.
@NotNullByDefault
public record StorageTextureBinding(String name,
        int set,
        int binding,
        int hlslRegister,
        ShaderType componentType) {
    /// Validates identifier presence, non-negative binding slots, and numeric scalar component type.
    public StorageTextureBinding {
        if (name.isBlank()) {
            throw new IllegalArgumentException("Storage texture name must not be blank");
        }
        if (set < 0 || binding < 0 || hlslRegister < 0) {
            throw new IllegalArgumentException("Negative storage texture binding or register");
        }
        if (!componentType.isScalar() || componentType.isBool()) {
            throw new IllegalArgumentException("Invalid storage texture component type: " + componentType);
        }
    }
}
