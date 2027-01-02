package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene.raster.RasterWorkers;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshSortState;
import org.glavo.oruto.spi.gpu.GPUCompareOp;
import org.glavo.oruto.spi.gpu.GPUDepthState;
import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pure-Java software Z-buffer rasterizer matching {@code Oruto3DShaders}'s canonical {@code [0, 1]} clip depth,
/// CCW front-face culling, perspective-correct interpolation, hemisphere/Blinn-Phong lighting, and premultiplied
/// linear-to-sRGB output.
///
/// Scratch color and depth arrays are reused across calls of equal or smaller resolution.
/// Use separate instances for concurrent renders.
@NotNullByDefault
public final class Software3DRasterizer {
    /// Floats stored per clipped vertex: clip(4), normal(3), uv(2), color(4).
    private static final int CLIP_STRIDE = 13;
    /// Upper bound on the combined index count of a run of small meshes.
    private static final int INSTANCE_INDEX_LIMIT = 65536;
    /// Big-endian unaligned 32-bit layout matching packed {@code 0xRRGGBBAA} RGBA8 bytes.
    private static final ValueLayout.OfInt RGBA_BE = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    /// Reusable premultiplied sRGB pixel buffer packed as {@code 0xRRGGBBAA}.
    private int[] pixels = new int[0];
    /// Reusable per-pixel depth buffer initialized to {@code 1.0f}.
    private float[] zBuffer = new float[0];
    /// Reusable vertex attribute clip polygon buffers for Sutherland-Hodgman near clipping.
    private float[] polyA = new float[CLIP_STRIDE * 6];
    /// Secondary clip polygon buffer.
    private float[] polyB = new float[CLIP_STRIDE * 6];
    /// Transformed attributes shared by indexed triangles in one draw.
    private float[] vertices = new float[0];
    /// The last projected range belongs to a contiguous run in one draw list and viewport.
    private long projectedRevision;
    /// First node index of the projected run, or -1 while the scratch vertices contain clip coordinates.
    private int projectedIndex = -1;
    /// Physical dimensions used by the perspective divide.
    private int projectedWidth, projectedHeight;
    /// Reusable scene preparation, independent of destination storage.
    private final SoftwareDrawList draws = new SoftwareDrawList();
    /// Reusable normal matrix vec4 rows buffer (12 floats = 48 bytes).
    private final float[] nrmBuf = new float[12];
    /// Segment view over {@link #nrmBuf} for zero-allocation {@link Mat4#writeNormalRows}.
    private final MemorySegment nrmSeg = MemorySegment.ofArray(nrmBuf);
    /// Reusable Liang-Barsky interval {@code [t0, t1]} for line clipping.
    private final float[] clipT = new float[2];
    /// Reusable camera-relative back-to-front index sorter for translucent triangle meshes.
    private final MeshSortState sortState = new MeshSortState();
    /// Active sorted index override during a translucent draw, or {@code null} to read {@code mesh.indexAt}.
    private int @Nullable [] activeIndexOverride;
    /// Reusable 4x4 clip transform scratch array for opaque batched {@link InstancedMeshNode3D} draws.
    private final float[] instMvp = new float[16];
    /// Sort state revision paired with {@link #projectedIndex}.
    private long projectedSortRevision = -1L;

    /// Bounded workers for one projected draw.
    private final RasterWorkers workers;
    /// True when the projected mesh has a complete set of reusable face chains.
    private boolean tiled;
    /// Per-tile face references in submission order.
    private final SoftwareTriangleBins tiles = new SoftwareTriangleBins();
    /// Mesh shared until every lane finishes the current draw.
    private @Nullable Mesh3D tileMesh;
    /// Material shared until every lane finishes the current draw.
    private @Nullable Material3D tileMaterial;

    /// Uses up to four lanes, including the calling thread.
    public Software3DRasterizer() {
        this(RasterWorkers.recommended());
    }

    /// Uses up to eight lanes. Pass one for calling-thread-only rendering.
    ///
    /// @throws IllegalArgumentException if the requested parallelism is not positive
    public Software3DRasterizer(int parallelism) {
        workers = new RasterWorkers(parallelism, this::paintTiles);
    }

    /// Ensures color and depth scratch storage covers {@code width * height} pixels.
    private void ensureBuffers(int width, int height) {
        int total = Math.multiplyExact(width, height);
        if (pixels.length < total) {
            pixels = new int[total];
            zBuffer = new float[total];
        }
    }

    /// Renders {@code scene} and returns a fresh {@code width * height} array of premultiplied {@code 0xRRGGBBAA} pixels.
    public int[] render(Scene3D scene, int width, int height) {
        renderInternal(scene, width, height);
        return Arrays.copyOf(pixels, width * height);
    }

    /// Renders {@code scene} as tightly packed premultiplied sRGB {@code RGBA8} bytes into {@code dst}.
    public void render(Scene3D scene, int width, int height, MemorySegment dst) {
        long needed = (long) width * height * 4L;
        if (dst.byteSize() < needed) {
            throw new IllegalArgumentException("Destination segment too small: " + dst.byteSize() + " < " + needed);
        }
        renderInternal(scene, width, height);
        int count = width * height;
        MemorySegment.copy(pixels, 0, dst, RGBA_BE, 0L, count);
    }

