package org.glavo.oruto.scene3d;

import org.jetbrains.annotations.NotNullByDefault;

/// Viewport surface inspection shading mode for 3D rendering.
@NotNullByDefault
public enum Viewport3DShadingMode {
    /// Standard PBR or Blinn-Phong lit shading.
    SHADED,
    /// Deduplicated triangle edge wireframe overlay only.
    WIREFRAME,
    /// Lit shading combined with a deduplicated triangle edge wireframe overlay.
    SHADED_WIREFRAME,
    /// World-space surface normal visualization ({@code N * 0.5 + 0.5}).
    NORMALS
}
