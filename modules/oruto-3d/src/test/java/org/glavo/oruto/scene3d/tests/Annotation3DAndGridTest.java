package org.glavo.oruto.scene3d.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.scene3d.AnchorGravity;
import org.glavo.oruto.scene3d.Annotation3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InfiniteGrid3D;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.Material3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.WireframeMeshCache;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.glavo.oruto.scene3d.mesh.Primitives3D;
import org.glavo.oruto.spi.gpu.GPUTopology;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link Annotation3D}, {@link AnchorGravity}, {@link InfiniteGrid3D}, and {@link WireframeMeshCache}.
@NotNullByDefault
final class Annotation3DAndGridTest {
    /// Dummy widget spec used strictly for annotation descriptor construction.
    private static WidgetSpec dummySpec() {
        return () -> {
            throw new UnsupportedOperationException("Not materialized in projection unit test");
        };
    }

    /// Verifies anchor gravity fractions, 3D-to-2D projection, behind-camera hiding, node anchoring,
    /// maxVisibleDistance culling, and BVH ray depth occlusion.
    @Test
    void annotationProjectionAnchoringAndOcclusion() {
        assertEquals(0.5f, AnchorGravity.BOTTOM_CENTER.alignX());
        assertEquals(1f, AnchorGravity.BOTTOM_CENTER.alignY());
        assertEquals(0f, AnchorGravity.TOP_LEFT.alignX());
        assertEquals(0f, AnchorGravity.TOP_LEFT.alignY());

        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 0f, 10f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(60.0), 0.1f, 100f);
        MeshNode3D blocker = MeshNode3D.of("blocker", Primitives3D.box(2f, 2f, 1f),
                Material3D.DEFAULT_LIT, Transform3D.ofTranslation(new Vec3(0f, 0f, 4f)));
        MeshNode3D anchorNode = MeshNode3D.of("target", Primitives3D.box(1f, 1f, 1f),
                Material3D.DEFAULT_LIT, Transform3D.ofTranslation(new Vec3(2f, 1f, 0f)));
        Scene3D scene = Scene3D.ofGraph(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK,
                Group3D.of("root", List.of(blocker, anchorNode)));

        // Center point projects to exact viewport center without occlusion test.
        Annotation3D center = Annotation3D.of("center", Vec3.ZERO, dummySpec());
        var projCenter = Annotation3D.project(center, scene, 800f, 600f);
        assertTrue(projCenter.visible());
        assertFalse(projCenter.occluded());
        assertEquals(400f, projCenter.x(), 1e-2f);
        assertEquals(300f, projCenter.y(), 1e-2f);

        // Same point with occludeByDepth is hidden behind the blocker box.
        Annotation3D occludedAnn = Annotation3D.builder("occ", dummySpec())
                .worldPosition(Vec3.ZERO)
                .occludeByDepth(true)
                .build();
        var projOcc = Annotation3D.project(occludedAnn, scene, 800f, 600f);
        assertFalse(projOcc.visible());
        assertTrue(projOcc.occluded());

        // Behind-camera point is hidden.
        Annotation3D behind = Annotation3D.of("behind", new Vec3(0f, 0f, 20f), dummySpec());
        assertFalse(Annotation3D.project(behind, scene, 800f, 600f).visible());

        // Node-anchored annotation resolves world position and ignores self-occlusion.
        Annotation3D anchored = Annotation3D.builder("node-tag", dummySpec())
                .anchoredToNode("target", new Vec3(0f, 0.5f, 0f))
                .occludeByDepth(true)
                .build();
        Vec3 resolved = Annotation3D.resolveWorldPosition(anchored, scene);
        assertEquals(2f, resolved.x(), 1e-4f);
        assertEquals(1.5f, resolved.y(), 1e-4f);
        assertEquals(0f, resolved.z(), 1e-4f);
        var projAnchored = Annotation3D.project(anchored, scene, 800f, 600f);
        assertTrue(projAnchored.visible());
        assertFalse(projAnchored.occluded());

        // Distance cutoff hides annotations beyond maxVisibleDistance.
        Annotation3D farCulled = Annotation3D.builder("far", dummySpec())
                .worldPosition(Vec3.ZERO)
                .maxVisibleDistance(5f)
                .build();
        assertFalse(Annotation3D.project(farCulled, scene, 800f, 600f).visible());
    }

    /// Verifies InfiniteGrid3D validation and WireframeMeshCache edge deduplication and caching.
    @Test
    void infiniteGridValidationAndWireframeDeduplication() {
        assertTrue(InfiniteGrid3D.DEFAULT.visible());
        assertEquals(1f, InfiniteGrid3D.DEFAULT.minorStep());
        assertEquals(10f, InfiniteGrid3D.DEFAULT.majorStep());
        assertFalse(InfiniteGrid3D.DEFAULT.withVisible(false).visible());
        assertThrows(IllegalArgumentException.class, () -> InfiniteGrid3D.builder().minorStep(0f).build());
        assertThrows(IllegalArgumentException.class, () -> InfiniteGrid3D.builder().minorStep(5f).majorStep(2f).build());

        // A single unit quad (2 triangles sharing the diagonal) has 5 unique edges = 10 line indices.
        Mesh3D.Builder qb = Mesh3D.builder(GPUTopology.TRIANGLES);
        int i0 = qb.vertex(new Vec3(0f, 0f, 0f), Vec3.UNIT_Z, 0f, 0f, Color.WHITE);
        int i1 = qb.vertex(new Vec3(1f, 0f, 0f), Vec3.UNIT_Z, 1f, 0f, Color.WHITE);
        int i2 = qb.vertex(new Vec3(1f, 1f, 0f), Vec3.UNIT_Z, 1f, 1f, Color.WHITE);
        int i3 = qb.vertex(new Vec3(0f, 1f, 0f), Vec3.UNIT_Z, 0f, 1f, Color.WHITE);
        qb.quad(i0, i1, i2, i3);
        Mesh3D quad = qb.build();

        WireframeMeshCache cache = new WireframeMeshCache();
        Mesh3D wire1 = cache.getOrBuild(quad, Color.WHITE);
        Mesh3D wire2 = cache.getOrBuild(quad, Color.WHITE);
        assertSame(wire1, wire2);
        assertEquals(GPUTopology.LINES, wire1.topology());
        assertEquals(10, wire1.indexCount(), "2 triangles sharing 1 diagonal must produce 5 unique edges (10 indices)");
    }
}
