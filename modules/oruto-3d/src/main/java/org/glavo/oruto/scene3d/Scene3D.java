package org.glavo.oruto.scene3d;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshBVH;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable snapshot of a complete 3D scene ready for rendering and ray picking.
///
/// Supports both legacy flat {@link #nodes()} and an optional hierarchical {@link #root()} {@link Group3D}.
@NotNullByDefault
public record Scene3D(Camera3D camera, LightRig3D lights, Color backgroundColor,
                      @Unmodifiable List<Node3D> nodes, @Nullable Group3D root) {
    /// Copies node list immutably and validates non-null members.
    public Scene3D {
        Objects.requireNonNull(camera);
        Objects.requireNonNull(lights);
        Objects.requireNonNull(backgroundColor);
        nodes = List.copyOf(nodes);
    }

    /// Backward-compatible 4-argument constructor for flat scene node lists.
    public Scene3D(Camera3D camera, LightRig3D lights, Color backgroundColor,
                   @Unmodifiable List<Node3D> nodes) {
        this(camera, lights, backgroundColor, nodes, null);
    }

    /// Creates a scene driven by a hierarchical {@link Group3D} scene graph.
    public static Scene3D ofGraph(Camera3D camera, LightRig3D lights, Color backgroundColor, Group3D root) {
        return new Scene3D(camera, lights, backgroundColor, List.of(), Objects.requireNonNull(root));
    }

    /// Returns a copy of this scene with an updated hierarchical {@link #root()}.
    public Scene3D withRoot(@Nullable Group3D nextRoot) {
        return new Scene3D(camera, lights, backgroundColor, nodes, nextRoot);
    }

    /// Computes the union of world-space bounding boxes across all visible nodes in both {@link #nodes()} and {@link #root()}.
    public AABB worldBounds() {
        AABB box = AABB.EMPTY;
        for (int i = 0; i < nodes.size(); i++) {
            Node3D node = nodes.get(i);
            if (node.visible()) {
                box = box.union(node.worldBounds());
            }
        }
        if (root != null && root.visible()) {
            Scene3DFlattener flattener = new Scene3DFlattener();
            // Flatten only the hierarchy to avoid double-visiting flat nodes.
            Scene3D graphOnly = new Scene3D(camera, lights, backgroundColor, List.of(), root);
            int drawCount = flattener.flatten(graphOnly, null);
            for (int i = 0; i < drawCount; i++) {
                Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(i);
                box = box.union(draw.localBounds().transformed(draw.worldTransform()));
            }
        }
        return box;
    }

    /// Casts {@code ray} against all visible pickable triangle nodes (flat and hierarchical, including instanced nodes)
    /// and returns the closest hit, or {@code null}.
    ///
    /// Meshes with at least {@link MeshBVH#MIN_TRIANGLES_FOR_BVH} triangles automatically build and traverse a lazy
    /// {@link MeshBVH} in local space.
    public @Nullable PickHit3D pick(Ray ray) {
        Objects.requireNonNull(ray);
        Scene3DFlattener flattener = new Scene3DFlattener();
        int drawCount = flattener.flatten(this, null);

        @Nullable PickHit3D best = null;
        float bestDist = Float.POSITIVE_INFINITY;

        for (int d = 0; d < drawCount; d++) {
            Scene3DFlattener.FlattenedDraw draw = flattener.drawAt(d);
            if (!draw.pickable()) continue;
            Mesh3D mesh = draw.mesh();
            if (mesh.topology() != GPUTopology.TRIANGLES || mesh.indexCount() == 0) continue;

            Mat4 baseWorld = draw.worldTransform();
            float coarseT = ray.intersectAABB(draw.localBounds().transformed(baseWorld));
            if (!Float.isFinite(coarseT) || coarseT > bestDist) continue;

            @Nullable InstanceBuffer3D instances = draw.instances();
            if (instances == null) {
                @Nullable PickHit3D hit = pickSingleMesh(
                        ray, draw, mesh, draw.material(), baseWorld, -1, bestDist);
                if (hit != null && hit.distance() < bestDist) {
                    bestDist = hit.distance();
                    best = hit;
                }
            } else {
                int instCount = instances.instanceCount();
                AABB meshLocalBounds = mesh.bounds();
                for (int i = 0; i < instCount; i++) {
                    Mat4 instWorld = baseWorld.multiply(instances.matrixAt(i));
                    float instBoxT = ray.intersectAABB(meshLocalBounds.transformed(instWorld));
                    if (!Float.isFinite(instBoxT) || instBoxT > bestDist) continue;
                    @Nullable PickHit3D hit = pickSingleMesh(
                            ray, draw, mesh, draw.material(), instWorld, i, bestDist);
                    if (hit != null && hit.distance() < bestDist) {
                        bestDist = hit.distance();
                        best = hit;
                    }
                }
            }
        }
        return best;
    }

    /// Tests {@code ray} against a single mesh instance at {@code worldMatrix}, using {@link MeshBVH} when available.
    private static @Nullable PickHit3D pickSingleMesh(Ray ray, Scene3DFlattener.FlattenedDraw draw,
                                                      Mesh3D mesh, Material3D material, Mat4 worldMatrix,
                                                      int instanceIndex, float bestDist) {
        GPUCullMode cull = material.cullMode();
        boolean cullFace = cull != GPUCullMode.NONE;
        @Nullable Mat4 inv = worldMatrix.invert();
        if (inv != null) {
            Vec3 localOrigin = inv.transformPoint(ray.origin());
            Vec3 localDir = inv.transformDirection(ray.direction());
            float localDirLen = localDir.length();
            if (localDirLen > 1e-8f && Float.isFinite(localDirLen)) {
                Ray localRay = new Ray(localOrigin, localDir);
                // In local space, det(M) cancels between world and inverse-transformed ray, leaving only FRONT vs BACK.
                boolean swapLocal = cull == GPUCullMode.FRONT;
                float maxLocalT = Float.isFinite(bestDist)
                        ? bestDist * localDirLen * 1.0001f + 1e-4f
                        : Float.POSITIVE_INFINITY;

                @Nullable MeshBVH bvh = mesh.bvh();
                @Nullable MeshBVH.Hit localHit = bvh != null
                        ? bvh.intersect(mesh, localRay, cullFace, swapLocal, maxLocalT)
                        : intersectBruteForce(mesh, localRay, cullFace, swapLocal, maxLocalT);
                if (localHit == null) return null;

                Vec3 worldPoint = worldMatrix.transformPoint(localRay.pointAt(localHit.distance()));
                float worldDist = worldPoint.sub(ray.origin()).dot(ray.direction());
                if (!(worldDist > 1e-6f) || !Float.isFinite(worldDist) || worldDist >= bestDist) {
                    return null;
                }
                Vec3 worldNormal = triangleWorldNormal(mesh, localHit.triangleIndex(), worldMatrix, ray.direction());
                Node3D hitNode = resolveHitNode(draw, worldMatrix, instanceIndex);
                return new PickHit3D(hitNode, localHit.triangleIndex(), worldDist, worldPoint, worldNormal,
                        instanceIndex, localHit.barycentric(), localHit.u(), localHit.v());
            }
        }

        // Singular transform fallback: test triangles directly in world space.
        return pickWorldSpaceFallback(ray, draw, mesh, cull, worldMatrix, instanceIndex, bestDist);
    }

    /// Computes exact Möller–Trumbore brute-force intersection matching {@link MeshBVH#intersect} rules identically.
    private static @Nullable MeshBVH.Hit intersectBruteForce(Mesh3D mesh, Ray localRay,
                                                             boolean cullBackFace, boolean swapWinding,
                                                             float maxDistance) {
        Vec3 rayOrigin = localRay.origin();
        Vec3 rayDir = localRay.direction();
        float bestT = maxDistance;
        int bestTri = -1;
        float bestB1 = 0f, bestB2 = 0f;

        int idxCount = mesh.indexCount();
        for (int t = 0; t < idxCount; t += 3) {
            int o0 = mesh.indexAt(t) * Mesh3D.FLOATS_PER_VERTEX;
            int o1 = mesh.indexAt(t + 1) * Mesh3D.FLOATS_PER_VERTEX;
            int o2 = mesh.indexAt(t + 2) * Mesh3D.FLOATS_PER_VERTEX;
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
            float hitT = e2.dot(qvec) * invDet;
            if (hitT > 1e-6f && hitT < bestT) {
                bestT = hitT;
                bestTri = t / 3;
                if (swapWinding) {
                    bestB1 = v;
                    bestB2 = u;
                } else {
                    bestB1 = u;
                    bestB2 = v;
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
        return new MeshBVH.Hit(bestTri, bestT, new Vec3(b0, bestB1, bestB2), texU, texV);
    }

    /// World-space triangle intersection fallback used only when a node transform is singular.
    private static @Nullable PickHit3D pickWorldSpaceFallback(Ray ray, Scene3DFlattener.FlattenedDraw draw,
                                                              Mesh3D mesh, GPUCullMode cull, Mat4 model,
                                                              int instanceIndex, float bestDist) {
        double det3 = model.m00 * ((double) model.m11 * model.m22 - (double) model.m12 * model.m21)
                - model.m01 * ((double) model.m10 * model.m22 - (double) model.m12 * model.m20)
                + model.m02 * ((double) model.m10 * model.m21 - (double) model.m11 * model.m20);
        boolean flipWinding = det3 < 0.0;
        boolean cullFace = cull != GPUCullMode.NONE;
        boolean swapForTest = (cull == GPUCullMode.FRONT) ^ flipWinding;

        float bestT = bestDist;
        @Nullable PickHit3D best = null;
        int idxCount = mesh.indexCount();
        for (int t = 0; t < idxCount; t += 3) {
            int o0 = mesh.indexAt(t) * Mesh3D.FLOATS_PER_VERTEX;
            int o1 = mesh.indexAt(t + 1) * Mesh3D.FLOATS_PER_VERTEX;
            int o2 = mesh.indexAt(t + 2) * Mesh3D.FLOATS_PER_VERTEX;
            Vec3 v0 = model.transformPoint(new Vec3(mesh.vertexFloat(o0), mesh.vertexFloat(o0 + 1), mesh.vertexFloat(o0 + 2)));
            Vec3 v1 = model.transformPoint(new Vec3(mesh.vertexFloat(o1), mesh.vertexFloat(o1 + 1), mesh.vertexFloat(o1 + 2)));
            Vec3 v2 = model.transformPoint(new Vec3(mesh.vertexFloat(o2), mesh.vertexFloat(o2 + 1), mesh.vertexFloat(o2 + 2)));
            Vec3 tv1 = swapForTest ? v2 : v1;
            Vec3 tv2 = swapForTest ? v1 : v2;

            Vec3 e1 = tv1.sub(v0);
            Vec3 e2 = tv2.sub(v0);
            Vec3 pvec = ray.direction().cross(e2);
            float det = e1.dot(pvec);
            if (cullFace) {
                if (det < 1e-7f) continue;
            } else {
                if (Math.abs(det) < 1e-7f) continue;
            }
            float invDet = 1f / det;
            Vec3 tvec = ray.origin().sub(v0);
            float u = tvec.dot(pvec) * invDet;
            if (u < 0f || u > 1f) continue;
            Vec3 qvec = tvec.cross(e1);
            float v = ray.direction().dot(qvec) * invDet;
            if (v < 0f || u + v > 1f) continue;
            float hitT = e2.dot(qvec) * invDet;
            if (hitT > 1e-6f && Float.isFinite(hitT) && hitT < bestT) {
                bestT = hitT;
                float b1 = swapForTest ? v : u;
                float b2 = swapForTest ? u : v;
                float b0 = 1f - b1 - b2;
                float texU = b0 * mesh.vertexFloat(o0 + 8) + b1 * mesh.vertexFloat(o1 + 8) + b2 * mesh.vertexFloat(o2 + 8);
                float texV = b0 * mesh.vertexFloat(o0 + 9) + b1 * mesh.vertexFloat(o1 + 9) + b2 * mesh.vertexFloat(o2 + 9);
                Vec3 point = ray.pointAt(hitT);
                Vec3 normal = v1.sub(v0).cross(v2.sub(v0)).normalized();
                if (normal.lengthSquared() < 0.5f) normal = Vec3.UNIT_Y;
                if (normal.dot(ray.direction()) > 0f) normal = normal.negate();
                best = new PickHit3D(resolveHitNode(draw, model, instanceIndex), t / 3, hitT, point, normal,
                        instanceIndex, new Vec3(b0, b1, b2), texU, texV);
            }
        }
        return best;
    }

    /// Computes the world-space geometric face normal oriented toward {@code rayDirection}.
    private static Vec3 triangleWorldNormal(Mesh3D mesh, int triIndex, Mat4 worldMatrix, Vec3 rayDirection) {
        int idx = triIndex * 3;
        int o0 = mesh.indexAt(idx) * Mesh3D.FLOATS_PER_VERTEX;
        int o1 = mesh.indexAt(idx + 1) * Mesh3D.FLOATS_PER_VERTEX;
        int o2 = mesh.indexAt(idx + 2) * Mesh3D.FLOATS_PER_VERTEX;
        Vec3 v0 = worldMatrix.transformPoint(new Vec3(mesh.vertexFloat(o0), mesh.vertexFloat(o0 + 1), mesh.vertexFloat(o0 + 2)));
        Vec3 v1 = worldMatrix.transformPoint(new Vec3(mesh.vertexFloat(o1), mesh.vertexFloat(o1 + 1), mesh.vertexFloat(o1 + 2)));
        Vec3 v2 = worldMatrix.transformPoint(new Vec3(mesh.vertexFloat(o2), mesh.vertexFloat(o2 + 1), mesh.vertexFloat(o2 + 2)));
        Vec3 normal = v1.sub(v0).cross(v2.sub(v0)).normalized();
        if (normal.lengthSquared() < 0.5f) normal = Vec3.UNIT_Y;
        if (normal.dot(rayDirection) > 0f) normal = normal.negate();
        return normal;
    }

    /// Returns the original {@link Node3D} for flat hits, or synthesizes a wrapper with the resolved world matrix.
    private static Node3D resolveHitNode(Scene3DFlattener.FlattenedDraw draw, Mat4 worldMatrix, int instanceIndex) {
        @Nullable Node3D legacy = draw.legacyNode();
        if (legacy != null && instanceIndex < 0) return legacy;
        return new Node3D(draw.id(), draw.mesh(), draw.material(), worldMatrix, true, draw.pickable(), draw.userData());
    }
}
