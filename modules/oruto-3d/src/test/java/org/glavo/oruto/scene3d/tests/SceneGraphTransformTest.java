package org.glavo.oruto.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.Camera3D;
import org.glavo.oruto.scene3d.CameraNode3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InstanceBuffer3D;
import org.glavo.oruto.scene3d.InstancedMeshNode3D;
import org.glavo.oruto.scene3d.LightNode3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.PickHit3D;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Scene3DFlattener;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests for hierarchical scene graph nodes, {@link Transform3D}, instancing buffers/rasterization,
/// tangents, normal recomputation, and expanded {@link Primitives3D}.
@NotNullByDefault
class SceneGraphTransformTest {
    /// Verifies Transform3D matrix composition, Shepperd decomposition round-trip (including non-uniform scale,
    /// reflection, 180-degree rotations, and lerp).
    @Test
    void transform3DFromMatrixRoundTripAndLerp() {
        List<Transform3D> cases = List.of(
                Transform3D.IDENTITY,
                new Transform3D(new Vec3(3f, -4.5f, 7f), Quat.fromEulerYXZ(0.8f, -0.45f, 1.1f), new Vec3(2f, 0.5f, 3.5f)),
                // 180-degree rotation exercises non-positive-trace branches of Shepperd's method.
                new Transform3D(new Vec3(-1f, 2f, -3f), Quat.fromAxisAngle(Vec3.UNIT_X, (float) Math.PI), Vec3.ONE),
                new Transform3D(new Vec3(0f, 5f, 0f), Quat.fromAxisAngle(Vec3.UNIT_Y, (float) Math.PI), new Vec3(1f, 2f, 3f)),
                new Transform3D(new Vec3(1f, -2f, 4f), Quat.fromAxisAngle(Vec3.UNIT_Z, (float) Math.PI), new Vec3(4f, 1f, 2f)),
                // Negative-determinant reflection flips X scale sign.
                new Transform3D(new Vec3(2f, 1f, -1f), Quat.fromEulerYXZ(0.3f, 0.4f, -0.2f), new Vec3(-2f, 3f, 1.5f)));

        for (Transform3D expected : cases) {
            Mat4 original = expected.toMatrix();
            Transform3D decomposed = Transform3D.fromMatrix(original);
            Mat4 rebuilt = decomposed.toMatrix();
            assertMatrixNear(original, rebuilt, 1e-4f);
            assertVec3Near(expected.position(), decomposed.position(), 1e-4f);
        }

        // Verify lerp at endpoints and midpoint.
        Transform3D a = Transform3D.ofTranslation(new Vec3(0f, 0f, 0f));
        Transform3D b = new Transform3D(new Vec3(10f, 4f, -2f), Quat.fromAxisAngle(Vec3.UNIT_Y, (float) Math.PI * 0.5f), new Vec3(3f, 3f, 3f));
        assertVec3Near(a.position(), a.lerp(b, 0f).position(), 1e-5f);
        assertVec3Near(b.position(), a.lerp(b, 1f).position(), 1e-5f);
        Transform3D mid = a.lerp(b, 0.5f);
        assertVec3Near(new Vec3(5f, 2f, -1f), mid.position(), 1e-4f);
        assertVec3Near(new Vec3(2f, 2f, 2f), mid.scale(), 1e-4f);
        Vec3 rotated = mid.rotation().rotate(Vec3.UNIT_Z);
        assertVec3Near(new Vec3((float) Math.sin(Math.PI * 0.25), 0f, (float) Math.cos(Math.PI * 0.25)), rotated, 1e-4f);
    }