    /// Executes the full software Z-buffer frame into internal scratch arrays.
    private void renderInternal(Scene3D scene, int width, int height) {
        Objects.requireNonNull(scene);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid raster dimensions");
        ensureBuffers(width, height);

        int count = width * height;
        draws.prepare(scene, (float) width / height);
        Arrays.fill(pixels, 0, count, draws.clear);
        Arrays.fill(zBuffer, 0, count, 1.0f);
        boolean parallel = workers.parallelism() > 1 && count >= 65536;
        for (int i = 0; i < draws.count;) {
            int slot = (int) draws.order[i];
            Mesh3D mesh = draws.meshAt(slot);
            Material3D mat = draws.materialAt(slot);
            @Nullable InstanceBuffer3D inst = draws.instanceBuffers[slot];
            if (inst != null) {
                Color tint = Objects.requireNonNull(draws.tints[slot]);
                projectedIndex = -1;
                activeIndexOverride = null;
                drawInstancedOpaque(mesh, mat, draws.modelAt(slot), tint, inst, width, height);
                i++;
                continue;
            }
            int instances = parallel ? batchSize(i, mesh, mat) : 1;
            drawNodes(i, instances, mesh, mat, width, height, parallel);
            i += instances;
        }
    }

    /// Counts consecutive non-instanced opaque slots that can share a mesh, material and tile pass.
    private int batchSize(int start, Mesh3D mesh, Material3D firstMat) {
        int indices = mesh.indexCount();
        if (firstMat.transparent() || draws.count - start < 8 || mesh.topology() != GPUTopology.TRIANGLES
                || indices > 1024 || indices < mesh.vertexCount()) return 1;
        int limit = Math.min(draws.count - start, INSTANCE_INDEX_LIMIT / indices);
        int n = 1;
        while (n < limit) {
            int nextSlot = (int) draws.order[start + n];
            if (draws.instanceBuffers[nextSlot] != null
                    || draws.meshAt(nextSlot) != mesh
                    || draws.materialAt(nextSlot) != firstMat) break;
            n++;
        }
        return n >= 8 ? n : 1;
    }

    /// Renders an opaque {@link InstancedMeshNode3D} batch with per-instance world matrices and linear color tints.
    private void drawInstancedOpaque(Mesh3D mesh, Material3D mat, Mat4 baseWorld, Color matTint,
                                     InstanceBuffer3D inst, int width, int height) {
        int instCount = inst.instanceCount();
        int idxCount = mesh.indexCount();
        int vCount = mesh.vertexCount();
        boolean normals = mat.lit();
        boolean isLines = mesh.topology() == GPUTopology.LINES;
        Mat4 vp = draws.viewProjection;
        float mr = matTint.c0(), mg = matTint.c1(), mb = matTint.c2(), ma = matTint.alpha();
        boolean hasColors = inst.hasColors();
        boolean indexed = !isLines && vCount <= 262144 && idxCount >= vCount;
        if (indexed && vertices.length < vCount * CLIP_STRIDE) {
            vertices = new float[vCount * CLIP_STRIDE];
        }

        for (int k = 0; k < instCount; k++) {
            Mat4 instWorld = baseWorld.multiply(inst.matrixAt(k));
            if (SoftwareDrawList.isOutsideFrustum(vp, instWorld, mesh.bounds())) continue;
            writeClipProduct(vp, instWorld, instMvp);
            float tr = hasColors ? mr * inst.colorFloat(k, 0) : mr;
            float tg = hasColors ? mg * inst.colorFloat(k, 1) : mg;
            float tb = hasColors ? mb * inst.colorFloat(k, 2) : mb;
            float ta = hasColors ? ma * inst.colorFloat(k, 3) : ma;

            if (isLines) {
                for (int i = 0; i < idxCount; i += 2) {
                    loadVertex(instMvp, mesh, mesh.indexAt(i), 0, false, tr, tg, tb, ta, polyA, 0);
                    loadVertex(instMvp, mesh, mesh.indexAt(i + 1), 0, false, tr, tg, tb, ta, polyA, CLIP_STRIDE);
                    drawClippedLine(mat, width, height);
                }
                continue;
            }
            if (normals) {
                instWorld.writeNormalRows(nrmSeg, 0L);
            }
            if (indexed) {
                boolean allFront = true;
                for (int i = 0; i < vCount; i++) {
                    int p = i * CLIP_STRIDE;
                    loadVertex(instMvp, mesh, i, 0, normals, tr, tg, tb, ta, vertices, p);
                    allFront &= inFront(vertices, p);
                }
                if (allFront) {
                    project(vertices, vCount, width, height);
                    for (int i = 0; i < idxCount; i += 3) {
                        rasterTriangle(vertices, mesh.indexAt(i) * CLIP_STRIDE,
                                mesh.indexAt(i + 1) * CLIP_STRIDE, mesh.indexAt(i + 2) * CLIP_STRIDE,
                                width, height, mat);
                    }
                    continue;
                }
            }
            for (int i = 0; i < idxCount; i += 3) {
                for (int j = 0; j < 3; j++) {
                    int id = mesh.indexAt(i + j);
                    if (indexed) {
                        System.arraycopy(vertices, id * CLIP_STRIDE, polyA, j * CLIP_STRIDE, CLIP_STRIDE);
                    } else {
                        loadVertex(instMvp, mesh, id, 0, normals, tr, tg, tb, ta, polyA, j * CLIP_STRIDE);
                    }
                }
                boolean a = inFront(polyA, 0), b = inFront(polyA, CLIP_STRIDE), c = inFront(polyA, 2 * CLIP_STRIDE);
                if (a && b && c) {
                    project(polyA, 3, width, height);
                    rasterTriangle(polyA, 0, CLIP_STRIDE, 2 * CLIP_STRIDE, width, height, mat);
                    continue;
                }
                if (!a && !b && !c) continue;
                int clipped = clipNearPlane(3, polyA, polyB);
                if (clipped < 3) continue;
                project(polyB, clipped, width, height);
                for (int t = 1; t + 1 < clipped; t++) {
                    rasterTriangle(polyB, 0, t * CLIP_STRIDE, (t + 1) * CLIP_STRIDE, width, height, mat);
                }
            }
        }
    }

