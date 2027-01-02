package org.glavo.oruto.shader.ir;

import org.jetbrains.annotations.NotNullByDefault;

/// Compute shader local workgroup dimensions.
@NotNullByDefault
public record WorkgroupSize(int x, int y, int z) {
    /// Validates strictly positive workgroup dimensions along all three axes.
    public WorkgroupSize {
        if (x < 1 || y < 1 || z < 1) {
            throw new IllegalArgumentException("Workgroup dimensions must be >= 1: " + x + "x" + y + "x" + z);
        }
    }
}
