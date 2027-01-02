package org.glavo.oruto.scene3d.mesh;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.spi.gpu.GPU3DPipelineKind;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable 3D mesh stored in Oruto's canonical 64-byte vertex format ({@code 16 floats} per vertex:
/// {@code pos(x,y,z,1)}, {@code normal(nx,ny,nz,0)}, {@code uv(u,v,0,0)}, {@code color(r,g,b,a)} in linear RGBA)
/// with 32-bit unsigned indices.
@NotNullByDefault
public final class Mesh3D {
    /// Number of float components per canonical vertex ({@code 64 / 4}).
    public static final int FLOATS_PER_VERTEX = GPU3DPipelineKind.VERTEX_STRIDE_BYTES / Float.BYTES;
    /// Process-wide revision counter for GPU buffer cache keying.
    private static final AtomicLong REVISIONS = new AtomicLong();

    /// Unique revision identifier for this immutable mesh instance.
    private final long revisionId;
    /// Interleaved vertex attributes ({@link #FLOATS_PER_VERTEX} floats per vertex).
    private final float @Unmodifiable [] vertices;
    /// Unsigned 32-bit primitive indices.
    private final int @Unmodifiable [] indices;
    /// Primitive assembly topology.
    private final GPUTopology topology;
    /// Precomputed local-space bounding box.
    private final AABB bounds;
    /// Optional per-vertex tangents ({@code 4 floats} per vertex: {@code tx, ty, tz, handedness}).
    private final float @Nullable [] tangents;
    /// Lazily computed triangle centroids ({@code 3 floats} per triangle).
    private volatile float @Nullable [] triangleCentroids;
    /// Lazily constructed BVH for triangle meshes with at least {@link MeshBVH#MIN_TRIANGLES_FOR_BVH} triangles.
    private volatile @Nullable MeshBVH bvh;

    /// Constructs a validated immutable mesh taking ownership of internal copies.
    private Mesh3D(float[] vertices, int[] indices, GPUTopology topology) {
        this(vertices, indices, topology, null);
    }

    /// Constructs a validated immutable mesh with optional per-vertex tangent sidecar data.
    private Mesh3D(float[] vertices, int[] indices, GPUTopology topology, float @Nullable [] tangents) {
        Objects.requireNonNull(topology);
        if (vertices.length % FLOATS_PER_VERTEX != 0) {
            throw new IllegalArgumentException("Vertex float count must be a multiple of " + FLOATS_PER_VERTEX);
        }
        int vertexCount = vertices.length / FLOATS_PER_VERTEX;
        int stride = topology == GPUTopology.TRIANGLES ? 3 : 2;
        if (indices.length % stride != 0) {
            throw new IllegalArgumentException("Index count must be a multiple of " + stride + " for " + topology);
        }
        for (int idx : indices) {
            if (idx < 0 || idx >= vertexCount) {
                throw new IllegalArgumentException("Index out of bounds: " + idx + " (vertexCount=" + vertexCount + ")");
            }
        }
        if (tangents != null && tangents.length != vertexCount * 4) {
            throw new IllegalArgumentException("Tangent float count must equal vertexCount * 4 (" + (vertexCount * 4) + ")");
        }
        this.revisionId = REVISIONS.incrementAndGet();
        this.vertices = vertices;
        this.indices = indices;
        this.topology = topology;
        this.tangents = tangents;
        AABB box = AABB.EMPTY;
        for (int i = 0; i < vertices.length; i += FLOATS_PER_VERTEX) {
            box = box.include(new Vec3(vertices[i], vertices[i + 1], vertices[i + 2]));
        }
        this.bounds = box;
    }

    /// Creates a new fluent mesh builder for the given topology.
    public static Builder builder(GPUTopology topology) {
        return new Builder(Objects.requireNonNull(topology));
    }

    /// Creates a mesh from defensive copies of raw canonical vertex and index arrays.
    public static Mesh3D ofRaw(float[] vertices, int[] indices, GPUTopology topology) {
        return new Mesh3D(vertices.clone(), indices.clone(), topology);
    }

    /// Unique monotonic ID used by GPU renderers to cache uploaded buffers.
    public long revisionId() { return revisionId; }

    /// Primitive assembly topology.
    public GPUTopology topology() { return topology; }

    /// Local-space axis-aligned bounding box.
    public AABB bounds() { return bounds; }

