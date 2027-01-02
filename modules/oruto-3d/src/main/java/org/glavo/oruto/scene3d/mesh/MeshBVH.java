package org.glavo.oruto.scene3d.mesh;

import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.util.Arrays;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Compact immutable binary bounding volume hierarchy (BVH) accelerating ray-triangle picking for a {@link Mesh3D}.
///
/// Nodes are stored in flat primitive arrays for cache efficiency and low heap overhead:
/// - {@code nodeBounds6}: 6 floats per node ({@code minX, minY, minZ, maxX, maxY, maxZ}).
/// - {@code nodeMeta2}: 2 ints per node; for leaves {@code [firstTri, -triCount]}, for internal nodes {@code [leftChild, rightChild]}.
/// - {@code triOrder}: triangle indices reordered contiguously by leaf.
@NotNullByDefault
public final class MeshBVH {
    /// Minimum triangle count before {@link Mesh3D#bvh()} constructs a BVH lazily.
    public static final int MIN_TRIANGLES_FOR_BVH = 64;
    /// Maximum number of triangles placed directly in a leaf node.
    private static final int MAX_LEAF_TRIS = 4;
    /// Number of centroid bins used during binned SAH splitting.
    private static final int SAH_BINS = 12;

    /// Flat per-node AABBs: 6 floats per node ({@code minX, minY, minZ, maxX, maxY, maxZ}).
    private final float[] nodeBounds6;
    /// Flat per-node metadata: 2 ints per node ({@code [firstTri, -triCount]} or {@code [left, right]}).
    private final int[] nodeMeta2;
    /// Triangle indices reordered so every leaf spans a contiguous range.
    private final int[] triOrder;
    /// Total node count stored in {@link #nodeBounds6} and {@link #nodeMeta2}.
    private final int nodeCount;
    /// Total triangle count indexed by {@link #triOrder}.
    private final int triangleCount;

    /// Exact local-space ray-triangle intersection result returned by {@link #intersect}.
    @NotNullByDefault
    public record Hit(int triangleIndex, float distance, Vec3 barycentric, float u, float v) {
        /// Validates non-null barycentric coordinates.
        public Hit {
            Objects.requireNonNull(barycentric);
        }
    }

    /// Constructs an immutable BVH from built flat arrays.
    private MeshBVH(float[] nodeBounds6, int[] nodeMeta2, int[] triOrder, int nodeCount, int triangleCount) {
        this.nodeBounds6 = nodeBounds6;
        this.nodeMeta2 = nodeMeta2;
        this.triOrder = triOrder;
        this.nodeCount = nodeCount;
        this.triangleCount = triangleCount;
    }

    /// Returns the number of BVH nodes.
    public int nodeCount() { return nodeCount; }

    /// Returns the number of indexed triangles stored in this BVH.
    public int triangleCount() { return triangleCount; }

    /// Builds a binned-SAH binary BVH for a triangle mesh.
    ///
    /// @throws IllegalArgumentException if {@code mesh} does not use {@link GPUTopology#TRIANGLES}
    public static MeshBVH build(Mesh3D mesh) {
        Objects.requireNonNull(mesh);
        if (mesh.topology() != GPUTopology.TRIANGLES) {
            throw new IllegalArgumentException("MeshBVH requires TRIANGLES topology, got " + mesh.topology());
        }
        int triCount = mesh.indexCount() / 3;
        if (triCount == 0) {
            return new MeshBVH(new float[0], new int[0], new int[0], 0, 0);
        }

        float[] centroids = mesh.triangleCentroidsRaw();
        float[] triMinX = new float[triCount];
        float[] triMinY = new float[triCount];
        float[] triMinZ = new float[triCount];
        float[] triMaxX = new float[triCount];
        float[] triMaxY = new float[triCount];
        float[] triMaxZ = new float[triCount];
        int[] order = new int[triCount];

        for (int t = 0; t < triCount; t++) {
            order[t] = t;
            int idx = t * 3;
            int o0 = mesh.indexAt(idx) * Mesh3D.FLOATS_PER_VERTEX;
            int o1 = mesh.indexAt(idx + 1) * Mesh3D.FLOATS_PER_VERTEX;
            int o2 = mesh.indexAt(idx + 2) * Mesh3D.FLOATS_PER_VERTEX;
            float x0 = mesh.vertexFloat(o0), y0 = mesh.vertexFloat(o0 + 1), z0 = mesh.vertexFloat(o0 + 2);
            float x1 = mesh.vertexFloat(o1), y1 = mesh.vertexFloat(o1 + 1), z1 = mesh.vertexFloat(o1 + 2);
            float x2 = mesh.vertexFloat(o2), y2 = mesh.vertexFloat(o2 + 1), z2 = mesh.vertexFloat(o2 + 2);
            triMinX[t] = Math.min(x0, Math.min(x1, x2));
            triMinY[t] = Math.min(y0, Math.min(y1, y2));
            triMinZ[t] = Math.min(z0, Math.min(z1, z2));
            triMaxX[t] = Math.max(x0, Math.max(x1, x2));
            triMaxY[t] = Math.max(y0, Math.max(y1, y2));
            triMaxZ[t] = Math.max(z0, Math.max(z1, z2));
        }

        Builder builder = new Builder(triCount, centroids, triMinX, triMinY, triMinZ, triMaxX, triMaxY, triMaxZ, order);
        builder.buildNode(0, triCount);
        return new MeshBVH(
                Arrays.copyOf(builder.nodeBounds6, builder.nodeCount * 6),
                Arrays.copyOf(builder.nodeMeta2, builder.nodeCount * 2),
                order,
                builder.nodeCount,
                triCount);
    }

