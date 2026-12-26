package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Portable built-in instanced pipeline.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GpuPipelineKind {
    /// Sdf box.
    SDF_BOX,
    /// Sdf shadow.
    SDF_SHADOW,
    /// Sparse strip.
    SPARSE_STRIP,
    /// Image quad.
    IMAGE_QUAD,
    /// Glyph quad.
    GLYPH_QUAD,
    /// Layer composite.
    LAYER_COMPOSITE,
    /// Kawase blur.
    KAWASE_BLUR,
    /// Indexed barycentric triangle.
    TRIANGLE_MESH,
    /// Rounded backdrop lens.
    OPTICAL_GLASS,
    /// Per-channel glyph coverage with a secondary blend output.
    GLYPH_LCD
}