    /// Writes the product {@code vp * model} into {@code out[0..15]}.
    private static void writeClipProduct(Mat4 vp, Mat4 model, float[] out) {
        out[0] = vp.m00 * model.m00 + vp.m01 * model.m10 + vp.m02 * model.m20 + vp.m03 * model.m30;
        out[1] = vp.m00 * model.m01 + vp.m01 * model.m11 + vp.m02 * model.m21 + vp.m03 * model.m31;
        out[2] = vp.m00 * model.m02 + vp.m01 * model.m12 + vp.m02 * model.m22 + vp.m03 * model.m32;
        out[3] = vp.m00 * model.m03 + vp.m01 * model.m13 + vp.m02 * model.m23 + vp.m03 * model.m33;
        out[4] = vp.m10 * model.m00 + vp.m11 * model.m10 + vp.m12 * model.m20 + vp.m13 * model.m30;
        out[5] = vp.m10 * model.m01 + vp.m11 * model.m11 + vp.m12 * model.m21 + vp.m13 * model.m31;
        out[6] = vp.m10 * model.m02 + vp.m11 * model.m12 + vp.m12 * model.m22 + vp.m13 * model.m32;
        out[7] = vp.m10 * model.m03 + vp.m11 * model.m13 + vp.m12 * model.m23 + vp.m13 * model.m33;
        out[8] = vp.m20 * model.m00 + vp.m21 * model.m10 + vp.m22 * model.m20 + vp.m23 * model.m30;
        out[9] = vp.m20 * model.m01 + vp.m21 * model.m11 + vp.m22 * model.m21 + vp.m23 * model.m31;
        out[10] = vp.m20 * model.m02 + vp.m21 * model.m12 + vp.m22 * model.m22 + vp.m23 * model.m32;
        out[11] = vp.m20 * model.m03 + vp.m21 * model.m13 + vp.m22 * model.m23 + vp.m23 * model.m33;
        out[12] = vp.m30 * model.m00 + vp.m31 * model.m10 + vp.m32 * model.m20 + vp.m33 * model.m30;
        out[13] = vp.m30 * model.m01 + vp.m31 * model.m11 + vp.m32 * model.m21 + vp.m33 * model.m31;
        out[14] = vp.m30 * model.m02 + vp.m31 * model.m12 + vp.m32 * model.m22 + vp.m33 * model.m32;
        out[15] = vp.m30 * model.m03 + vp.m31 * model.m13 + vp.m32 * model.m23 + vp.m33 * model.m33;
    }

    /// Transforms one draw slot or an ordered run of opaque slots sharing a mesh and material.
    private void drawNodes(int start, int instances, Mesh3D mesh, Material3D mat, int width, int height,
                           boolean parallel) {
        int index = (int) draws.order[start];
        int idxCount = mesh.indexCount();
        boolean sortTranslucent = mat.transparent() && mesh.topology() == GPUTopology.TRIANGLES;
        if (sortTranslucent) {
            sortState.sortIfNeeded(mesh, draws.modelAt(index), draws.cameraPosition);
            activeIndexOverride = sortState.sortedIndices();
        } else {
            activeIndexOverride = null;
        }
        long sortRev = sortTranslucent ? sortState.revision() : -1L;

        if (index == projectedIndex && projectedRevision == draws.revision
                && projectedSortRevision == sortRev
                && projectedWidth == width && projectedHeight == height) {
            drawProjected(mesh, mat, instances, width, height);
            return;
        }
        Color tint = Objects.requireNonNull(draws.tints[index]);
        int matrix = index * 16;
        float tr = tint.c0(), tg = tint.c1(), tb = tint.c2(), ta = tint.alpha();

        if (mesh.topology() == GPUTopology.LINES) {
            for (int i = 0; i < idxCount; i += 2) {
                int i0 = mesh.indexAt(i);
                int i1 = mesh.indexAt(i + 1);
                loadVertex(draws.transforms, mesh, i0, matrix, false, tr, tg, tb, ta, polyA, 0);
                loadVertex(draws.transforms, mesh, i1, matrix, false, tr, tg, tb, ta, polyA, CLIP_STRIDE);
                drawClippedLine(mat, width, height);
            }
            return;
        }

        boolean normals = mat.lit();
        int count = mesh.vertexCount();
        // Bound persistent storage and keep sparse or unshared meshes on the streaming path.
        boolean indexed = count <= 262144 && idxCount >= count;
        if (indexed) {
            projectedIndex = -1;
            int total = instances * count;
            if (vertices.length < total * CLIP_STRIDE) vertices = new float[total * CLIP_STRIDE];
            boolean visible = true;
            for (int j = 0; j < instances; j++) {
                int id = (int) draws.order[start + j];
                if (normals) draws.modelAt(id).writeNormalRows(nrmSeg, 0L);
                int base = j * count;
                for (int i = 0; i < count; i++) {
                    int p = (base + i) * CLIP_STRIDE;
                    loadVertex(draws.transforms, mesh, i, id * 16, normals, tr, tg, tb, ta, vertices, p);
                    visible &= inFront(vertices, p);
                }
            }
            if (visible) {
                project(vertices, total, width, height);
                tiled = parallel && tiles.build(mesh, activeIndexOverride, vertices, CLIP_STRIDE,
                        instances, mat.cullMode(), width, height);
                projectedIndex = index;
                projectedRevision = draws.revision;
                projectedSortRevision = sortRev;
                projectedWidth = width;
                projectedHeight = height;
                drawProjected(mesh, mat, instances, width, height);
                return;
            }
        } else if (normals) {
            draws.modelAt(index).writeNormalRows(nrmSeg, 0L);
        }
        for (int j = 0; j < instances; j++) {
            drawClipped(mesh, mat, width, height, indexed, j * count, (int) draws.order[start + j], tint);
        }
    }

