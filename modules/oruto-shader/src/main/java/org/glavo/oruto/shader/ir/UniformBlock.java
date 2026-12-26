package org.glavo.oruto.shader.ir;

import java.util.List;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Uniform descriptor with standard column-major packing.
@NotNullByDefault
@SuppressWarnings("exports")
public record UniformBlock(String name,
        int set,
        int binding,
        int hlslRegister,
        @Unmodifiable List<UniformField> fields) {
    /// Takes a snapshot in declaration order.
    public UniformBlock {
        fields = List.copyOf(fields);
    }

    /// Byte offset from the start of this block.
    public int offsetBytes(int index) {
        java.util.Objects.checkIndex(index, fields.size());
        return layout(index);
    }

    /// Byte size including the trailing alignment gap.
    public int sizeBytes() { return layout(fields.size()); }

    /// Aligns each member independently and the whole block to sixteen bytes.
    private int layout(int index) {
        int cursor = 0;
        for (int i = 0; i <= index; i++) {
            if (i == fields.size()) return (cursor + 15) & -16;
            ShaderType type = fields.get(i).type();
            int alignment = type.std140Alignment();
            cursor = (cursor + alignment - 1) & -alignment;
            if (i == index) return cursor;
            cursor += type.std140Size();
        }
        throw new AssertionError();
    }
}