    /// Intersects {@code localRay} against {@code mesh} using front-to-back slab-pruned BVH traversal.
    ///
    /// Matches {@link Ray#intersectTriangle(Vec3, Vec3, Vec3, boolean)} winding and epsilon rules identically.
    public @Nullable Hit intersect(Mesh3D mesh, Ray localRay, boolean cullBackFace, boolean swapWinding,
                                   float maxDistance) {
        if (nodeCount == 0) return null;
        float ox = localRay.origin().x(), oy = localRay.origin().y(), oz = localRay.origin().z();
        float dx = localRay.direction().x(), dy = localRay.direction().y(), dz = localRay.direction().z();
        float invDx = Math.abs(dx) < 1e-8f ? Float.NaN : 1f / dx;
        float invDy = Math.abs(dy) < 1e-8f ? Float.NaN : 1f / dy;
        float invDz = Math.abs(dz) < 1e-8f ? Float.NaN : 1f / dz;

        float bestT = maxDistance;
        int bestTri = -1;
        float bestB1 = 0f, bestB2 = 0f;

        float rootT = slabDistance(0, ox, oy, oz, dx, dy, dz, invDx, invDy, invDz, bestT);
        if (!Float.isFinite(rootT)) return null;

        int[] stack = new int[64];
        float[] distStack = new float[64];
        int sp = 0;
        stack[sp] = 0;
        distStack[sp] = rootT;
        sp++;

        Vec3 rayOrigin = localRay.origin();
        Vec3 rayDir = localRay.direction();

        while (sp > 0) {
            sp--;
            int node = stack[sp];
            float nodeT = distStack[sp];
            if (nodeT >= bestT) continue;

            int metaIdx = node * 2;
            int firstOrLeft = nodeMeta2[metaIdx];
            int countOrRight = nodeMeta2[metaIdx + 1];
            if (countOrRight < 0) {
                int count = -countOrRight;
                for (int i = 0; i < count; i++) {
                    int tri = triOrder[firstOrLeft + i];
                    int idx = tri * 3;
                    int o0 = mesh.indexAt(idx) * Mesh3D.FLOATS_PER_VERTEX;
                    int o1 = mesh.indexAt(idx + 1) * Mesh3D.FLOATS_PER_VERTEX;
                    int o2 = mesh.indexAt(idx + 2) * Mesh3D.FLOATS_PER_VERTEX;
                    Vec3 v0 = new Vec3(mesh.vertexFloat(o0), mesh.vertexFloat(o0 + 1), mesh.vertexFloat(o0 + 2));
                    Vec3 v1 = new Vec3(mesh.vertexFloat(o1), mesh.vertexFloat(o1 + 1), mesh.vertexFloat(o1 + 2));
                    Vec3 v2 = new Vec3(mesh.vertexFloat(o2), mesh.vertexFloat(o2 + 1), mesh.vertexFloat(o2 + 2));
                    Vec3 tv1 = swapWinding ? v2 : v1;
                    Vec3 tv2 = swapWinding ? v1 : v2;

                    Vec3 e1 = tv1.sub(v0);
                    Vec3 e2 = tv2.sub(v0);
                    Vec3 pvec = rayDir.cross(e2);
                    float det = e1.dot(pvec);
                    if (cullBackFace) {
                        if (det < 1e-7f) continue;
                    } else {
                        if (Math.abs(det) < 1e-7f) continue;
                    }
                    float invDet = 1f / det;
                    Vec3 tvec = rayOrigin.sub(v0);
                    float u = tvec.dot(pvec) * invDet;
                    if (u < 0f || u > 1f) continue;
                    Vec3 qvec = tvec.cross(e1);
                    float v = rayDir.dot(qvec) * invDet;
                    if (v < 0f || u + v > 1f) continue;
                    float t = e2.dot(qvec) * invDet;
                    if (t > 1e-6f && t < bestT) {
                        bestT = t;
                        bestTri = tri;
                        if (swapWinding) {
                            bestB1 = v;
                            bestB2 = u;
                        } else {
                            bestB1 = u;
                            bestB2 = v;
                        }
                    }
                }
            } else {
                int left = firstOrLeft;
                int right = countOrRight;
                float tLeft = slabDistance(left, ox, oy, oz, dx, dy, dz, invDx, invDy, invDz, bestT);
                float tRight = slabDistance(right, ox, oy, oz, dx, dy, dz, invDx, invDy, invDz, bestT);
                boolean hitLeft = Float.isFinite(tLeft);
                boolean hitRight = Float.isFinite(tRight);
                if (sp + 2 > stack.length) {
                    stack = Arrays.copyOf(stack, stack.length * 2);
                    distStack = Arrays.copyOf(distStack, distStack.length * 2);
                }
                if (hitLeft && hitRight) {
                    // Push farther child first so nearer child pops first and tightens bestT sooner.
                    if (tLeft <= tRight) {
                        stack[sp] = right;
                        distStack[sp] = tRight;
                        sp++;
                        stack[sp] = left;
                        distStack[sp] = tLeft;
                        sp++;
                    } else {
                        stack[sp] = left;
                        distStack[sp] = tLeft;
                        sp++;
                        stack[sp] = right;
                        distStack[sp] = tRight;
                        sp++;
                    }
                } else if (hitLeft) {
                    stack[sp] = left;
                    distStack[sp] = tLeft;
                    sp++;
                } else if (hitRight) {
                    stack[sp] = right;
                    distStack[sp] = tRight;
                    sp++;
                }
            }
        }

        if (bestTri < 0) return null;
        float b0 = 1f - bestB1 - bestB2;
        int idx = bestTri * 3;
        int o0 = mesh.indexAt(idx) * Mesh3D.FLOATS_PER_VERTEX;
        int o1 = mesh.indexAt(idx + 1) * Mesh3D.FLOATS_PER_VERTEX;
        int o2 = mesh.indexAt(idx + 2) * Mesh3D.FLOATS_PER_VERTEX;
        float texU = b0 * mesh.vertexFloat(o0 + 8) + bestB1 * mesh.vertexFloat(o1 + 8) + bestB2 * mesh.vertexFloat(o2 + 8);
        float texV = b0 * mesh.vertexFloat(o0 + 9) + bestB1 * mesh.vertexFloat(o1 + 9) + bestB2 * mesh.vertexFloat(o2 + 9);
        return new Hit(bestTri, bestT, new Vec3(b0, bestB1, bestB2), texU, texV);
    }