    /// Streams one mesh through near clipping from transformed vertices or directly from its source.
    private void drawClipped(Mesh3D mesh, Material3D mat, int width, int height, boolean indexed, int base,
                             int index, Color tint) {
        int @Nullable [] override = activeIndexOverride;
        for (int i = 0; i < mesh.indexCount(); i += 3) {
            for (int j = 0; j < 3; j++) {
                int id = override != null ? override[i + j] : mesh.indexAt(i + j);
                if (indexed) System.arraycopy(vertices, (base + id) * CLIP_STRIDE, polyA, j * CLIP_STRIDE, CLIP_STRIDE);
                else loadVertex(draws.transforms, mesh, id, index * 16, mat.lit(),
                        tint.c0(), tint.c1(), tint.c2(), tint.alpha(), polyA, j * CLIP_STRIDE);
            }
            boolean a = inFront(polyA, 0), b = inFront(polyA, CLIP_STRIDE), c = inFront(polyA, 2 * CLIP_STRIDE);
            if (a && b && c) {
                project(polyA, 3, width, height);
                rasterTriangle(polyA, 0, CLIP_STRIDE, 2 * CLIP_STRIDE, width, height, mat);
                continue;
            }
            if (!a && !b && !c) continue;
            int clipped = clipNearPlane(3, polyA, polyB);
            if (clipped < 3) continue;
            project(polyB, clipped, width, height);
            for (int t = 1; t + 1 < clipped; t++) {
                rasterTriangle(polyB, 0, t * CLIP_STRIDE, (t + 1) * CLIP_STRIDE, width, height, mat);
            }
        }
    }

    /// Replaces clip coordinates with screen position, normalized depth and reciprocal w.
    private static void project(float[] data, int count, int width, int height) {
        for (int i = 0; i < count * CLIP_STRIDE; i += CLIP_STRIDE) {
            float iw = 1f / data[i + 3];
            data[i] = (data[i] * iw * 0.5f + 0.5f) * width;
            data[i + 1] = (0.5f - data[i + 1] * iw * 0.5f) * height;
            data[i + 2] *= iw;
            data[i + 3] = iw;
        }
    }

    /// Replays prepared face chains or streams the projected triangles in mesh order.
    private void drawProjected(Mesh3D mesh, Material3D mat, int instances, int width, int height) {
        if (tiled) {
            tiles.cursor.set(0);
            tileMesh = mesh;
            tileMaterial = mat;
            try {
                workers.run(Math.ceilDiv(tiles.count, 4));
            } finally {
                tileMesh = null;
                tileMaterial = null;
            }
            return;
        }
        int @Nullable [] override = activeIndexOverride;
        for (int j = 0; j < instances; j++) {
            int base = j * mesh.vertexCount();
            for (int i = 0; i < mesh.indexCount(); i += 3) {
                int i0 = override != null ? override[i] : mesh.indexAt(i);
                int i1 = override != null ? override[i + 1] : mesh.indexAt(i + 1);
                int i2 = override != null ? override[i + 2] : mesh.indexAt(i + 2);
                rasterTriangle(vertices, (base + i0) * CLIP_STRIDE,
                        (base + i1) * CLIP_STRIDE, (base + i2) * CLIP_STRIDE,
                        width, height, mat);
            }
        }
    }

    /// Each lane owns both color and depth for its tiles until the draw completes.
    private void paintTiles(int lane) {
        Mesh3D mesh = Objects.requireNonNull(tileMesh);
        Material3D mat = Objects.requireNonNull(tileMaterial);
        int @Nullable [] override = activeIndexOverride;
        int size = SoftwareTriangleBins.SIZE;
        for (int j; (j = tiles.cursor.getAndIncrement()) < tiles.count;) {
            int tile = tiles.active[j];
            int x = (tile % tiles.pitch) * size, y = (tile / tiles.pitch) * size;
            int right = Math.min(tiles.width - 1, x + size - 1), bottom = Math.min(tiles.height - 1, y + size - 1);
            for (int ref = tiles.head[tile]; ref >= 0; ref = tiles.next[ref]) {
                int i = tiles.face[ref];
                int base = 0;
                if (i >= mesh.indexCount()) {
                    base = (i / mesh.indexCount()) * mesh.vertexCount();
                    i %= mesh.indexCount();
                }
                int i0 = override != null ? override[i] : mesh.indexAt(i);
                int i1 = override != null ? override[i + 1] : mesh.indexAt(i + 1);
                int i2 = override != null ? override[i + 2] : mesh.indexAt(i + 2);
                rasterRegion(vertices, (base + i0) * CLIP_STRIDE,
                        (base + i1) * CLIP_STRIDE, (base + i2) * CLIP_STRIDE,
                        tiles.width, mat, x, y, right, bottom);
            }
        }
    }

