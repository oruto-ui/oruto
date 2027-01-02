package org.glavo.oruto.scene3d.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.MeshSortState;
import org.glavo.oruto.spi.gpu.GPUCullMode;
import org.glavo.oruto.spi.gpu.GPUTopology;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests camera-relative translucent index sorting via {@link MeshSortState} and {@link Software3DRasterizer} parity.
@NotNullByDefault
class TranslucentMeshSortStateTest {
    /// Builds a single two-layer translucent mesh: red layer at z = +0.5 and blue layer at z = -0.5.
    private static Mesh3D twoLayerTranslucentMesh() {
        var b = Mesh3D.builder(GPUTopology.TRIANGLES);
        Color red = Color.srgb(1f, 0f, 0f, 0.5f);
        Color blue = Color.srgb(0f, 0f, 1f, 0.5f);
        // Layer 0 (red, z = +0.5)
        int r0 = b.vertex(new Vec3(-1f, -1f, 0.5f), Vec3.UNIT_Z, 0f, 0f, red);
        int r1 = b.vertex(new Vec3(1f, -1f, 0.5f), Vec3.UNIT_Z, 1f, 0f, red);
        int r2 = b.vertex(new Vec3(1f, 1f, 0.5f), Vec3.UNIT_Z, 1f, 1f, red);
        int r3 = b.vertex(new Vec3(-1f, 1f, 0.5f), Vec3.UNIT_Z, 0f, 1f, red);
        b.quad(r0, r1, r2, r3);
        // Layer 1 (blue, z = -0.5)
        int b0 = b.vertex(new Vec3(-1f, -1f, -0.5f), Vec3.UNIT_Z, 0f, 0f, blue);
        int b1 = b.vertex(new Vec3(1f, -1f, -0.5f), Vec3.UNIT_Z, 1f, 0f, blue);
        int b2 = b.vertex(new Vec3(1f, 1f, -0.5f), Vec3.UNIT_Z, 1f, 1f, blue);
        int b3 = b.vertex(new Vec3(-1f, 1f, -0.5f), Vec3.UNIT_Z, 0f, 1f, blue);
        b.quad(b0, b1, b2, b3);
        return b.build();
    }

    /// Verifies index re-sorting reverses order across opposite viewpoints without mutating Mesh3D,
    /// and skips redundant sorts within the configured epsilon.
    @Test
    void sortStateReordersWithoutMutatingMeshAndHonorsEpsilon() {
        Mesh3D mesh = twoLayerTranslucentMesh();
        long originalRevision = mesh.revisionId();
        float[] originalVertices = mesh.vertexData();
        int[] originalIndices = mesh.indices();

        MeshSortState sortState = new MeshSortState(1e-2f, (float) Math.toRadians(1.0));
        assertTrue(sortState.sortIfNeeded(mesh, new Vec3(0f, 0f, 5f)));
        assertEquals(1L, sortState.revision());
        assertEquals(12, sortState.indexCount());
        // From +Z, blue layer (vertices 4..7 at z = -0.5) is farther and must be drawn FIRST.
        assertTrue(sortState.indexAt(0) >= 4, "Blue layer must appear before red layer when viewed from +Z");
        assertTrue(sortState.indexAt(6) < 4, "Red layer must appear last when viewed from +Z");

        // Stationary / tiny movement within epsilon skips sorting.
        assertFalse(sortState.sortIfNeeded(mesh, new Vec3(0f, 0f, 5f)));
        assertFalse(sortState.sortIfNeeded(mesh, new Vec3(0.001f, 0f, 5.001f)));
        assertEquals(1L, sortState.revision());

        // Orbiting to -Z flips the order so red (vertices 0..3 at z = +0.5) is drawn FIRST.
        assertTrue(sortState.sortIfNeeded(mesh, new Vec3(0f, 0f, -5f)));
        assertEquals(2L, sortState.revision());
        assertTrue(sortState.indexAt(0) < 4, "Red layer must appear before blue layer when viewed from -Z");
        assertTrue(sortState.indexAt(6) >= 4, "Blue layer must appear last when viewed from -Z");

        // Verify copyIndicesTo exports the exact sorted indices.
        int[] copied = new int[sortState.indexCount()];
        sortState.copyIndicesTo(MemorySegment.ofArray(copied), 0L);
        for (int i = 0; i < copied.length; i++) {
            assertEquals(sortState.sortedIndices()[i], copied[i]);
        }

        // Source Mesh3D must be completely untouched.
        assertEquals(originalRevision, mesh.revisionId());
        assertArrayEquals(originalVertices, mesh.vertexData());
        assertArrayEquals(originalIndices, mesh.indices());

        // Verify non-identity world matrix overload transforms world camera into local space.
        Mat4 translated = Mat4.translation(0f, 0f, 10f);
        assertTrue(sortState.sortIfNeeded(mesh, translated, new Vec3(0f, 0f, 15f)));
        assertTrue(sortState.indexAt(0) >= 4, "World camera at +15 viewing mesh at +10 equals local camera +5");
    }

    /// Confirms Software3DRasterizer blends the front-most translucent layer over the back layer
    /// from both +Z (red over blue) and -Z (blue over red) inside a single Mesh3D.
    @Test
    void softwareRasterizerBlendsSortedTranslucentLayersFromBothSides() {
        Mesh3D mesh = twoLayerTranslucentMesh();
        Material3D glass = Material3D.builder()
                .lit(false)
                .transparent(true)
                .cullMode(GPUCullMode.NONE)
                .build();
        Node3D node = Node3D.of("layers", mesh, glass, Mat4.IDENTITY);
        Software3DRasterizer rast = new Software3DRasterizer(1);

        OrthographicCamera camPosZ = new OrthographicCamera(new Vec3(0f, 0f, 5f), Vec3.ZERO, Vec3.UNIT_Y, 1f, 0.1f, 20f);
        OrthographicCamera camNegZ = new OrthographicCamera(new Vec3(0f, 0f, -5f), Vec3.ZERO, Vec3.UNIT_Y, 1f, 0.1f, 20f);

        int[] fromPosZ = rast.render(new Scene3D(camPosZ, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(node)), 8, 8);
        int[] fromNegZ = rast.render(new Scene3D(camNegZ, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of(node)), 8, 8);

        int pxPosZ = fromPosZ[4 * 8 + 4];
        int rPosZ = (pxPosZ >>> 24) & 0xff;
        int bPosZ = (pxPosZ >>> 8) & 0xff;
        assertTrue(rPosZ > bPosZ, "From +Z, red front layer over blue back layer must be red-dominant: "
                + Integer.toHexString(pxPosZ));

        int pxNegZ = fromNegZ[4 * 8 + 4];
        int rNegZ = (pxNegZ >>> 24) & 0xff;
        int bNegZ = (pxNegZ >>> 8) & 0xff;
        assertTrue(bNegZ > rNegZ, "From -Z, blue front layer over red back layer must be blue-dominant: "
                + Integer.toHexString(pxNegZ));
    }
}
