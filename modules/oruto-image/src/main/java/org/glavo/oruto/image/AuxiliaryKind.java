package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Purpose of a secondary payload.
@SuppressWarnings("exports")
@NotNullByDefault
public enum AuxiliaryKind {
    /// Video associated with a still image.
    MOTION_VIDEO,
    /// Luminance gains for HDR reconstruction.
    HDR_GAIN_MAP,
    /// A smaller preview image.
    EMBEDDED_THUMBNAIL,
    /// Per-pixel depth information.
    DEPTH_MAP,
    /// A separate opacity plane.
    ALPHA_MATTE,
    /// Uninterpreted metadata bytes.
    RAW_METADATA
}
