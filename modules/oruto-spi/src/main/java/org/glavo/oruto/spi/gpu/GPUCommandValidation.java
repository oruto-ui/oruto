package org.glavo.oruto.spi.gpu;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared validation and packing helpers reused across GPU command-encoder implementations.
@NotNullByDefault
public final class GPUCommandValidation {
    /// Fixed byte stride of Oruto's 2D instanced quad record.
    public static final int INSTANCE_STRIDE_BYTES = 64;
    /// Fixed byte stride of Oruto's 3D mesh vertex record.
    public static final int VERTEX_3D_STRIDE_BYTES = GPU3DPipelineKind.VERTEX_STRIDE_BYTES;
    /// Fixed byte size of the 2D `FrameUniforms` uniform buffer slice.
    public static final int FRAME_UNIFORMS_BYTES = 32;

    /// Static validation utilities only.
    private GPUCommandValidation() {}

    /// Verifies that a 2D draw call runs outside a 3D pass and addresses a valid 64-byte instance range.
    public static void validateInstanceSpan(boolean in3dPass, long bufferByteSize, int offset, int count, int stride) {
        if (in3dPass) throw new IllegalStateException("Cannot draw 2D inside a 3D pass");
        if (stride != INSTANCE_STRIDE_BYTES || offset < 0 || count < 0
                || (long) offset + (long) count * stride > bufferByteSize) {
            throw new IllegalArgumentException("Invalid instance span");
        }
    }

    /// Computes the shader-side blend-mode code and enforces isolated-layer usage for advanced blend modes.
    public static int resolveAdvancedBlend(GPUPipelineKind pipeline, GPUBlendState blend) {
        int advanced = switch (blend) {
            case MULTIPLY -> 1;
            case OVERLAY -> 2;
            case DARKEN -> 3;
            case LIGHTEN -> 4;
            default -> 0;
        };
        if (advanced != 0 && pipeline != GPUPipelineKind.LAYER_COMPOSITE && pipeline != GPUPipelineKind.TRIANGLE_MESH) {
            throw new UnsupportedOperationException("Advanced blending requires an isolated layer");
        }
        if ((pipeline == GPUPipelineKind.LAYER_COMPOSITE || pipeline == GPUPipelineKind.TRIANGLE_MESH)
                && blend == GPUBlendState.CLEAR) {
            return -1;
        }
        return advanced;
    }

    /// Computes the effective fixed-function blend state after lowering isolated `CLEAR` to `DST_OUT`.
    public static GPUBlendState effectiveBlend(GPUPipelineKind pipeline, GPUBlendState blend) {
        return (pipeline == GPUPipelineKind.LAYER_COMPOSITE || pipeline == GPUPipelineKind.TRIANGLE_MESH)
                && blend == GPUBlendState.CLEAR
                ? GPUBlendState.DST_OUT
                : blend;
    }

    /// Resolves shader blending on backends where fixed-function sRGB blending can quantize textured meshes.
    /// A positive code requires a backdrop and source replacement instead of fixed-function blending.
    public static int resolveSRGBBlend(GPUPipelineKind pipeline, GPUBlendState blend, @Nullable GPUTexture source) {
        if (pipeline == GPUPipelineKind.TRIANGLE_MESH && source != null
                && blend == GPUBlendState.SRC_OVER_PREMULTIPLIED) {
            return 5;
        }
        return resolveAdvancedBlend(pipeline, blend);
    }

    /// Computes shared sampling flags for 2D instanced draws.
    public static int computeSamplingFlags(
            GPUPipelineKind pipeline,
            @Nullable GPUTexture source,
            GPUFilterMode filter0,
            float u3
    ) {
        int sampling = filter0 == GPUFilterMode.LINEAR ? 1 : 0;
        if (pipeline == GPUPipelineKind.TRIANGLE_MESH && source != null) {
            sampling |= 4 | ((int) u3 & 8);
        }
        if (source != null) {
            if (source.format() == GPUTextureFormat.RGBA16_FLOAT
                    || source.format() == GPUTextureFormat.RGB10A2_UNORM
                    || (source.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) != 0) {
                sampling += 2;
            }
            if (pipeline == GPUPipelineKind.GLYPH_QUAD && source.format() == GPUTextureFormat.R8_UNORM) {
                sampling += 4;
            }
        }
        return sampling;
    }

    /// Packs the 32-byte `FrameUniforms` block into {@code dest} at {@code baseOffset}.
    public static void packFrameUniforms(
            MemorySegment dest,
            long baseOffset,
            float u0,
            float u1,
            int advanced,
            int sampling,
            float viewportWidth,
            float viewportHeight
    ) {
        dest.set(ValueLayout.JAVA_FLOAT_UNALIGNED, baseOffset, u0);
        dest.set(ValueLayout.JAVA_FLOAT_UNALIGNED, baseOffset + 4L, u1);
        dest.set(ValueLayout.JAVA_FLOAT_UNALIGNED, baseOffset + 8L, advanced);
        dest.set(ValueLayout.JAVA_FLOAT_UNALIGNED, baseOffset + 12L, sampling);
        dest.set(ValueLayout.JAVA_FLOAT_UNALIGNED, baseOffset + 16L, viewportWidth);
        dest.set(ValueLayout.JAVA_FLOAT_UNALIGNED, baseOffset + 20L, viewportHeight);
        dest.set(ValueLayout.JAVA_LONG_UNALIGNED, baseOffset + 24L, 0L);
    }