    /// Loads one canonical mesh vertex transformed to clip space into {@code dst} at {@code off}.
    private void loadVertex(float[] t, Mesh3D mesh, int index, int matrix, boolean normals,
                            float tr, float tg, float tb, float ta, float[] dst, int off) {
        int vo = index * Mesh3D.FLOATS_PER_VERTEX;
        float px = mesh.vertexFloat(vo);
        float py = mesh.vertexFloat(vo + 1);
        float pz = mesh.vertexFloat(vo + 2);
        dst[off] = t[matrix] * px + t[matrix + 1] * py + t[matrix + 2] * pz + t[matrix + 3];
        dst[off + 1] = t[matrix + 4] * px + t[matrix + 5] * py + t[matrix + 6] * pz + t[matrix + 7];
        dst[off + 2] = t[matrix + 8] * px + t[matrix + 9] * py + t[matrix + 10] * pz + t[matrix + 11];
        dst[off + 3] = t[matrix + 12] * px + t[matrix + 13] * py + t[matrix + 14] * pz + t[matrix + 15];

        dst[off + 7] = mesh.vertexFloat(vo + 8);
        dst[off + 8] = mesh.vertexFloat(vo + 9);

        dst[off + 9] = mesh.vertexFloat(vo + 12) * tr;
        dst[off + 10] = mesh.vertexFloat(vo + 13) * tg;
        dst[off + 11] = mesh.vertexFloat(vo + 14) * tb;
        dst[off + 12] = mesh.vertexFloat(vo + 15) * ta;

        if (!normals) return;
        float lnx = mesh.vertexFloat(vo + 4);
        float lny = mesh.vertexFloat(vo + 5);
        float lnz = mesh.vertexFloat(vo + 6);
        float wnx = nrmBuf[0] * lnx + nrmBuf[1] * lny + nrmBuf[2] * lnz;
        float wny = nrmBuf[4] * lnx + nrmBuf[5] * lny + nrmBuf[6] * lnz;
        float wnz = nrmBuf[8] * lnx + nrmBuf[9] * lny + nrmBuf[10] * lnz;
        float nLenSq = wnx * wnx + wny * wny + wnz * wnz;
        if (nLenSq < 1e-12f || !Float.isFinite(nLenSq)) {
            wnx = 0f;
            wny = 0f;
            wnz = 1f;
        } else {
            float invLen = 1f / (float) Math.sqrt(nLenSq);
            wnx *= invLen;
            wny *= invLen;
            wnz *= invLen;
        }
        dst[off + 4] = wnx;
        dst[off + 5] = wny;
        dst[off + 6] = wnz;
    }

    /// A vertex in front of the near plane is safe to project directly.
    private static boolean inFront(float[] vertices, int offset) {
        return vertices[offset + 2] >= 0 && vertices[offset + 3] > 1e-5f;
    }

    /// Sutherland-Hodgman clips polygon {@code in} against canonical near plane {@code z_clip >= 0}.
    private static int clipNearPlane(int vertCount, float[] in, float[] out) {
        int outCount = 0;
        int prevOff = (vertCount - 1) * CLIP_STRIDE;
        float prevDist = in[prevOff + 2];
        boolean prevIn = inFront(in, prevOff);

        for (int i = 0; i < vertCount; i++) {
            int currOff = i * CLIP_STRIDE;
            float currDist = in[currOff + 2];
            boolean currIn = inFront(in, currOff);

            if (currIn != prevIn) {
                float denom = prevDist - currDist;
                float t = Math.abs(denom) < 1e-8f ? 0f : prevDist / denom;
                int dstOff = outCount * CLIP_STRIDE;
                for (int k = 0; k < CLIP_STRIDE; k++) {
                    out[dstOff + k] = in[prevOff + k] + (in[currOff + k] - in[prevOff + k]) * t;
                }
                if (out[dstOff + 3] < 1e-5f) out[dstOff + 3] = 1e-5f;
                outCount++;
            }
            if (currIn) {
                System.arraycopy(in, currOff, out, outCount * CLIP_STRIDE, CLIP_STRIDE);
                outCount++;
            }
            prevOff = currOff;
            prevDist = currDist;
            prevIn = currIn;
        }
        return outCount;
    }

