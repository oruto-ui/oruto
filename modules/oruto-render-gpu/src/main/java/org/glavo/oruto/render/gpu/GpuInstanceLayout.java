package org.glavo.oruto.render.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Native-order four-float4 instances. All lanes are floats, including exact integral flags.
/// Coordinates are global device pixels. Subtract draw uniforms u0 and u1 for the target origin.
/// Box lanes hold xywh, corner radii, paint and (stroke width, ramp V, flags, 0).
/// Shadow lanes hold xywh, radii, (dx, dy, signed blur, spread) and linear premultiplied RGBA.
/// The blur sign bit denotes inset, including negative zero.
/// Strip lanes hold LTRB, (sample offset, pitch, atlas width, flags), paint and (ramp V, glyph ppem or zero, 0, 0).
/// Paint is linear premultiplied RGBA, linear (start.xy, end.xy), or radial (center.xy, rx, ry).
/// Strips sample texture 0 using offset + row * pitch + (pitch == 1 ? 0 : column).
/// Gradients sample texture 1 at ramp V. Repeat and reflect apply before ramp sampling.
/// Image and glyph lanes hold xywh, UV endpoints, tint and (opacity, flags, shearX, shearY).
/// Image edge vectors are (w, shearY) and (shearX, h). Clamp bilinear taps to the source texels.
/// Triangle lanes hold (p0,p1), (p2,uv2), (uv0,uv1), and three raw packed RGBA words plus opacity.
/// Glass lanes hold xywh, radii, premultiplied tint, and (refraction, dispersion, highlight, rim width).
/// Layer and blur lanes hold xywh, UV endpoints, (opacity, dx, dy, flags), and four zeros.
/// Layer mask alpha comes from texture 1 at the same UV as texture 0.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GpuInstanceLayout {
    /// Byte distance between adjacent instances.
    public static final int STRIDE_BYTES = 64;
    /// Box border instead of interior.
    public static final int STROKE = 1;
    /// Linear ramp coordinates.
    public static final int LINEAR = 2;
    /// Elliptical ramp coordinates.
    public static final int RADIAL = 4;
    /// Repeat the ramp.
    public static final int REPEAT = 8;
    /// Mirror alternate ramp periods.
    public static final int REFLECT = 16;
    /// Image samples require premultiplication.
    public static final int STRAIGHT_ALPHA = 1;
    /// Multiply a layer by its clip mask.
    public static final int MASKED = 1;

    /// Constants only.
    private GpuInstanceLayout() {}
}
