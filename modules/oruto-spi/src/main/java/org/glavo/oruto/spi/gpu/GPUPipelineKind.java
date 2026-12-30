package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Portable built-in instanced pipeline.
@NotNullByDefault
public enum GPUPipelineKind {
    /// SDF box.
    SDF_BOX,
    /// SDF shadow.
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
    /// Tone-maps and encodes the extended-linear intermediate target for presentation.
    OUTPUT_RESOLVE,
    /// Per-channel glyph coverage with a secondary blend output.
    GLYPH_LCD
}