    /// Clips and rasterizes a single line segment with near-plane and Liang-Barsky NDC clipping.
    private void drawClippedLine(Material3D mat, int width, int height) {
        int o0 = 0, o1 = CLIP_STRIDE;
        float z0 = polyA[o0 + 2], z1 = polyA[o1 + 2];
        boolean in0 = z0 >= 0f && polyA[o0 + 3] > 1e-5f;
        boolean in1 = z1 >= 0f && polyA[o1 + 3] > 1e-5f;
        if (!in0 && !in1) return;
        if (!in0 || !in1) {
            float denom = z0 - z1;
            float t = Math.abs(denom) < 1e-8f ? 0f : z0 / denom;
            int replace = !in0 ? o0 : o1;
            for (int k = 0; k < CLIP_STRIDE; k++) {
                polyA[replace + k] = polyA[o0 + k] + (polyA[o1 + k] - polyA[o0 + k]) * t;
            }
            if (polyA[replace + 3] < 1e-5f) polyA[replace + 3] = 1e-5f;
        }
        float iw0 = 1f / polyA[o0 + 3], iw1 = 1f / polyA[o1 + 3];
        float nx0 = polyA[o0] * iw0, ny0 = polyA[o0 + 1] * iw0, nz0 = polyA[o0 + 2] * iw0;
        float nx1 = polyA[o1] * iw1, ny1 = polyA[o1 + 1] * iw1, nz1 = polyA[o1 + 2] * iw1;
        if (!Float.isFinite(nx0) || !Float.isFinite(ny0) || !Float.isFinite(nz0)
                || !Float.isFinite(nx1) || !Float.isFinite(ny1) || !Float.isFinite(nz1)) {
            return;
        }

        // Liang-Barsky clip against canonical NDC box [-1, 1] x [-1, 1] x [0, 1].
        float dnx = nx1 - nx0, dny = ny1 - ny0, dnz = nz1 - nz0;
        clipT[0] = 0f;
        clipT[1] = 1f;
        if (!clipInterval(-dnx, nx0 + 1f, clipT)
                || !clipInterval(dnx, 1f - nx0, clipT)
                || !clipInterval(-dny, ny0 + 1f, clipT)
                || !clipInterval(dny, 1f - ny0, clipT)
                || !clipInterval(-dnz, nz0, clipT)
                || !clipInterval(dnz, 1f - nz0, clipT)) {
            return;
        }
        float t0 = clipT[0];
        float t1 = clipT[1];
        if (t0 > t1) return;

        float x0 = ((nx0 + dnx * t0) * 0.5f + 0.5f) * width;
        float y0 = (0.5f - (ny0 + dny * t0) * 0.5f) * height;
        float ndcZ0 = nz0 + dnz * t0;

        float x1 = ((nx0 + dnx * t1) * 0.5f + 0.5f) * width;
        float y1 = (0.5f - (ny0 + dny * t1) * 0.5f) * height;
        float ndcZ1 = nz0 + dnz * t1;

        float dx = x1 - x0, dy = y1 - y0;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        GPUDepthState depth = mat.depthState();
        boolean blend = mat.transparent();

        float r0 = polyA[o0 + 9], g0 = polyA[o0 + 10], b0 = polyA[o0 + 11], a0 = polyA[o0 + 12];
        float dr = polyA[o1 + 9] - r0, dg = polyA[o1 + 10] - g0, db = polyA[o1 + 11] - b0, da = polyA[o1 + 12] - a0;

        int previous = -1;
        for (int s = 0; s <= steps; s++) {
            float f = (float) s / steps;
            int px = (int) Math.floor(x0 + dx * f);
            int py = (int) Math.floor(y0 + dy * f);
            if (px < 0 || py < 0 || px >= width || py >= height) continue;
            float z = ndcZ0 + (ndcZ1 - ndcZ0) * f;
            if (z < 0f || z > 1f) continue;
            int idx = py * width + px;
            if (idx == previous) continue;
            if (depth.testEnabled() && !passesDepth(z, zBuffer[idx], depth.compareOp())) continue;
            float ct = t0 + (t1 - t0) * f;
            float r = r0 + dr * ct;
            float g = g0 + dg * ct;
            float b = b0 + db * ct;
            float a = a0 + da * ct;
            if (a < mat.alphaCutoff()) continue;
            previous = idx;
            if (depth.writeEnabled()) zBuffer[idx] = z;
            writePixel(idx, r * a, g * a, b * a, a, blend);
        }
    }

    /// Evaluates one Liang-Barsky half-space constraint against {@code range = [t0, t1]}.
    private static boolean clipInterval(float p, float q, float[] range) {
        if (Math.abs(p) < 1e-12f) {
            return q >= 0f;
        }
        float r = q / p;
        if (p < 0f) {
            if (r > range[1]) return false;
            if (r > range[0]) range[0] = r;
        } else {
            if (r < range[0]) return false;
            if (r < range[1]) range[1] = r;
        }
        return true;
    }

    /// Selects the top and left edges after normalizing triangle orientation on a Y-down surface.
    private static boolean inclusive(float ax, float ay, float bx, float by, float sign) {
        return ay == by ? (ax - bx) * sign > 0 : (by - ay) * sign > 0;
    }

    /// Rasterizes one projected triangle with perspective-correct attribute interpolation and Z-buffering.
    private void rasterTriangle(float[] v, int o0, int o1, int o2, int width, int height, Material3D mat) {
        rasterRegion(v, o0, o1, o2, width, mat, 0, 0, width - 1, height - 1);
    }

