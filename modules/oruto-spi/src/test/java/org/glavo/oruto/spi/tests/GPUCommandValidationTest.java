package org.glavo.oruto.spi.tests;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.spi.gpu.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.glavo.oruto.spi.gpu.GPUCommandValidation.*;
import static org.junit.jupiter.api.Assertions.*;

/// Device-independent checks for draw and transfer boundaries.
@NotNullByDefault
final class GPUCommandValidationTest {
    /// Buffer extent without driver allocation.
    @NotNullByDefault
    private record Buffer(long byteSize) implements GPUBuffer {
        /// No driver bindings are required.
        @Override public int usageMask() { return 0; }

        /// No storage is allocated.
        @Override public void upload(MemorySegment source, long from, long to, long length) {
            throw new UnsupportedOperationException();
        }

        /// No resources to release.
        @Override public void close() {}
    }

    /// Four-byte texel target with arbitrary dimensions.
    @NotNullByDefault
    private record Texture(int width, int height) implements GPUTexture {
        /// Uses uncompressed four-byte pixels.
        @Override public GPUTextureFormat format() { return GPUTextureFormat.RGBA8_UNORM; }

        /// Allows rendering to this target.
        @Override public int usageMask() { return GPUTextureUsage.RENDER_TARGET.mask(); }

        /// No storage is allocated.
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment data, int stride) {
            throw new UnsupportedOperationException();
        }

        /// No resources to release.
        @Override public void close() {}
    }

    /// Indexed draws may reuse a smaller pool of vertices, but every index and uniform must fit.
    @Test void indexedMesh() {
        var vertices = new Buffer(16 + 4 * 64);
        var indices = new Buffer(4 + 6 * 4);
        var uniforms = new Buffer(8 + 256);
        assertEquals(256L, validate3DMeshBounds(vertices, 16, 6, indices, 4, 6, uniforms, 8));
        assertEquals(0L, validate3DMeshBounds(vertices, 16, 6, indices, 28, 0, uniforms, 8));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, 16, 6, indices, 5, 6, uniforms, 8));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, 16, 6, indices, 4, Integer.MAX_VALUE, uniforms, 8));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, 16, 6, indices, 4, 6, uniforms, 9));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, 273, 6, indices, 4, 6, uniforms, 8));
    }

    /// Without an index buffer, the entire contiguous vertex span must be addressable.
    @Test void nonIndexedMesh() {
        var vertices = new Buffer(8 + 3 * 64);
        var uniforms = new Buffer(256);
        assertEquals(192L, validate3DMeshBounds(vertices, 8, 3, null, 0, 0, uniforms, 0));
        assertEquals(0L, validate3DMeshBounds(vertices, 200, 0, null, 0, 0, uniforms, 0));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, 9, 3, null, 0, 0, uniforms, 0));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, 0, Integer.MAX_VALUE, null, 0, 0, uniforms, 0));
        assertThrows(IllegalArgumentException.class,
                () -> validate3DMeshBounds(vertices, -1, 1, null, 0, 0, uniforms, 0));
    }

    /// Exact edges are allowed on both axes.
    @Test void viewport() {
        var target = new Texture(32, 16);
        validateViewport(target, new GPUViewport(12, 6, 20, 10));
        assertThrows(IllegalArgumentException.class, () -> validateViewport(target, new GPUViewport(13, 6, 20, 10)));
        assertThrows(IllegalArgumentException.class, () -> validateViewport(target, new GPUViewport(12, 7, 20, 10)));
    }

    /// Scissor clamping handles negative origins, oversized extents, overflow, and disjoint rects.
    @Test void scissorClamping() {
        int[] out = new int[4];
        assertTrue(clampScissor(-5, -3, 20, 10, 32, 16, out));
        assertArrayEquals(new int[]{0, 0, 15, 7}, out);

        assertTrue(clampScissor(20, 10, 50, 50, 32, 16, out));
        assertArrayEquals(new int[]{20, 10, 12, 6}, out);

        assertTrue(clampScissor(4, 2, Integer.MAX_VALUE, Integer.MAX_VALUE, 32, 16, out));
        assertArrayEquals(new int[]{4, 2, 28, 14}, out);

        assertFalse(clampScissor(32, 0, 10, 10, 32, 16, out));
        assertArrayEquals(new int[]{0, 0, 0, 0}, out);

        assertFalse(clampScissor(-20, 0, 10, 10, 32, 16, out));
        assertArrayEquals(new int[]{0, 0, 0, 0}, out);

        assertFalse(clampScissor(0, 0, 0, 10, 32, 16, out));
        assertFalse(clampScissor(0, 0, 10, -1, 32, 16, out));
    }

    /// The stride covers a complete row, but the last row need not include trailing padding.
    @Test void textureRegion() {
        var target = new Texture(4, 3);
        var bytes = MemorySegment.ofArray(new byte[20]);
        assertEquals(8, validateTextureRegion(target, 2, 1, 2, 2, bytes, 12));
        assertThrows(IllegalArgumentException.class,
                () -> validateTextureRegion(target, 2, 1, 2, 2, bytes.asSlice(0, 19), 12));
        assertThrows(IllegalArgumentException.class, () -> validateTextureRegion(target, 0, 0, 2, 2, bytes, 7));
        assertThrows(IllegalArgumentException.class, () -> validateTextureRegion(target, 3, 0, 2, 2, bytes, 12));
        assertThrows(IllegalArgumentException.class, () -> validateTextureRegion(target, 0, 2, 2, 2, bytes, 12));
        assertThrows(IllegalArgumentException.class, () -> validateTextureRegion(target, 0, 0, 0, 1, bytes, 12));
        assertThrows(IllegalArgumentException.class, () -> validateTextureRegion(
                new Texture(1 << 30, 1), 0, 0, 1 << 30, 1, bytes, Integer.MAX_VALUE));
    }

    /// Only textured premultiplied triangle meshes need the extra sRGB shader mode.
    @Test void texturedMeshBlend() {
        var mesh = GPUPipelineKind.TRIANGLE_MESH;
        var source = new Texture(1, 1);
        assertEquals(5, resolveSRGBBlend(mesh, GPUBlendState.SRC_OVER_PREMULTIPLIED, source));
        assertEquals(0, resolveSRGBBlend(mesh, GPUBlendState.SRC_OVER_PREMULTIPLIED, null));
        assertEquals(0, resolveSRGBBlend(mesh, GPUBlendState.SRC, source));
        assertEquals(-1, resolveSRGBBlend(mesh, GPUBlendState.CLEAR, source));
        assertEquals(1, resolveSRGBBlend(mesh, GPUBlendState.MULTIPLY, source));
    }
}
