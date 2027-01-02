package org.glavo.oruto.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InstanceBuffer3D;
import org.glavo.oruto.scene3d.InstancedMeshNode3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.PickHit3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshBVH;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/// Accuracy and performance verification for lazy {@link MeshBVH} ray picking across single and instanced meshes.
@NotNullByDefault
class MeshBVHPickTest {
    /// Verifies small meshes skip BVH creation, while 10k+ triangle meshes match brute-force Möller–Trumbore
    /// bit-for-bit across hundreds of rays and achieve > 10x speedup.
    @Test
    void bvhMatchesBruteForceBitForBitAndAcceleratesPicking() {
        // Small mesh stays BVH-free.
        Mesh3D cube = Primitives3D.cube(1f);
        assertNull(cube.bvh(), "Meshes below MIN_TRIANGLES_FOR_BVH must not allocate a BVH");

        // Subdivisions = 5 -> 20 * 4^5 = 20,480 triangles.
        Mesh3D denseSphere = Primitives3D.icosphere(2.0f, 5);
        assertTrue(denseSphere.indexCount() / 3 >= 10_000);
        MeshBVH bvh = Objects.requireNonNull(denseSphere.bvh());
        assertEquals(denseSphere.indexCount() / 3, bvh.triangleCount());
        assertSame(bvh, denseSphere.bvh(), "MeshBVH must be lazily cached");

        Random rng = new Random(0x5EED_216L);
        Ray[] rays = new Ray[256];
        for (int i = 0; i < rays.length; i++) {
            // Mix hits through the sphere and misses outside the radius.
            float ox = (rng.nextFloat() - 0.5f) * 6f;
            float oy = (rng.nextFloat() - 0.5f) * 6f;
            float oz = 6f;
            float tx = (rng.nextFloat() - 0.5f) * 4.5f;
            float ty = (rng.nextFloat() - 0.5f) * 4.5f;
            float tz = 0f;
            rays[i] = new Ray(new Vec3(ox, oy, oz), new Vec3(tx - ox, ty - oy, tz - oz));
        }

        // Exact bit-for-bit comparison across cull/swap combinations.
        int hitCount = 0;
        for (boolean cullBack : new boolean[] {true, false}) {
            for (boolean swap : new boolean[] {false, true}) {
                for (Ray ray : rays) {
                    @Nullable MeshBVH.Hit bvhHit = bvh.intersect(denseSphere, ray, cullBack, swap, Float.POSITIVE_INFINITY);
                    @Nullable MeshBVH.Hit bruteHit = bruteForce(denseSphere, ray, cullBack, swap);
                    if (bruteHit == null) {
                        assertNull(bvhHit);
                    } else {
                        hitCount++;
                        assertNotNull(bvhHit);
                        assertEquals(bruteHit.triangleIndex(), bvhHit.triangleIndex());
                        assertEquals(Float.floatToRawIntBits(bruteHit.distance()), Float.floatToRawIntBits(bvhHit.distance()),
                                "BVH distance must match brute-force bit-for-bit");
                        assertEquals(Float.floatToRawIntBits(bruteHit.barycentric().x()),
                                Float.floatToRawIntBits(bvhHit.barycentric().x()));
                        assertEquals(Float.floatToRawIntBits(bruteHit.barycentric().y()),
                                Float.floatToRawIntBits(bvhHit.barycentric().y()));
                        assertEquals(Float.floatToRawIntBits(bruteHit.barycentric().z()),
                                Float.floatToRawIntBits(bvhHit.barycentric().z()));
                        assertEquals(Float.floatToRawIntBits(bruteHit.u()), Float.floatToRawIntBits(bvhHit.u()));
                        assertEquals(Float.floatToRawIntBits(bruteHit.v()), Float.floatToRawIntBits(bvhHit.v()));
                    }
                }
            }
        }
        assertTrue(hitCount > 200, "Expected substantial ray hit coverage");

        // Warmup both paths before benchmarking.
        int sink = 0;
        for (int w = 0; w < 3; w++) {
            for (Ray ray : rays) {
                if (bvh.intersect(denseSphere, ray, true, false, Float.POSITIVE_INFINITY) != null) sink++;
                if (bruteForce(denseSphere, ray, true, false) != null) sink++;
            }
        }

        long t0 = System.nanoTime();
        for (int rep = 0; rep < 4; rep++) {
            for (Ray ray : rays) {
                if (bvh.intersect(denseSphere, ray, true, false, Float.POSITIVE_INFINITY) != null) sink++;
            }
        }
        long bvhNanos = System.nanoTime() - t0;

        long t1 = System.nanoTime();
        for (int rep = 0; rep < 4; rep++) {
            for (Ray ray : rays) {
                if (bruteForce(denseSphere, ray, true, false) != null) sink++;
            }
        }
        long bruteNanos = System.nanoTime() - t1;

        assertTrue(sink > 0);
        double speedup = (double) bruteNanos / Math.max(1L, bvhNanos);
        assertTrue(speedup > 10.0, "Expected BVH speedup > 10x on 20k-tri mesh, got " + speedup + "x");
    }