    /// Verifies nested Group3D transforms, visibility/pickability inheritance, CameraNode3D, LightNode3D,
    /// and Scene3D.worldBounds().
    @Test
    void nestedHierarchyInheritanceBoundsAndCameraLightNodes() {
        Mesh3D cube = Primitives3D.cube(1f);
        Material3D mat = Material3D.DEFAULT_LIT;

        MeshNode3D armTip = MeshNode3D.of("armTip", cube, mat, Transform3D.ofTranslation(new Vec3(2f, 0f, 0f)));
        Group3D shoulder = Group3D.builder("shoulder")
                .transform(new Transform3D(new Vec3(0f, 3f, 0f), Quat.fromAxisAngle(Vec3.UNIT_Y, (float) Math.PI * 0.5f), Vec3.ONE))
                .child(armTip)
                .build();

        MeshNode3D hiddenChild = MeshNode3D.of("hiddenChild", cube, mat, Transform3D.ofTranslation(new Vec3(100f, 0f, 0f)));
        Group3D hiddenGroup = Group3D.builder("hiddenGroup")
                .visible(false)
                .child(hiddenChild)
                .build();

        MeshNode3D unpickableChild = MeshNode3D.of("unpickableChild", cube, mat, Transform3D.ofTranslation(new Vec3(0f, 0f, 4f)));
        Group3D unpickableGroup = Group3D.builder("unpickableGroup")
                .pickable(false)
                .child(unpickableChild)
                .build();

        CameraNode3D camNode = CameraNode3D.perspective("mainCam", (float) Math.toRadians(60.0), 0.1f, 100f,
                Transform3D.ofTranslation(new Vec3(0f, 0f, 5f)));
        LightNode3D lightNode = LightNode3D.spot("keySpot", Color.WHITE, 2.5f, 20f, 0.2f, 0.5f,
                Transform3D.ofTranslation(new Vec3(1f, 2f, 3f)));
        assertEquals(LightNode3D.LightKind.SPOT, lightNode.kind());
        assertEquals(2.5f, lightNode.intensity(), 1e-6f);

        Group3D root = Group3D.builder("root")
                .child(shoulder)
                .child(hiddenGroup)
                .child(unpickableGroup)
                .child(camNode)
                .child(lightNode)
                .build();

        Camera3D cam = camNode.toWorldCamera(camNode.localTransform().toMatrix());
        assertInstanceOf(PerspectiveCamera.class, cam);
        assertVec3Near(new Vec3(0f, 0f, 5f), cam.position(), 1e-5f);
        assertVec3Near(new Vec3(0f, 0f, 4f), cam.target(), 1e-5f);

        // Rotating local +X by +90 deg around +Y maps (2, 0, 0) -> (0, 0, -2), then + (0, 3, 0) -> (0, 3, -2).
        Scene3D scene = Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, root);
        AABB bounds = scene.worldBounds();
        assertFalse(bounds.isEmpty());
        // Must exclude hiddenChild at x=100!
        assertTrue(bounds.max().x() < 2f, "Hidden subtree must not expand worldBounds()");
        assertEquals(3.5f, bounds.max().y(), 1e-3f);
        assertEquals(-2.5f, bounds.min().z(), 1e-3f);
        assertEquals(4.5f, bounds.max().z(), 1e-3f);

        // Flattener reuse check.
        Scene3DFlattener flattener = new Scene3DFlattener();
        assertEquals(2, flattener.flatten(scene, null));
        assertEquals("armTip", flattener.drawAt(0).id());
        assertVec3Near(new Vec3(0f, 3f, -2f), flattener.drawAt(0).worldTransform().transformPoint(Vec3.ZERO), 1e-4f);
        assertTrue(flattener.drawAt(0).pickable());
        assertEquals("unpickableChild", flattener.drawAt(1).id());
        assertFalse(flattener.drawAt(1).pickable());

