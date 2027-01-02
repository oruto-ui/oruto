package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Structured storage buffer binding supporting read-only or read-write indexed access.
@NotNullByDefault
public record StorageBufferBinding(String name,
        int set,
        int binding,
        int hlslRegister,
        ShaderType elementType,
        boolean writable) {
    /// Validates identifier presence, non-negative binding slots, and non-boolean element type.
    public StorageBufferBinding {
        if (name.isBlank()) {
            throw new IllegalArgumentException("Storage buffer name must not be blank");
        }
        if (set < 0 || binding < 0 || hlslRegister < 0) {
            throw new IllegalArgumentException("Negative storage buffer binding or register");
        }
        if (elementType.isBool()) {
            throw new IllegalArgumentException("Boolean storage buffer elements are not supported");
        }
    }

    /// Element byte stride under std430 packing rules.
    public int strideBytes() {
        return switch (elementType) {
            case MAT2 -> 16;
            case MAT3 -> 48;
            case MAT4 -> 64;
            case VEC3, IVEC3, UVEC3 -> 16;
            default -> elementType.componentCount() * 4;
        };
    }

    /// Byte offset between consecutive columns for matrix elements, or zero for scalars and vectors.
    public int columnStrideBytes() {
        return switch (elementType) {
            case MAT2 -> 8;
            case MAT3, MAT4 -> 16;
            default -> 0;
        };
    }
}