    /// Slab intersection test returning the near hit distance in {@code [0, maxDist)}, or {@link Float#NaN} on miss.
    private float slabDistance(int node, float ox, float oy, float oz, float dx, float dy, float dz,
                               float invDx, float invDy, float invDz, float maxDist) {
        int b = node * 6;
        float tmin = 0f;
        float tmax = maxDist;

        if (Float.isNaN(invDx)) {
            if (ox < nodeBounds6[b] || ox > nodeBounds6[b + 3]) return Float.NaN;
        } else {
            float t1 = (nodeBounds6[b] - ox) * invDx;
            float t2 = (nodeBounds6[b + 3] - ox) * invDx;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmin > tmax) return Float.NaN;
        }

        if (Float.isNaN(invDy)) {
            if (oy < nodeBounds6[b + 1] || oy > nodeBounds6[b + 4]) return Float.NaN;
        } else {
            float t1 = (nodeBounds6[b + 1] - oy) * invDy;
            float t2 = (nodeBounds6[b + 4] - oy) * invDy;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmin > tmax) return Float.NaN;
        }

        if (Float.isNaN(invDz)) {
            if (oz < nodeBounds6[b + 2] || oz > nodeBounds6[b + 5]) return Float.NaN;
        } else {
            float t1 = (nodeBounds6[b + 2] - oz) * invDz;
            float t2 = (nodeBounds6[b + 5] - oz) * invDz;
            if (t1 > t2) { float tmp = t1; t1 = t2; t2 = tmp; }
            if (t1 > tmin) tmin = t1;
            if (t2 < tmax) tmax = t2;
            if (tmin > tmax) return Float.NaN;
        }

        return tmin < maxDist ? tmin : Float.NaN;
    }

    /// Computes half-surface-area of an axis-aligned box for SAH evaluation.
    private static float halfArea(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        if (minX > maxX || minY > maxY || minZ > maxZ) return 0f;
        float ex = maxX - minX;
        float ey = maxY - minY;
        float ez = maxZ - minZ;
        return ex * ey + ey * ez + ez * ex;
    }

    /// Single-use recursive binned-SAH builder populating flat primitive arrays.
    @NotNullByDefault
    private static final class Builder {
        /// Packed triangle centroids (3 floats per triangle).
        private final float[] centroids;
        /// Per-triangle AABB bounds.
        private final float[] triMinX, triMinY, triMinZ, triMaxX, triMaxY, triMaxZ;
        /// Reordered triangle indices.
        private final int[] order;
        /// Output flat node bounds.
        private float[] nodeBounds6;
        /// Output flat node metadata.
        private int[] nodeMeta2;
        /// Number of allocated nodes.
        private int nodeCount;

        /// Per-bin triangle counts for SAH evaluation.
        private final int[] binCount = new int[SAH_BINS];
        /// Per-bin minimum AABB coordinates.
        private final float[] binMinX = new float[SAH_BINS];
        private final float[] binMinY = new float[SAH_BINS];
        private final float[] binMinZ = new float[SAH_BINS];
        /// Per-bin maximum AABB coordinates.
        private final float[] binMaxX = new float[SAH_BINS];
        private final float[] binMaxY = new float[SAH_BINS];
        private final float[] binMaxZ = new float[SAH_BINS];
        /// Prefix half-surface-areas from the left side of each split plane.
        private final float[] leftArea = new float[SAH_BINS - 1];
        /// Prefix triangle counts from the left side of each split plane.
        private final int[] leftCount = new int[SAH_BINS - 1];

        /// Initializes builder state sized for {@code triCount}.
        Builder(int triCount, float[] centroids,
                float[] triMinX, float[] triMinY, float[] triMinZ,
                float[] triMaxX, float[] triMaxY, float[] triMaxZ,
                int[] order) {
            this.centroids = centroids;
            this.triMinX = triMinX;
            this.triMinY = triMinY;
            this.triMinZ = triMinZ;
            this.triMaxX = triMaxX;
            this.triMaxY = triMaxY;
            this.triMaxZ = triMaxZ;
            this.order = order;
            int cap = Math.max(2, triCount * 2);
            this.nodeBounds6 = new float[cap * 6];
            this.nodeMeta2 = new int[cap * 2];
        }

        /// Allocates one node index, growing arrays if needed.
        private int allocNode() {
            int id = nodeCount++;
            if (nodeCount * 6 > nodeBounds6.length) {
                nodeBounds6 = Arrays.copyOf(nodeBounds6, nodeBounds6.length * 2);
                nodeMeta2 = Arrays.copyOf(nodeMeta2, nodeMeta2.length * 2);
            }
            return id;
        }

        /// Builds the subtree covering {@code order[start..end)} and returns its node index.
        int buildNode(int start, int end) {
            int node = allocNode();
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
            float cMinX = Float.POSITIVE_INFINITY, cMinY = Float.POSITIVE_INFINITY, cMinZ = Float.POSITIVE_INFINITY;
            float cMaxX = Float.NEGATIVE_INFINITY, cMaxY = Float.NEGATIVE_INFINITY, cMaxZ = Float.NEGATIVE_INFINITY;

            for (int i = start; i < end; i++) {
                int t = order[i];
                if (triMinX[t] < minX) minX = triMinX[t];
                if (triMinY[t] < minY) minY = triMinY[t];
                if (triMinZ[t] < minZ) minZ = triMinZ[t];
                if (triMaxX[t] > maxX) maxX = triMaxX[t];
                if (triMaxY[t] > maxY) maxY = triMaxY[t];
                if (triMaxZ[t] > maxZ) maxZ = triMaxZ[t];

                int co = t * 3;
                float cx = centroids[co], cy = centroids[co + 1], cz = centroids[co + 2];
                if (cx < cMinX) cMinX = cx;
                if (cy < cMinY) cMinY = cy;
                if (cz < cMinZ) cMinZ = cz;
                if (cx > cMaxX) cMaxX = cx;
                if (cy > cMaxY) cMaxY = cy;
                if (cz > cMaxZ) cMaxZ = cz;
            }

            int b = node * 6;
            nodeBounds6[b] = minX;
            nodeBounds6[b + 1] = minY;
            nodeBounds6[b + 2] = minZ;
            nodeBounds6[b + 3] = maxX;
            nodeBounds6[b + 4] = maxY;
            nodeBounds6[b + 5] = maxZ;

            int count = end - start;
            if (count <= MAX_LEAF_TRIS) {
                makeLeaf(node, start, count);
                return node;
            }

            float parentArea = halfArea(minX, minY, minZ, maxX, maxY, maxZ);
            int bestAxis = -1;
            int bestBin = -1;
            float bestCost = count;

            if (parentArea > 1e-12f) {
                float[] cMins = {cMinX, cMinY, cMinZ};
                float[] cMaxs = {cMaxX, cMaxY, cMaxZ};
                for (int axis = 0; axis < 3; axis++) {
                    float extent = cMaxs[axis] - cMins[axis];
                    if (extent < 1e-7f) continue;

                    Arrays.fill(binCount, 0);
                    Arrays.fill(binMinX, Float.POSITIVE_INFINITY);
                    Arrays.fill(binMinY, Float.POSITIVE_INFINITY);
                    Arrays.fill(binMinZ, Float.POSITIVE_INFINITY);
                    Arrays.fill(binMaxX, Float.NEGATIVE_INFINITY);
                    Arrays.fill(binMaxY, Float.NEGATIVE_INFINITY);
                    Arrays.fill(binMaxZ, Float.NEGATIVE_INFINITY);

                    float scale = SAH_BINS / extent;
                    float cMin = cMins[axis];
                    for (int i = start; i < end; i++) {
                        int t = order[i];
                        float c = centroids[t * 3 + axis];
                        int bin = Math.clamp((int) ((c - cMin) * scale), 0, SAH_BINS - 1);
                        binCount[bin]++;
                        if (triMinX[t] < binMinX[bin]) binMinX[bin] = triMinX[t];
                        if (triMinY[t] < binMinY[bin]) binMinY[bin] = triMinY[t];
                        if (triMinZ[t] < binMinZ[bin]) binMinZ[bin] = triMinZ[t];
                        if (triMaxX[t] > binMaxX[bin]) binMaxX[bin] = triMaxX[t];
                        if (triMaxY[t] > binMaxY[bin]) binMaxY[bin] = triMaxY[t];
                        if (triMaxZ[t] > binMaxZ[bin]) binMaxZ[bin] = triMaxZ[t];
                    }

                    // Prefix sweep from left.
                    float lMinX = Float.POSITIVE_INFINITY, lMinY = Float.POSITIVE_INFINITY, lMinZ = Float.POSITIVE_INFINITY;
                    float lMaxX = Float.NEGATIVE_INFINITY, lMaxY = Float.NEGATIVE_INFINITY, lMaxZ = Float.NEGATIVE_INFINITY;
                    int lSum = 0;
                    for (int i = 0; i < SAH_BINS - 1; i++) {
                        lSum += binCount[i];
                        if (binCount[i] > 0) {
                            if (binMinX[i] < lMinX) lMinX = binMinX[i];
                            if (binMinY[i] < lMinY) lMinY = binMinY[i];
                            if (binMinZ[i] < lMinZ) lMinZ = binMinZ[i];
                            if (binMaxX[i] > lMaxX) lMaxX = binMaxX[i];
                            if (binMaxY[i] > lMaxY) lMaxY = binMaxY[i];
                            if (binMaxZ[i] > lMaxZ) lMaxZ = binMaxZ[i];
                        }
                        leftCount[i] = lSum;
                        leftArea[i] = lSum > 0 ? halfArea(lMinX, lMinY, lMinZ, lMaxX, lMaxY, lMaxZ) : 0f;
                    }

                    // Suffix sweep from right and evaluate SAH cost.
                    float rMinX = Float.POSITIVE_INFINITY, rMinY = Float.POSITIVE_INFINITY, rMinZ = Float.POSITIVE_INFINITY;
                    float rMaxX = Float.NEGATIVE_INFINITY, rMaxY = Float.NEGATIVE_INFINITY, rMaxZ = Float.NEGATIVE_INFINITY;
                    int rSum = 0;
                    for (int i = SAH_BINS - 1; i >= 1; i--) {
                        rSum += binCount[i];
                        if (binCount[i] > 0) {
                            if (binMinX[i] < rMinX) rMinX = binMinX[i];
                            if (binMinY[i] < rMinY) rMinY = binMinY[i];
                            if (binMinZ[i] < rMinZ) rMinZ = binMinZ[i];
                            if (binMaxX[i] > rMaxX) rMaxX = binMaxX[i];
                            if (binMaxY[i] > rMaxY) rMaxY = binMaxY[i];
                            if (binMaxZ[i] > rMaxZ) rMaxZ = binMaxZ[i];
                        }
                        int lc = leftCount[i - 1];
                        if (lc == 0 || rSum == 0) continue;
                        float rArea = halfArea(rMinX, rMinY, rMinZ, rMaxX, rMaxY, rMaxZ);
                        float cost = 0.5f + (leftArea[i - 1] * lc + rArea * rSum) / parentArea;
                        if (cost < bestCost) {
                            bestCost = cost;
                            bestAxis = axis;
                            bestBin = i;
                        }
                    }
                }
            }

            int mid;
            if (bestAxis >= 0) {
                float cMin = bestAxis == 0 ? cMinX : bestAxis == 1 ? cMinY : cMinZ;
                float cMax = bestAxis == 0 ? cMaxX : bestAxis == 1 ? cMaxY : cMaxZ;
                float scale = SAH_BINS / (cMax - cMin);
                mid = partitionByBin(start, end, bestAxis, cMin, scale, bestBin);
                if (mid == start || mid == end) {
                    mid = (start + end) >>> 1;
                }
            } else if (count > MAX_LEAF_TRIS * 2) {
                // Fallback midpoint partition along longest centroid axis for degenerate SAH costs.
                float ex = cMaxX - cMinX, ey = cMaxY - cMinY, ez = cMaxZ - cMinZ;
                int axis = ex >= ey && ex >= ez ? 0 : ey >= ez ? 1 : 2;
                float cMin = axis == 0 ? cMinX : axis == 1 ? cMinY : cMinZ;
                float cMax = axis == 0 ? cMaxX : axis == 1 ? cMaxY : cMaxZ;
                float split = (cMin + cMax) * 0.5f;
                mid = partitionByPlane(start, end, axis, split);
                if (mid == start || mid == end) {
                    mid = (start + end) >>> 1;
                }
            } else {
                makeLeaf(node, start, count);
                return node;
            }

            int left = buildNode(start, mid);
            int right = buildNode(mid, end);
            int meta = node * 2;
            nodeMeta2[meta] = left;
            nodeMeta2[meta + 1] = right;
            return node;
        }

        /// Writes leaf metadata for {@code order[start..start+count)}.
        private void makeLeaf(int node, int start, int count) {
            int meta = node * 2;
            nodeMeta2[meta] = start;
            nodeMeta2[meta + 1] = -count;
        }

        /// Partitions triangles in-place into bins {@code < splitBin} and {@code >= splitBin}.
        private int partitionByBin(int start, int end, int axis, float cMin, float scale, int splitBin) {
            int i = start;
            int j = end - 1;
            while (i <= j) {
                int bin = Math.clamp((int) ((centroids[order[i] * 3 + axis] - cMin) * scale), 0, SAH_BINS - 1);
                if (bin < splitBin) {
                    i++;
                } else {
                    int tmp = order[i];
                    order[i] = order[j];
                    order[j] = tmp;
                    j--;
                }
            }
            return i;
        }

        /// Partitions triangles in-place around a centroid split plane.
        private int partitionByPlane(int start, int end, int axis, float split) {
            int i = start;
            int j = end - 1;
            while (i <= j) {
                if (centroids[order[i] * 3 + axis] < split) {
                    i++;
                } else {
                    int tmp = order[i];
                    order[i] = order[j];
                    order[j] = tmp;
                    j--;
                }
            }
            return i;
        }
    }
}
