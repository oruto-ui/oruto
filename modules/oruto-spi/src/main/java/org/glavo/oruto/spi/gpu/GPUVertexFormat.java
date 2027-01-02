package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Element format of a programmable vertex buffer attribute.
@NotNullByDefault
public enum GPUVertexFormat {
    /// One 32-bit IEEE floating-point component.
    FLOAT32(4),
    /// Two 32-bit IEEE floating-point components.
    FLOAT32X2(8),
    /// Three 32-bit IEEE floating-point components.
    FLOAT32X3(12),
    /// Four 32-bit IEEE floating-point components.
    FLOAT32X4(16),
    /// One 32-bit unsigned integer component.
    UINT32(4),
    /// Four packed 8-bit unsigned normalized components.
    UNORM8X4(4),
    /// Four 32-bit signed integer components.
    SINT32X4(16);

    /// Size of one attribute value in bytes.
    private final int byteSize;

    /// Creates a vertex format with the specified byte width.
    GPUVertexFormat(int byteSize) {
        this.byteSize = byteSize;
    }

    /// Size of this attribute format in bytes.
    public int byteSize() {
        return byteSize;
    }
}