    /// Number of vertices.
    public int vertexCount() { return vertices.length / FLOATS_PER_VERTEX; }

    /// Number of indices.
    public int indexCount() { return indices.length; }

    /// Byte size of the canonical vertex buffer.
    public long vertexByteSize() { return (long) vertices.length * Float.BYTES; }

    /// Byte size of the uint32 index buffer.
    public long indexByteSize() { return (long) indices.length * Integer.BYTES; }

    /// Reads one float from the canonical vertex buffer without copying.
    public float vertexFloat(int floatIndex) {
        return vertices[floatIndex];
    }

    /// Reads one index value without copying.
    public int indexAt(int i) {
        return indices[i];
    }

    /// Returns a defensive copy of the canonical vertex buffer.
    public float[] vertexData() {
        return vertices.clone();
    }

    /// Returns a defensive copy of the index buffer.
    public int[] indices() {
        return indices.clone();
    }

    /// Bulk-copies all canonical vertices into {@code dst} at {@code byteOffset}.
    public void copyVerticesTo(MemorySegment dst, long byteOffset) {
        if (vertices.length == 0) return;
        MemorySegment.copy(vertices, 0, dst, ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset, vertices.length);
    }

    /// Bulk-copies all uint32 indices into {@code dst} at {@code byteOffset}.
    public void copyIndicesTo(MemorySegment dst, long byteOffset) {
        if (indices.length == 0) return;
        MemorySegment.copy(indices, 0, dst, ValueLayout.JAVA_INT_UNALIGNED, byteOffset, indices.length);
    }

    /// Returns {@code true} when per-vertex tangents have been computed or supplied.
    public boolean hasTangents() {
        return tangents != null;
    }

    /// Returns a new immutable mesh attaching a defensive copy of explicit per-vertex tangents
    /// ({@code vertexCount() * 4} floats: {@code tx, ty, tz, handedness}).
    ///
    /// Canonical 64-byte vertex data, indices, and topology are preserved unchanged.
    ///
    /// @throws IllegalArgumentException if {@code tangents4.length != vertexCount() * 4}
    public Mesh3D withTangents(float[] tangents4) {
        Objects.requireNonNull(tangents4, "tangents4");
        return new Mesh3D(vertices.clone(), indices.clone(), topology, tangents4.clone());
    }

    /// Returns a defensive copy of the optional per-vertex tangent sidecar array ({@code 4 floats} per vertex:
    /// {@code tx, ty, tz, handedness}), or {@code null} when tangents have not been computed.
    public float @Nullable [] rawTangents() {
        return tangents != null ? tangents.clone() : null;
    }

    /// Returns the tangent vector and handedness ({@code +1} or {@code -1}) for {@code vertexIndex}.
    ///
    /// @throws IllegalStateException if tangents have not been computed
    public Vec4 tangentAt(int vertexIndex) {
        float @Nullable [] t = tangents;
        if (t == null) {
            throw new IllegalStateException("Mesh3D does not have computed tangents; call computeTangents() first");
        }
        int base = Objects.checkIndex(vertexIndex, vertexCount()) * 4;
        return new Vec4(t[base], t[base + 1], t[base + 2], t[base + 3]);
    }

    /// Bulk-copies all per-vertex tangents ({@code vertexCount * 16} bytes) into {@code dst} at {@code byteOffset}.
    ///
    /// @throws IllegalStateException if tangents have not been computed
    public void copyTangentsTo(MemorySegment dst, long byteOffset) {
        float @Nullable [] t = tangents;
        if (t == null) {
            throw new IllegalStateException("Mesh3D does not have computed tangents; call computeTangents() first");
        }
        if (t.length == 0) return;
        MemorySegment.copy(t, 0, dst, ValueLayout.JAVA_FLOAT_UNALIGNED, byteOffset, t.length);
    }

    /// Returns a defensive copy of lazily computed triangle centroids ({@code 3 floats} per triangle).
    /// Returns an empty array for non-triangle or empty meshes.
    public float[] triangleCentroids3() {
        return triangleCentroidsRaw().clone();
    }

