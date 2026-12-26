package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.Objects;
import java.util.Arrays;

/// Indexed triangles with normalized texture coordinates and straight sRGB colors, red in the low byte.
@NotNullByDefault
@SuppressWarnings("exports")
public final class TriangleMesh {
    /// Vertex data.
    private final float @Unmodifiable [] positions;
    /// Optional normalized texture coordinates.
    private final float @Nullable @Unmodifiable [] uvs;
    /// Optional packed colors.
    private final int @Nullable @Unmodifiable [] colors;
    /// Triangle corner indices.
    private final int @Unmodifiable [] indices;
    /// Optional modulating texture.
    private final @Nullable ImageResourceId textureId;
    /// Filtering.
    private final ImageSampling sampling;
    /// Per-triangle composition.
    private final BlendMode blendMode;
    /// Overall opacity.
    private final float opacity;
    /// Local extent.
    private final Rect bounds;

    /// Snapshots the supplied arrays. Missing colors are opaque white.
    public static TriangleMesh of(float[] positions, float @Nullable [] uvs, int @Nullable [] colors, int[] indices,
                                  @Nullable ImageResourceId textureId, ImageSampling sampling, BlendMode blendMode, float opacity) {
        return new TriangleMesh(positions, uvs, colors, indices, textureId, sampling, blendMode, opacity);
    }

    /// Validates the snapshot before publishing it.
    private TriangleMesh(float[] p, float @Nullable [] uv, int @Nullable [] rgba, int[] triangles,
                         @Nullable ImageResourceId texture, ImageSampling filter, BlendMode mode, float alpha) {
        if (p.length < 6 || p.length % 2 != 0 || triangles.length < 3 || triangles.length % 3 != 0
                || (uv == null ? texture != null : uv.length != p.length)
                || rgba != null && rgba.length != p.length / 2 || !(alpha >= 0 && alpha <= 1))
            throw new IllegalArgumentException("Invalid mesh dimensions or opacity");
        positions = p.clone();
        indices = triangles.clone();
        uvs = uv == null ? null : uv.clone();
        colors = rgba == null ? null : rgba.clone();
        float l = positions[0], r = l, t = positions[1], b = t;
        for (int i = 0; i < positions.length; i += 2) {
            float x = positions[i], y = positions[i+1];
            if (!Float.isFinite(x) || !Float.isFinite(y)) throw new IllegalArgumentException("Invalid vertex");
            l = Math.min(l, x);
            r = Math.max(r, x);
            t = Math.min(t, y);
            b = Math.max(b, y);
        }
        if (uvs != null) for (float v : uvs) if (!Float.isFinite(v)) throw new IllegalArgumentException("Invalid UV");
        for (int i : indices) if (i < 0 || i >= vertexCount()) throw new IllegalArgumentException("Invalid index");
        bounds = new Rect(l, t, r-l, b-t);
        textureId = texture;
        sampling = Objects.requireNonNull(filter);
        blendMode = Objects.requireNonNull(mode);
        opacity = alpha;
    }
    /// Compares recorded content independently of the source arrays.
    @Override public boolean equals(@Nullable Object obj) {
        return this == obj || obj instanceof TriangleMesh other && Float.compare(opacity, other.opacity) == 0
                && sampling == other.sampling && blendMode == other.blendMode && Objects.equals(textureId, other.textureId)
                && Arrays.equals(positions, other.positions) && Arrays.equals(uvs, other.uvs)
                && Arrays.equals(colors, other.colors) && Arrays.equals(indices, other.indices);
    }

    /// Hash of the immutable snapshot.
    @Override public int hashCode() {
        int h = Objects.hash(textureId, sampling, blendMode, opacity);
        h = 31*h + Arrays.hashCode(positions);
        h = 31*h + Arrays.hashCode(uvs);
        h = 31*h + Arrays.hashCode(colors);
        return 31*h + Arrays.hashCode(indices);
    }

    /// Number of vertices.
    public int vertexCount() { return positions.length / 2; }
    /// Number of triangles.
    public int triangleCount() { return indices.length / 3; }
    /// Vertex at a flattened triangle corner.
    public int index(int corner) { return indices[corner]; }
    /// Local abscissa.
    public float x(int i) { return positions[2*i]; }
    /// Local ordinate.
    public float y(int i) { return positions[2*i+1]; }
    /// Horizontal texture coordinate.
    public float u(int i) { return uvs == null ? 0 : uvs[2*i]; }
    /// Vertical texture coordinate.
    public float v(int i) { return uvs == null ? 0 : uvs[2*i+1]; }
    /// Packed straight color.
    public int rgba8(int i) { return colors == null ? -1 : colors[i]; }
    /// Local bounding box.
    public Rect bounds() { return bounds; }
    /// Texture identity.
    public @Nullable ImageResourceId textureId() { return textureId; }
    /// Composition operator.
    public BlendMode blendMode() { return blendMode; }
    /// Texture filtering.
    public ImageSampling sampling() { return sampling; }
    /// Unit opacity.
    public float opacity() { return opacity; }
}
