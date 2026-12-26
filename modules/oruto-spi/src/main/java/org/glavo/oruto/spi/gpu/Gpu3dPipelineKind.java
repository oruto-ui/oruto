package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Portable 3D mesh shading pipelines sharing a fixed 64-byte vertex layout and 256-byte uniform layout.
///
/// ### Vertex Layout (64 bytes, 4 x {@code vec4})
/// - Location 0: {@code vec4 position} ({@code x, y, z, 1.0})
/// - Location 1: {@code vec4 normal} ({@code nx, ny, nz, 0.0})
/// - Location 2: {@code vec4 uv} ({@code u, v, 0.0, 0.0})
/// - Location 3: {@code vec4 color} (straight linear RGBA)
///
/// ### Uniform Layout (256 bytes, 16 x {@code vec4}, std140)
/// - Slots 0..3: {@code mvp0..mvp3} rows (canonical clip-space depth {@code z_ndc = z_clip / w_clip in [0, 1]};
///   OpenGL / GLES3 / WebGL2 backends remap {@code z_gl = 2*z - w} automatically)
/// - Slots 4..7: {@code model0..model3} world transform rows
/// - Slots 8..10: {@code normalMat0..normalMat2} inverse-transpose 3x3 normal rows padded to {@code vec4}
/// - Slot 11: {@code lightDir} (normalized direction toward key light in {@code xyz})
/// - Slot 12: {@code lightColor} (linear RGB + intensity in {@code w})
/// - Slot 13: {@code ambientSky} (upper hemisphere linear RGB + strength in {@code w})
/// - Slot 14: {@code ambientGround} (lower hemisphere linear RGB)
/// - Slot 15: {@code materialParams} ({@code x=specularStrength, y=shininess, z=useTexture, w=alphaCutoff})
///
/// Indexed draws always use 32-bit unsigned integer indices ({@code uint32}).
@SuppressWarnings("exports")
@NotNullByDefault
public enum Gpu3dPipelineKind {
    /// Hemisphere-ambient + Lambert diffuse + Blinn-Phong specular lit mesh pipeline.
    MESH_LIT,
    /// Unlit vertex-colored and optionally textured mesh or wireframe line pipeline.
    MESH_UNLIT;

    /// Byte stride of each 3D vertex ({@code 4 * 4 * Float.BYTES}).
    public static final int VERTEX_STRIDE_BYTES = 64;
    /// Byte size of the {@code Mesh3dUniforms} constant/uniform buffer ({@code 16 * 4 * Float.BYTES}).
    public static final int UNIFORM_SIZE_BYTES = 256;
    /// Byte size of each unsigned 32-bit index element.
    public static final int INDEX_STRIDE_BYTES = 4;
}