    /// Returns the lazily cached triangle centroids array without copying for internal immutable consumers.
    float[] triangleCentroidsRaw() {
        float @Nullable [] cached = triangleCentroids;
        if (cached != null) return cached;
        if (topology != GPUTopology.TRIANGLES || indices.length == 0) {
            float[] empty = new float[0];
            triangleCentroids = empty;
            return empty;
        }
        int triCount = indices.length / 3;
        float[] centroids = new float[triCount * 3];
        float inv3 = 1f / 3f;
        for (int t = 0; t < triCount; t++) {
            int idx = t * 3;
            int o0 = indices[idx] * FLOATS_PER_VERTEX;
            int o1 = indices[idx + 1] * FLOATS_PER_VERTEX;
            int o2 = indices[idx + 2] * FLOATS_PER_VERTEX;
            int co = t * 3;
            centroids[co] = (vertices[o0] + vertices[o1] + vertices[o2]) * inv3;
            centroids[co + 1] = (vertices[o0 + 1] + vertices[o1 + 1] + vertices[o2 + 1]) * inv3;
            centroids[co + 2] = (vertices[o0 + 2] + vertices[o1 + 2] + vertices[o2 + 2]) * inv3;
        }
        triangleCentroids = centroids;
        return centroids;
    }

    /// Lazily builds and caches a {@link MeshBVH} for triangle meshes with at least
    /// {@link MeshBVH#MIN_TRIANGLES_FOR_BVH} triangles; returns {@code null} for smaller or non-triangle meshes.
    public @Nullable MeshBVH bvh() {
        if (topology != GPUTopology.TRIANGLES || indices.length / 3 < MeshBVH.MIN_TRIANGLES_FOR_BVH) {
            return null;
        }
        @Nullable MeshBVH cached = bvh;
        if (cached == null) {
            cached = MeshBVH.build(this);
            bvh = cached;
        }
        return cached;
    }

    /// Returns a new immutable mesh with recomputed flat (unshared per-triangle) or smooth (area-weighted) normals.
    ///
    /// Tangent sidecar data is cleared on the returned mesh because vertex normals change.
    public Mesh3D withComputedNormals(boolean smooth) {
        if (topology != GPUTopology.TRIANGLES || indices.length == 0) {
            return new Mesh3D(vertices.clone(), indices.clone(), topology, null);
        }
        if (!smooth) {
            int idxCount = indices.length;
            float[] flatVerts = new float[idxCount * FLOATS_PER_VERTEX];
            int[] flatIdx = new int[idxCount];
            for (int t = 0; t < idxCount; t += 3) {
                int i0 = indices[t] * FLOATS_PER_VERTEX;
                int i1 = indices[t + 1] * FLOATS_PER_VERTEX;
                int i2 = indices[t + 2] * FLOATS_PER_VERTEX;
                Vec3 p0 = new Vec3(vertices[i0], vertices[i0 + 1], vertices[i0 + 2]);
                Vec3 p1 = new Vec3(vertices[i1], vertices[i1 + 1], vertices[i1 + 2]);
                Vec3 p2 = new Vec3(vertices[i2], vertices[i2 + 1], vertices[i2 + 2]);
                Vec3 n = p1.sub(p0).cross(p2.sub(p0)).normalized();
                if (n.lengthSquared() < 0.5f) n = Vec3.UNIT_Y;
                int[] srcOffsets = {i0, i1, i2};
                for (int k = 0; k < 3; k++) {
                    int dst = (t + k) * FLOATS_PER_VERTEX;
                    System.arraycopy(vertices, srcOffsets[k], flatVerts, dst, FLOATS_PER_VERTEX);
                    flatVerts[dst + 4] = n.x();
                    flatVerts[dst + 5] = n.y();
                    flatVerts[dst + 6] = n.z();
                    flatVerts[dst + 7] = 0f;
                    flatIdx[t + k] = t + k;
                }
            }
            return new Mesh3D(flatVerts, flatIdx, topology, null);
        }

        float[] nextVerts = vertices.clone();
        int count = vertexCount();
        float[] accX = new float[count];
        float[] accY = new float[count];
        float[] accZ = new float[count];
        for (int t = 0; t < indices.length; t += 3) {
            int a = indices[t], b = indices[t + 1], c = indices[t + 2];
            int oa = a * FLOATS_PER_VERTEX, ob = b * FLOATS_PER_VERTEX, oc = c * FLOATS_PER_VERTEX;
            float e1x = nextVerts[ob] - nextVerts[oa];
            float e1y = nextVerts[ob + 1] - nextVerts[oa + 1];
            float e1z = nextVerts[ob + 2] - nextVerts[oa + 2];
            float e2x = nextVerts[oc] - nextVerts[oa];
            float e2y = nextVerts[oc + 1] - nextVerts[oa + 1];
            float e2z = nextVerts[oc + 2] - nextVerts[oa + 2];
            float nx = e1y * e2z - e1z * e2y;
            float ny = e1z * e2x - e1x * e2z;
            float nz = e1x * e2y - e1y * e2x;
            accX[a] += nx; accY[a] += ny; accZ[a] += nz;
            accX[b] += nx; accY[b] += ny; accZ[b] += nz;
            accX[c] += nx; accY[c] += ny; accZ[c] += nz;
        }
        for (int i = 0; i < count; i++) {
            int o = i * FLOATS_PER_VERTEX;
            Vec3 n = new Vec3(accX[i], accY[i], accZ[i]).normalized();
            if (n.lengthSquared() < 0.5f) n = Vec3.UNIT_Y;
            nextVerts[o + 4] = n.x();
            nextVerts[o + 5] = n.y();
            nextVerts[o + 6] = n.z();
            nextVerts[o + 7] = 0f;
        }
        return new Mesh3D(nextVerts, indices.clone(), topology, null);
    }

