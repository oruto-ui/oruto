package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Numeric value shapes. Matrices are square with column-major storage.
@NotNullByDefault
@SuppressWarnings("exports")
public enum ShaderType {
    BOOL, INT, UINT, FLOAT,
    BVEC2, BVEC3, BVEC4, IVEC2, IVEC3, IVEC4, UVEC2, UVEC3, UVEC4, VEC2, VEC3, VEC4,
    MAT2, MAT3, MAT4;

    /// Number of primitive lanes in the value.
    public int componentCount() {
        if (isScalar()) return 1;
        int n = (ordinal() - 4) % 3 + 2;
        return isMatrix() ? n * n : n;
    }

    /// Scalar type of each lane.
    public ShaderType componentType() {
        return switch (this) {
            case BOOL, BVEC2, BVEC3, BVEC4 -> BOOL;
            case INT, IVEC2, IVEC3, IVEC4 -> INT;
            case UINT, UVEC2, UVEC3, UVEC4 -> UINT;
            default -> FLOAT;
        };
    }

    /// Returns the corresponding scalar or vector shape.
    public static ShaderType vector(ShaderType component, int count) {
        if (!component.isScalar() || count < 1 || count > 4) throw new IllegalArgumentException("Invalid vector");
        return count == 1 ? component : values()[4 + component.ordinal() * 3 + count - 2];
    }

    /// Floating point lanes.
    public boolean isFloat() { return componentType() == FLOAT; }
    /// Signed integer lanes.
    public boolean isSignedInt() { return componentType() == INT; }
    /// Unsigned integer lanes.
    public boolean isUnsignedInt() { return componentType() == UINT; }
    /// Boolean lanes.
    public boolean isBool() { return componentType() == BOOL; }
    /// Scalar shape.
    public boolean isScalar() { return ordinal() < 4; }
    /// Vector shape.
    public boolean isVector() { return !isScalar() && !isMatrix(); }
    /// Square matrix shape.
    public boolean isMatrix() { return ordinal() >= MAT2.ordinal(); }
    /// Required byte alignment in a uniform block.
    public int std140Alignment() { return componentCount() >= 3 ? 16 : componentCount() * 4; }
    /// Member size before alignment of the next field.
    public int std140Size() {
        return isMatrix() ? (ordinal() - MAT2.ordinal() + 2) * 16 : componentCount() * 4;
    }
}