    /// Verifies instanced picking returns exact instanceIndex, barycentric coordinates, and interpolated UVs.
    @Test
    void instancedPickingReturnsInstanceIndexBarycentricAndUV() {
        Mesh3D mesh = Primitives3D.icosphere(0.8f, 3); // 1,280 tris -> BVH enabled
        InstanceBuffer3D instances = InstanceBuffer3D.builder(3)
                .add(Transform3D.ofTranslation(new Vec3(-3f, 0f, 0f)))
                .add(Transform3D.ofTranslation(new Vec3(0f, 0f, 0f)))
                .add(Transform3D.ofTranslation(new Vec3(3f, 0f, 0f)))
                .build();
        Material3D mat = Material3D.builder().cullMode(GPUCullMode.BACK).build();
        InstancedMeshNode3D node = InstancedMeshNode3D.of("spheres", mesh, mat, instances);
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 10f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 50f);
        Scene3D scene = Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, Group3D.of("root", List.of(node)));

        float[] expectedX = {-3f, 0f, 3f};
        for (int expectedIdx = 0; expectedIdx < expectedX.length; expectedIdx++) {
            Ray ray = new Ray(new Vec3(expectedX[expectedIdx], 0.1f, 10f), new Vec3(0f, 0f, -1f));
            PickHit3D hit = Objects.requireNonNull(scene.pick(ray));
            assertEquals("spheres", hit.node().id());
            assertEquals(expectedIdx, hit.instanceIndex());
            assertTrue(hit.distance() > 9.1f && hit.distance() < 9.3f);
            float bSum = hit.barycentric().x() + hit.barycentric().y() + hit.barycentric().z();
            assertEquals(1f, bSum, 1e-4f);
            assertTrue(hit.barycentric().x() >= 0f && hit.barycentric().y() >= 0f && hit.barycentric().z() >= 0f);

            // Confirm interpolated UVs match the triangle vertices weighted by barycentric coordinates.
            int idx = hit.triangleIndex() * 3;
            int o0 = mesh.indexAt(idx) * Mesh3D.FLOATS_PER_VERTEX;
            int o1 = mesh.indexAt(idx + 1) * Mesh3D.FLOATS_PER_VERTEX;
            int o2 = mesh.indexAt(idx + 2) * Mesh3D.FLOATS_PER_VERTEX;
            float u = hit.barycentric().x() * mesh.vertexFloat(o0 + 8)
                    + hit.barycentric().y() * mesh.vertexFloat(o1 + 8)
                    + hit.barycentric().z() * mesh.vertexFloat(o2 + 8);
            float v = hit.barycentric().x() * mesh.vertexFloat(o0 + 9)
                    + hit.barycentric().y() * mesh.vertexFloat(o1 + 9)
                    + hit.barycentric().z() * mesh.vertexFloat(o2 + 9);
            assertEquals(u, hit.u(), 1e-5f);
            assertEquals(v, hit.v(), 1e-5f);
        }

        // Miss between instances.
        assertNull(scene.pick(new Ray(new Vec3(1.5f, 0f, 10f), new Vec3(0f, 0f, -1f))));
    }

    /// Reference linear Möller–Trumbore scan matching {@link MeshBVH#intersect} math identically.
    private static @Nullable MeshBVH.Hit bruteForce(Mesh3D mesh, Ray ray, boolean cullBackFace, boolean swapWinding) {
        Vec3 o = ray.origin();
        Vec3 d = ray.direction();
        float bestT = Float.POSITIVE_INFINITY;
        int bestTri = -1;
        float bestB1 = 0f, bestB2 = 0f;
        for (int t = 0; t < mesh.indexCount(); t += 3) {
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
            Vec3 pvec = d.cross(e2);
            float det = e1.dot(pvec);
            if (cullBackFace) {
                if (det < 1e-7f) continue;
            } else {
                if (Math.abs(det) < 1e-7f) continue;
            }
            float invDet = 1f / det;
            Vec3 tvec = o.sub(v0);
            float u = tvec.dot(pvec) * invDet;
            if (u < 0f || u > 1f) continue;
            Vec3 qvec = tvec.cross(e1);
            float v = d.dot(qvec) * invDet;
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
}