    /// Returns a new immutable mesh with MikkTSpace-compatible per-vertex tangents stored as a sidecar
    /// {@code float[vertexCount * 4]} array ({@code tx, ty, tz, handedness}) where the tangent is Gram-Schmidt
    /// orthogonalized against the vertex normal and {@code handedness} is {@code sign(dot(cross(N, T), B))}.
    ///
    /// Canonical 64-byte vertex data is left unchanged.
    ///
    /// @throws IllegalArgumentException if {@link #topology()} is not {@link GPUTopology#TRIANGLES}
    public Mesh3D computeTangents() {
        if (topology != GPUTopology.TRIANGLES) {
            throw new IllegalArgumentException("computeTangents requires TRIANGLES topology, got " + topology);
        }
        int vCount = vertexCount();
        float[] tan1X = new float[vCount];
        float[] tan1Y = new float[vCount];
        float[] tan1Z = new float[vCount];
        float[] tan2X = new float[vCount];
        float[] tan2Y = new float[vCount];
        float[] tan2Z = new float[vCount];

        for (int t = 0; t < indices.length; t += 3) {
            int i0 = indices[t];
            int i1 = indices[t + 1];
            int i2 = indices[t + 2];
            int o0 = i0 * FLOATS_PER_VERTEX;
            int o1 = i1 * FLOATS_PER_VERTEX;
            int o2 = i2 * FLOATS_PER_VERTEX;

            float e1x = vertices[o1] - vertices[o0];
            float e1y = vertices[o1 + 1] - vertices[o0 + 1];
            float e1z = vertices[o1 + 2] - vertices[o0 + 2];
            float e2x = vertices[o2] - vertices[o0];
            float e2y = vertices[o2 + 1] - vertices[o0 + 1];
            float e2z = vertices[o2 + 2] - vertices[o0 + 2];

            float du1 = vertices[o1 + 8] - vertices[o0 + 8];
            float dv1 = vertices[o1 + 9] - vertices[o0 + 9];
            float du2 = vertices[o2 + 8] - vertices[o0 + 8];
            float dv2 = vertices[o2 + 9] - vertices[o0 + 9];

            float det = du1 * dv2 - du2 * dv1;
            if (Math.abs(det) < 1e-8f || !Float.isFinite(det)) continue;
            float r = 1f / det;

            float sx = (dv2 * e1x - dv1 * e2x) * r;
            float sy = (dv2 * e1y - dv1 * e2y) * r;
            float sz = (dv2 * e1z - dv1 * e2z) * r;

            float tx = (du1 * e2x - du2 * e1x) * r;
            float ty = (du1 * e2y - du2 * e1y) * r;
            float tz = (du1 * e2z - du2 * e1z) * r;

            tan1X[i0] += sx; tan1Y[i0] += sy; tan1Z[i0] += sz;
            tan1X[i1] += sx; tan1Y[i1] += sy; tan1Z[i1] += sz;
            tan1X[i2] += sx; tan1Y[i2] += sy; tan1Z[i2] += sz;

            tan2X[i0] += tx; tan2Y[i0] += ty; tan2Z[i0] += tz;
            tan2X[i1] += tx; tan2Y[i1] += ty; tan2Z[i1] += tz;
            tan2X[i2] += tx; tan2Y[i2] += ty; tan2Z[i2] += tz;
        }

        float[] out = new float[vCount * 4];
        for (int i = 0; i < vCount; i++) {
            int vo = i * FLOATS_PER_VERTEX;
            Vec3 n = new Vec3(vertices[vo + 4], vertices[vo + 5], vertices[vo + 6]).normalized();
            if (n.lengthSquared() < 0.5f) n = Vec3.UNIT_Y;

            Vec3 t = new Vec3(tan1X[i], tan1Y[i], tan1Z[i]);
            Vec3 ortho = t.sub(n.scale(n.dot(t))).normalized();
            if (ortho.lengthSquared() < 0.5f) {
                Vec3 ref = Math.abs(n.y()) < 0.9f ? Vec3.UNIT_Y : Vec3.UNIT_X;
                ortho = ref.cross(n).normalized();
            }

            Vec3 b = new Vec3(tan2X[i], tan2Y[i], tan2Z[i]);
            float handedness = n.cross(ortho).dot(b) < 0f ? -1f : 1f;

            int to = i * 4;
            out[to] = ortho.x();
            out[to + 1] = ortho.y();
            out[to + 2] = ortho.z();
            out[to + 3] = handedness;
        }
        return new Mesh3D(vertices.clone(), indices.clone(), topology, out);
    }