    /// Requires the viewport to fit entirely within the target.
    public static void validateViewport(GPUTexture target, GPUViewport viewport) {
        if (viewport.x() + viewport.width() > target.width()
                || viewport.y() + viewport.height() > target.height()) {
            throw new IllegalArgumentException("Viewport exceeds render target");
        }
    }

    /// Clamps a half-open scissor rectangle to {@code [0, targetWidth) x [0, targetHeight)} without allocation.
    /// Writes clamped {@code x, y, width, height} into {@code out[0..3]} and returns {@code true} when non-empty.
    /// Returns {@code false} (writing all zeros) when the clamped rectangle is empty or outside the target.
    public static boolean clampScissor(int x, int y, int width, int height,
                                       int targetWidth, int targetHeight, int[] out) {
        if (width <= 0 || height <= 0 || targetWidth <= 0 || targetHeight <= 0) {
            out[0] = out[1] = out[2] = out[3] = 0;
            return false;
        }
        long x0 = Math.max(0L, x);
        long y0 = Math.max(0L, y);
        long x1 = Math.min(targetWidth, (long) x + width);
        long y1 = Math.min(targetHeight, (long) y + height);
        if (x1 <= x0 || y1 <= y0) {
            out[0] = out[1] = out[2] = out[3] = 0;
            return false;
        }
        out[0] = (int) x0;
        out[1] = (int) y0;
        out[2] = (int) (x1 - x0);
        out[3] = (int) (y1 - y0);
        return true;
    }

    /// Validates upload or readback bounds and returns the number of bytes per unpadded row.
    /// Padding after the final row is optional.
    public static int validateTextureRegion(GPUTexture texture, int x, int y, int width, int height,
                                            MemorySegment data, int rowStrideBytes) {
        long row = (long) width * texture.format().bytesPerPixel();
        if (x < 0 || y < 0 || width <= 0 || height <= 0
                || x > texture.width() - width || y > texture.height() - height
                || rowStrideBytes < row || data.byteSize() < (height - 1L) * rowStrideBytes + row) {
            throw new IllegalArgumentException("Invalid texture region or stride");
        }
        return (int) row;
    }

    /// Validates color/depth attachment pairing before beginning a 3D depth pass.
    public static void validate3DPassAttachments(GPUTexture colorTarget, GPUTexture depthTarget) {
        if (depthTarget.format() != GPUTextureFormat.DEPTH32_FLOAT) {
            throw new IllegalArgumentException("Depth attachment must be DEPTH32_FLOAT");
        }
        if ((colorTarget.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) == 0
                || (depthTarget.usageMask() & GPUTextureUsage.DEPTH_ATTACHMENT.mask()) == 0) {
            throw new IllegalArgumentException("Attachments missing RENDER_TARGET or DEPTH_ATTACHMENT usage");
        }
        if (colorTarget.width() != depthTarget.width() || colorTarget.height() != depthTarget.height()) {
            throw new IllegalArgumentException("Color and depth attachment dimensions must match");
        }
    }

    /// Validates a draw and returns the vertex bytes to stage, or zero for an empty draw.
    /// Indexed draws can reference any vertex after the offset. Non-indexed draws ignore the index arguments.
    public static long validate3DMeshBounds(
            GPUBuffer vertices, int vertexOffset, int vertexCount,
            @Nullable GPUBuffer indices, int indexOffset, int indexCount,
            GPUBuffer uniforms, int uniformOffset
    ) {
        long vertexBytes = vertices.byteSize();
        validate3DMeshBounds(vertexBytes, vertexOffset, vertexCount,
                indices == null ? 0 : indices.byteSize(), indices == null ? 0 : indexOffset,
                indices == null ? 0 : indexCount, uniforms.byteSize(), uniformOffset, GPU3DPipelineKind.UNIFORM_SIZE_BYTES);
        if (indices == null) return (long) vertexCount * VERTEX_3D_STRIDE_BYTES;
        return indexCount == 0 ? 0 : vertexBytes - vertexOffset;
    }

    /// Validates mesh byte ranges. A zero index buffer size denotes a non-indexed draw.
    /// An indexed draw requires a valid vertex start, independently of the number of indices.
    public static void validate3DMeshBounds(
            long vertexByteSize,
            int vertexOffset,
            int vertexCount,
            long indexByteSize,
            int indexOffset,
            int indexCount,
            long uniformByteSize,
            int uniformOffset,
            int uniformBytes
    ) {
        long requiredVertices = indexByteSize == 0 ? vertexCount : (indexCount == 0 ? 0 : 1);
        if (vertexOffset < 0 || vertexCount < 0
                || vertexOffset + requiredVertices * VERTEX_3D_STRIDE_BYTES > vertexByteSize) {
            throw new IllegalArgumentException("Invalid 3D vertex span");
        }
        if (indexOffset < 0 || indexCount < 0
                || indexOffset + (long) indexCount * GPU3DPipelineKind.INDEX_STRIDE_BYTES > indexByteSize) {
            throw new IllegalArgumentException("Invalid 3D index span");
        }
        if (uniformBytes < 0 || uniformOffset < 0 || (long) uniformOffset + uniformBytes > uniformByteSize) {
            throw new IllegalArgumentException("Invalid 3D uniform span");
        }
    }
}