        // Ray straight down -Z from (0, 3, 5) hits armTip; ray at (0, 0, 10) ignores unpickableChild.
        PickHit3D hit = Objects.requireNonNull(scene.pick(new Ray(new Vec3(0f, 3f, 5f), new Vec3(0f, 0f, -1f))));
        assertEquals("armTip", hit.node().id());
        assertEquals(-1, hit.instanceIndex());
        assertEquals(6.5f, hit.distance(), 1e-3f);
        assertNull(scene.pick(new Ray(new Vec3(0f, 0f, 10f), new Vec3(0f, 0f, -1f))));
    }

    /// Verifies InstanceBuffer3D 80-byte GPU packing and Software3DRasterizer per-instance tinting parity.
    @Test
    void instanceBufferPackingAndSoftwareRasterizerParity() {
        Color red = Color.srgb(1f, 0f, 0f);
        Color green = Color.srgb(0f, 1f, 0f);
        InstanceBuffer3D instances = InstanceBuffer3D.builder(2)
                .add(Transform3D.ofTranslation(new Vec3(-1f, 0f, 0f)), red)
                .add(Transform3D.ofTranslation(new Vec3(1f, 0f, 0f)), green)
                .build();
        assertEquals(2, instances.instanceCount());
        assertTrue(instances.hasColors());
        assertEquals(160L, instances.packedByteSize());

        byte[] packed = new byte[(int) instances.packedByteSize()];
        MemorySegment seg = MemorySegment.ofArray(packed);
        instances.writePacked80(seg, 0L);
        assertEquals(-1f, seg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 12L), 1e-6f); // row 0 col 3 = tx
        assertEquals(1f, seg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 64L), 1e-6f);  // red.r
        assertEquals(0f, seg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 68L), 1e-6f);  // red.g
        assertEquals(1f, seg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 80L + 12L), 1e-6f);
        assertEquals(0f, seg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 80L + 64L), 1e-6f); // green.r
        assertEquals(1f, seg.get(ValueLayout.JAVA_FLOAT_UNALIGNED, 80L + 68L), 1e-6f); // green.g

        Mesh3D cube = Primitives3D.cube(1.2f);
        Material3D unlit = Material3D.builder().lit(false).cullMode(GPUCullMode.BACK).build();
        InstancedMeshNode3D instNode = InstancedMeshNode3D.of("pair", cube, unlit, instances);
        OrthographicCamera cam = new OrthographicCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 2f, 0.1f, 20f);
        Scene3D scene = Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, Group3D.of("root", List.of(instNode)));

        Software3DRasterizer rast = new Software3DRasterizer(1);
        int[] pixels = rast.render(scene, 64, 64);
        int left = pixels[32 * 64 + 16];
        int right = pixels[32 * 64 + 48];
        assertEquals(0xff00_00ff, left, "Left instance must render pure red");
        assertEquals(0x00ff_00ff, right, "Right instance must render pure green");
    }

    /// Verifies tangent orthogonalization/handedness, flat vs smooth normal recomputation, and new Primitives3D.
    @Test
    void tangentsNormalsAndExpandedPrimitives() {
        Mesh3D sphere = Primitives3D.icosphere(1.5f, 2);
        assertEquals(20 * 16 * 3, sphere.indexCount());
        Mesh3D capsule = Primitives3D.capsule(0.5f, 1.5f, 16, 4);
        Mesh3D cone = Primitives3D.cone(0.8f, 2.0f, 16, true);
        Mesh3D wire = Primitives3D.boundingBoxWireframe(sphere.bounds(), Color.srgb(1f, 1f, 0f));
        assertEquals(GPUTopology.LINES, wire.topology());
        assertEquals(24, wire.indexCount(), "Wireframe box must have 12 line edges (24 indices)");
        assertEquals(0, Primitives3D.boundingBoxWireframe(AABB.EMPTY).indexCount());

        for (Mesh3D m : List.of(sphere, capsule, cone)) {
            assertTrue(m.vertexCount() > 0);
            assertTrue(m.indexCount() > 0);
            assertFalse(m.hasTangents());

            Mesh3D withTangents = m.computeTangents();
            assertTrue(withTangents.hasTangents());
            assertNotEquals(m.revisionId(), withTangents.revisionId());
            assertArrayEquals(m.vertexData(), withTangents.vertexData(), "computeTangents must not mutate canonical 64-byte vertex layout");
            for (int i = 0; i < withTangents.vertexCount(); i++) {
                int o = i * Mesh3D.FLOATS_PER_VERTEX;
                Vec3 n = new Vec3(withTangents.vertexFloat(o + 4), withTangents.vertexFloat(o + 5), withTangents.vertexFloat(o + 6)).normalized();
                Vec4 t4 = withTangents.tangentAt(i);
                Vec3 t = t4.xyz();
                assertEquals(1f, t.length(), 1e-3f, "Tangent must be unit length");
                assertEquals(0f, n.dot(t), 1e-3f, "Tangent must be orthogonal to vertex normal");
                assertTrue(t4.w() == 1f || t4.w() == -1f, "Tangent handedness must be +/-1");
            }

            float[] buf = new float[withTangents.vertexCount() * 4];
            withTangents.copyTangentsTo(MemorySegment.ofArray(buf), 0L);
            assertEquals(withTangents.tangentAt(0).x(), buf[0], 1e-6f);
        }

        // Verify flat vs smooth normal recomputation on icosphere.
        Mesh3D flat = sphere.withComputedNormals(false);
        assertEquals(sphere.indexCount(), flat.vertexCount(), "Flat normals must unshare vertices per triangle");
        assertFalse(flat.hasTangents());
        for (int t = 0; t < flat.indexCount(); t += 3) {
            int o0 = flat.indexAt(t) * Mesh3D.FLOATS_PER_VERTEX;
            int o1 = flat.indexAt(t + 1) * Mesh3D.FLOATS_PER_VERTEX;
            int o2 = flat.indexAt(t + 2) * Mesh3D.FLOATS_PER_VERTEX;
            Vec3 p0 = new Vec3(flat.vertexFloat(o0), flat.vertexFloat(o0 + 1), flat.vertexFloat(o0 + 2));
            Vec3 p1 = new Vec3(flat.vertexFloat(o1), flat.vertexFloat(o1 + 1), flat.vertexFloat(o1 + 2));
            Vec3 p2 = new Vec3(flat.vertexFloat(o2), flat.vertexFloat(o2 + 1), flat.vertexFloat(o2 + 2));
            Vec3 expectedFaceN = p1.sub(p0).cross(p2.sub(p0)).normalized();
            Vec3 n0 = new Vec3(flat.vertexFloat(o0 + 4), flat.vertexFloat(o0 + 5), flat.vertexFloat(o0 + 6));
            Vec3 n1 = new Vec3(flat.vertexFloat(o1 + 4), flat.vertexFloat(o1 + 5), flat.vertexFloat(o1 + 6));
            Vec3 n2 = new Vec3(flat.vertexFloat(o2 + 4), flat.vertexFloat(o2 + 5), flat.vertexFloat(o2 + 6));
            assertVec3Near(expectedFaceN, n0, 1e-4f);
            assertVec3Near(expectedFaceN, n1, 1e-4f);
            assertVec3Near(expectedFaceN, n2, 1e-4f);
        }
        Mesh3D smooth = sphere.withComputedNormals(true);
        assertEquals(sphere.vertexCount(), smooth.vertexCount(), "Smooth normals preserve vertex sharing");
        for (int i = 0; i < smooth.vertexCount(); i++) {
            int o = i * Mesh3D.FLOATS_PER_VERTEX;
            Vec3 p = new Vec3(smooth.vertexFloat(o), smooth.vertexFloat(o + 1), smooth.vertexFloat(o + 2)).normalized();
            Vec3 n = new Vec3(smooth.vertexFloat(o + 4), smooth.vertexFloat(o + 5), smooth.vertexFloat(o + 6));
            assertEquals(1f, n.length(), 1e-4f);
            assertTrue(p.dot(n) > 0.999f, "Smooth normal on icosphere must align closely with outward radial direction");
            assertVec3Near(p, n, 0.05f);
        }
    }

    private static void assertVec3Near(Vec3 expected, Vec3 actual, float eps) {
        assertEquals(expected.x(), actual.x(), eps, "x mismatch");
        assertEquals(expected.y(), actual.y(), eps, "y mismatch");
        assertEquals(expected.z(), actual.z(), eps, "z mismatch");
    }

    private static void assertMatrixNear(Mat4 a, Mat4 b, float eps) {
        assertEquals(a.m00, b.m00, eps); assertEquals(a.m01, b.m01, eps); assertEquals(a.m02, b.m02, eps); assertEquals(a.m03, b.m03, eps);
        assertEquals(a.m10, b.m10, eps); assertEquals(a.m11, b.m11, eps); assertEquals(a.m12, b.m12, eps); assertEquals(a.m13, b.m13, eps);
        assertEquals(a.m20, b.m20, eps); assertEquals(a.m21, b.m21, eps); assertEquals(a.m22, b.m22, eps); assertEquals(a.m23, b.m23, eps);
        assertEquals(a.m30, b.m30, eps); assertEquals(a.m31, b.m31, eps); assertEquals(a.m32, b.m32, eps); assertEquals(a.m33, b.m33, eps);
    }
}