    /// Mutable builder producing immutable {@link Mesh3D} instances.
    @NotNullByDefault
    public static final class Builder {
        /// Output primitive topology.
        private final GPUTopology topology;
        /// Growing interleaved vertex array.
        private float[] vertices = new float[FLOATS_PER_VERTEX * 16];
        /// Number of written floats in {@link #vertices}.
        private int floatCount;
        /// Growing index array.
        private int[] indices = new int[48];
        /// Number of written indices in {@link #indices}.
        private int indexCount;

        /// Starts a builder for {@code topology}.
        private Builder(GPUTopology topology) {
            this.topology = topology;
        }

        /// Ensures capacity for at least one additional vertex.
        private void ensureVertexCapacity(int extraFloats) {
            if (floatCount + extraFloats <= vertices.length) return;
            vertices = Arrays.copyOf(vertices, Math.max(vertices.length * 2, floatCount + extraFloats));
        }

        /// Ensures capacity for additional indices.
        private void ensureIndexCapacity(int extra) {
            if (indexCount + extra <= indices.length) return;
            indices = Arrays.copyOf(indices, Math.max(indices.length * 2, indexCount + extra));
        }

        /// Appends a vertex, converting {@code color} to linear sRGB automatically. Returns its vertex index.
        public int vertex(Vec3 pos, Vec3 normal, float u, float v, Color color) {
            ensureVertexCapacity(FLOATS_PER_VERTEX);
            Color lin = color.toLinearSRGB();
            int base = floatCount;
            vertices[base] = pos.x();
            vertices[base + 1] = pos.y();
            vertices[base + 2] = pos.z();
            vertices[base + 3] = 1f;
            vertices[base + 4] = normal.x();
            vertices[base + 5] = normal.y();
            vertices[base + 6] = normal.z();
            vertices[base + 7] = 0f;
            vertices[base + 8] = u;
            vertices[base + 9] = v;
            vertices[base + 10] = 0f;
            vertices[base + 11] = 0f;
            vertices[base + 12] = lin.c0();
            vertices[base + 13] = lin.c1();
            vertices[base + 14] = lin.c2();
            vertices[base + 15] = lin.alpha();
            floatCount += FLOATS_PER_VERTEX;
            return base / FLOATS_PER_VERTEX;
        }

        /// Appends a counter-clockwise triangle.
        public Builder triangle(int i0, int i1, int i2) {
            if (topology != GPUTopology.TRIANGLES) {
                throw new IllegalStateException("Cannot add triangle to " + topology);
            }
            ensureIndexCapacity(3);
            indices[indexCount++] = i0;
            indices[indexCount++] = i1;
            indices[indexCount++] = i2;
            return this;
        }

        /// Appends a counter-clockwise quad split into two triangles {@code (i0,i1,i2)} and {@code (i0,i2,i3)}.
        public Builder quad(int i0, int i1, int i2, int i3) {
            return triangle(i0, i1, i2).triangle(i0, i2, i3);
        }