    /// Restricts coverage and depth writes to an inclusive pixel rectangle.
    private void rasterRegion(float[] v, int o0, int o1, int o2, int width, Material3D mat,
                              int left, int top, int right, int bottom) {
        float x0 = v[o0], y0 = v[o0 + 1], z0 = v[o0 + 2], iw0 = v[o0 + 3];
        float x1 = v[o1], y1 = v[o1 + 1], z1 = v[o1 + 2], iw1 = v[o1 + 3];
        float x2 = v[o2], y2 = v[o2 + 1], z2 = v[o2 + 2], iw2 = v[o2 + 3];

        double area = SoftwareTriangleBins.visibleArea(x0, y0, x1, y1, x2, y2, mat.cullMode());
        if (area == 0) return;
        float sign = area < 0f ? -1f : 1f;
        double invArea = 1.0 / Math.abs(area);
        boolean include0 = inclusive(x1, y1, x2, y2, sign);
        boolean include1 = inclusive(x2, y2, x0, y0, sign);
        boolean include2 = inclusive(x0, y0, x1, y1, sign);

        int minX = SoftwareTriangleBins.first(x0, x1, x2, left);
        int maxX = SoftwareTriangleBins.last(x0, x1, x2, right);
        int minY = SoftwareTriangleBins.first(y0, y1, y2, top);
        int maxY = SoftwareTriangleBins.last(y0, y1, y2, bottom);
        if (minX > maxX || minY > maxY) return;

        GPUDepthState depth = mat.depthState();
        boolean blend = mat.transparent(), lit = mat.lit();
        float specStrength = mat.specularStrength(), shininess = mat.shininess(), alphaCutoff = mat.alphaCutoff();
        @Nullable Texture3D tex = mat.albedoTexture();
        float vx = draws.view.x(), vy = draws.view.y(), vz = draws.view.z();
        float lx = draws.light.x(), ly = draws.light.y(), lz = draws.light.z();
        float hx = draws.half.x(), hy = draws.half.y(), hz = draws.half.z();
        float skyR = draws.sky.c0(), skyG = draws.sky.c1(), skyB = draws.sky.c2();
        float gndR = draws.ground.c0(), gndG = draws.ground.c1(), gndB = draws.ground.c2();
        float lkr = draws.keyR, lkg = draws.keyG, lkb = draws.keyB, ambIntensity = draws.ambient;

        // Reversing a shared edge negates the same coefficients, including its constant term.
        double dx0 = ((double) y2 - y1) * sign, dy0 = ((double) x1 - x2) * sign;
        double dx1 = ((double) y0 - y2) * sign, dy1 = ((double) x2 - x0) * sign;
        double dx2 = ((double) y1 - y0) * sign, dy2 = ((double) x0 - x1) * sign;
        double c0 = ((double) x2 * y1 - (double) x1 * y2) * sign + dx0 * (minX + 0.5);
        double c1 = ((double) x0 * y2 - (double) x2 * y0) * sign + dx1 * (minX + 0.5);
        double c2 = ((double) x1 * y0 - (double) x0 * y1) * sign + dx2 * (minX + 0.5);
        for (int py = minY; py <= maxY; py++) {
            double cy = py + 0.5;
            double e0 = c0 + dy0 * cy, e1 = c1 + dy1 * cy, e2 = c2 + dy2 * cy;
            int rowBase = py * width;
            for (int px = minX; px <= maxX; px++, e0 += dx0, e1 += dx1, e2 += dx2) {
                if (e0 < 0 || e1 < 0 || e2 < 0) continue;
                if ((e0 == 0 && !include0) || (e1 == 0 && !include1) || (e2 == 0 && !include2)) continue;
                float b0 = (float) (e0 * invArea);
                float b1 = (float) (e1 * invArea);
                float b2 = (float) (e2 * invArea);
                float z = b0 * z0 + b1 * z1 + b2 * z2;
                if (z < 0f || z > 1f) continue;

                int idx = rowBase + px;
                if (depth.testEnabled() && !passesDepth(z, zBuffer[idx], depth.compareOp())) continue;

                float pb0 = b0 * iw0;
                float pb1 = b1 * iw1;
                float pb2 = b2 * iw2;
                float invW = pb0 + pb1 + pb2;
                if (invW <= 1e-12f) continue;
                float w = 1f / invW;
                pb0 *= w; pb1 *= w; pb2 *= w;

                float ar = pb0 * v[o0 + 9] + pb1 * v[o1 + 9] + pb2 * v[o2 + 9];
                float ag = pb0 * v[o0 + 10] + pb1 * v[o1 + 10] + pb2 * v[o2 + 10];
                float ab = pb0 * v[o0 + 11] + pb1 * v[o1 + 11] + pb2 * v[o2 + 11];
                float aa = pb0 * v[o0 + 12] + pb1 * v[o1 + 12] + pb2 * v[o2 + 12];

                if (tex != null) {
                    float u = pb0 * v[o0 + 7] + pb1 * v[o1 + 7] + pb2 * v[o2 + 7];
                    float tv = pb0 * v[o0 + 8] + pb1 * v[o1 + 8] + pb2 * v[o2 + 8];
                    int s = sampleTexture(tex, u, tv);
                    ar *= Color.srgb8ToLinear((s >>> 24) & 0xff);
                    ag *= Color.srgb8ToLinear((s >>> 16) & 0xff);
                    ab *= Color.srgb8ToLinear((s >>> 8) & 0xff);
                    aa *= (s & 0xff) / 255f;
                }
                if (alphaCutoff > 0f && aa < alphaCutoff) continue;

                float outR = ar, outG = ag, outB = ab;
                if (lit) {
                    float nx = pb0 * v[o0 + 4] + pb1 * v[o1 + 4] + pb2 * v[o2 + 4];
                    float ny = pb0 * v[o0 + 5] + pb1 * v[o1 + 5] + pb2 * v[o2 + 5];
                    float nz = pb0 * v[o0 + 6] + pb1 * v[o1 + 6] + pb2 * v[o2 + 6];
                    float nLenSq = nx * nx + ny * ny + nz * nz;
                    if (nLenSq < 1e-12f || !Float.isFinite(nLenSq)) {
                        nx = 0f;
                        ny = 0f;
                        nz = 1f;
                    } else {
                        float invLen = 1f / (float) Math.sqrt(nLenSq);
                        nx *= invLen;
                        ny *= invLen;
                        nz *= invLen;
                    }
                    // Two-sided lighting: match Oruto3DShaders normal flip toward camera ray.
                    if (nx * vx + ny * vy + nz * vz < 0f) {
                        nx = -nx;
                        ny = -ny;
                        nz = -nz;
                    }

                    float hemiT = Math.clamp(ny * 0.5f + 0.5f, 0f, 1f);
                    float hr = (gndR + (skyR - gndR) * hemiT) * ambIntensity;
                    float hg = (gndG + (skyG - gndG) * hemiT) * ambIntensity;
                    float hb = (gndB + (skyB - gndB) * hemiT) * ambIntensity;

                    float ndotl = Math.max(0f, nx * lx + ny * ly + nz * lz);
                    float ndoth = Math.max(0f, nx * hx + ny * hy + nz * hz);
                    float spec = (ndoth > 0f && specStrength > 0f)
                            ? highlight(ndoth, shininess) * specStrength
                            : 0f;

                    outR = ar * (hr + lkr * ndotl) + lkr * spec;
                    outG = ag * (hg + lkg * ndotl) + lkg * spec;
                    outB = ab * (hb + lkb * ndotl) + lkb * spec;
                }

                if (depth.writeEnabled()) zBuffer[idx] = z;
                writePixel(idx, outR * aa, outG * aa, outB * aa, aa, blend);
            }
        }
    }

