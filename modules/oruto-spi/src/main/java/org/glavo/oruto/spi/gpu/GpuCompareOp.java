package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Depth comparison function for hardware Z-buffer testing.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuCompareOp {
    /// Depth test always passes.
    ALWAYS,
    /// Passes when the fragment depth is strictly less than the stored depth.
    LESS,
    /// Passes when the fragment depth is less than or equal to the stored depth.
    LESS_EQUAL,
    /// Passes when the fragment depth is strictly greater than the stored depth.
    GREATER,
    /// Passes when the fragment depth is greater than or equal to the stored depth.
    GREATER_EQUAL
}