        /// Appends a line segment between two vertex indices.
        public Builder line(int i0, int i1) {
            if (topology != GPUTopology.LINES) {
                throw new IllegalStateException("Cannot add line to " + topology);
            }
            ensureIndexCapacity(2);
            indices[indexCount++] = i0;
            indices[indexCount++] = i1;
            return this;
        }

        /// Returns current vertex count.
        public int vertexCount() {
            return floatCount / FLOATS_PER_VERTEX;
        }

        /// Replaces vertices with duplicated per-triangle vertices carrying exact flat face normals.
        public Builder recomputeFlatNormals() {
            if (topology != GPUTopology.TRIANGLES) return this;
            float[] flatVerts = new float[indexCount * FLOATS_PER_VERTEX];
            int[] flatIdx = new int[indexCount];
            for (int t = 0; t < indexCount; t += 3) {
                int i0 = indices[t] * FLOATS_PER_VERTEX;
                int i1 = indices[t + 1] * FLOATS_PER_VERTEX;
                int i2 = indices[t + 2] * FLOATS_PER_VERTEX;
                Vec3 p0 = new Vec3(vertices[i0], vertices[i0 + 1], vertices[i0 + 2]);
                Vec3 p1 = new Vec3(vertices[i1], vertices[i1 + 1], vertices[i1 + 2]);
                Vec3 p2 = new Vec3(vertices[i2], vertices[i2 + 1], vertices[i2 + 2]);
                Vec3 n = p1.sub(p0).cross(p2.sub(p0)).normalized();
                if (n.lengthSquared() < 0.5f) n = Vec3.UNIT_Y;
                int[] srcOffsets = {i0, i1, i2};
                for (int k = 0; k < 3; k++) {
                    int dst = (t + k) * FLOATS_PER_VERTEX;
                    System.arraycopy(vertices, srcOffsets[k], flatVerts, dst, FLOATS_PER_VERTEX);
                    flatVerts[dst + 4] = n.x();
                    flatVerts[dst + 5] = n.y();
                    flatVerts[dst + 6] = n.z();
                    flatVerts[dst + 7] = 0f;
                    flatIdx[t + k] = t + k;
                }
            }
            vertices = flatVerts;
            floatCount = flatVerts.length;
            indices = flatIdx;
            return this;
        }

        /// Computes area-weighted smooth vertex normals from indexed triangle faces.
        public Builder recomputeSmoothNormals() {
            if (topology != GPUTopology.TRIANGLES) return this;
            int count = vertexCount();
            float[] accX = new float[count];
            float[] accY = new float[count];
            float[] accZ = new float[count];
            for (int t = 0; t < indexCount; t += 3) {
                int a = indices[t], b = indices[t + 1], c = indices[t + 2];
                int oa = a * FLOATS_PER_VERTEX, ob = b * FLOATS_PER_VERTEX, oc = c * FLOATS_PER_VERTEX;
                float e1x = vertices[ob] - vertices[oa];
                float e1y = vertices[ob + 1] - vertices[oa + 1];
                float e1z = vertices[ob + 2] - vertices[oa + 2];
                float e2x = vertices[oc] - vertices[oa];
                float e2y = vertices[oc + 1] - vertices[oa + 1];
                float e2z = vertices[oc + 2] - vertices[oa + 2];
                float nx = e1y * e2z - e1z * e2y;
                float ny = e1z * e2x - e1x * e2z;
                float nz = e1x * e2y - e1y * e2x;
                accX[a] += nx; accY[a] += ny; accZ[a] += nz;
                accX[b] += nx; accY[b] += ny; accZ[b] += nz;
                accX[c] += nx; accY[c] += ny; accZ[c] += nz;
            }
            for (int i = 0; i < count; i++) {
                int o = i * FLOATS_PER_VERTEX;
                Vec3 n = new Vec3(accX[i], accY[i], accZ[i]).normalized();
                if (n.lengthSquared() < 0.5f) n = Vec3.UNIT_Y;
                vertices[o + 4] = n.x();
                vertices[o + 5] = n.y();
                vertices[o + 6] = n.z();
                vertices[o + 7] = 0f;
            }
            return this;
        }

        /// Builds an immutable {@link Mesh3D}.
        public Mesh3D build() {
            return new Mesh3D(Arrays.copyOf(vertices, floatCount), Arrays.copyOf(indices, indexCount), topology);
        }
    }
}