    /// Evaluates common Blinn-Phong powers in double precision without changing the lighting model.
    private static float highlight(double cosine, float exponent) {
        if (exponent == 32 || exponent == 16 || exponent == 64 || exponent == 8) {
            double square = cosine * cosine;
            double fourth = square * square;
            double eighth = fourth * fourth;
            if (exponent == 8) return (float) eighth;
            double sixteenth = eighth * eighth;
            if (exponent == 16) return (float) sixteenth;
            double power = sixteenth * sixteenth;
            return (float) (exponent == 32 ? power : power * power);
        }
        return (float) Math.pow(cosine, exponent);
    }

    /// Tests fragment depth {@code z} against stored {@code dst} using {@code op}.
    private static boolean passesDepth(float z, float dst, GPUCompareOp op) {
        return switch (op) {
            case ALWAYS -> true;
            case LESS -> z < dst;
            case LESS_EQUAL -> z <= dst;
            case GREATER -> z > dst;
            case GREATER_EQUAL -> z >= dst;
        };
    }

    /// Samples an RGBA8 texture with repeat/clamp wrapping matching default nearest or linear filtering.
    private static int sampleTexture(Texture3D tex, float u, float v) {
        int w = tex.width(), h = tex.height();
        float fu = u - (float) Math.floor(u);
        float fv = v - (float) Math.floor(v);
        if (tex.filterMode() == GPUFilterMode.NEAREST) {
            int tx = Math.clamp((int) (fu * w), 0, w - 1);
            int ty = Math.clamp((int) (fv * h), 0, h - 1);
            int off = (ty * w + tx) * 4;
            return (tex.sampleByte(off) << 24)
                    | (tex.sampleByte(off + 1) << 16)
                    | (tex.sampleByte(off + 2) << 8)
                    | tex.sampleByte(off + 3);
        }
        float sx = fu * w - 0.5f;
        float sy = fv * h - 0.5f;
        // The fractional UVs have already reduced each coordinate to one texture period.
        int ix = (int) Math.floor(sx), iy = (int) Math.floor(sy);
        int x0 = ix < 0 ? w + ix : ix >= w ? ix - w : ix;
        int y0 = iy < 0 ? h + iy : iy >= h ? iy - h : iy;
        int x1 = x0 + 1 == w ? 0 : x0 + 1;
        int y1 = y0 + 1 == h ? 0 : y0 + 1;
        float tx = sx - ix, ty = sy - iy;
        int o00 = (y0 * w + x0) * 4;
        int o10 = (y0 * w + x1) * 4;
        int o01 = (y1 * w + x0) * 4;
        int o11 = (y1 * w + x1) * 4;
        int r = bilerpByte(tex, o00, o10, o01, o11, 0, tx, ty);
        int g = bilerpByte(tex, o00, o10, o01, o11, 1, tx, ty);
        int b = bilerpByte(tex, o00, o10, o01, o11, 2, tx, ty);
        int a = bilerpByte(tex, o00, o10, o01, o11, 3, tx, ty);
        return (r << 24) | (g << 16) | (b << 8) | a;
    }

    /// Bilinearly interpolates one unsigned byte channel.
    private static int bilerpByte(Texture3D tex, int o00, int o10, int o01, int o11, int ch, float tx, float ty) {
        float c00 = tex.sampleByte(o00 + ch);
        float c10 = tex.sampleByte(o10 + ch);
        float c01 = tex.sampleByte(o01 + ch);
        float c11 = tex.sampleByte(o11 + ch);
        float top = c00 + (c10 - c00) * tx;
        float bot = c01 + (c11 - c01) * tx;
        return Math.clamp(Math.round(top + (bot - top) * ty), 0, 255);
    }

    /// Blends in linear light and associates the encoded sRGB channels with output alpha.
    private void writePixel(int idx, float pr, float pg, float pb, float pa, boolean blend) {
        float a = Math.clamp(pa, 0f, 1f);
        if (blend && a < 1) {
            if (a == 0) return;
            int dst = pixels[idx], alpha = dst & 255;
            if (alpha != 0) {
                float remaining = (alpha / 255f) * (1 - a);
                pr += Color.premultipliedSRGB8ToLinear(dst >>> 24, alpha) * remaining;
                pg += Color.premultipliedSRGB8ToLinear(dst >>> 16 & 255, alpha) * remaining;
                pb += Color.premultipliedSRGB8ToLinear(dst >>> 8 & 255, alpha) * remaining;
                a += remaining;
            }
        }
        if (a >= 1) {
            pixels[idx] = (Color.linearToSRGB8(pr) << 24) | (Color.linearToSRGB8(pg) << 16)
                    | (Color.linearToSRGB8(pb) << 8) | 255;
        } else if (a > 0) {
            pixels[idx] = (Color.linearToPremultipliedSRGB8(pr / a, a) << 24)
                    | (Color.linearToPremultipliedSRGB8(pg / a, a) << 16)
                    | (Color.linearToPremultipliedSRGB8(pb / a, a) << 8) | Math.round(a * 255);
        } else {
            pixels[idx] = 0;
        }
    }
}
