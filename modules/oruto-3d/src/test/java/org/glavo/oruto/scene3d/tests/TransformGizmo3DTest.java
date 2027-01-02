package org.glavo.oruto.scene3d.tests;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.core.undo.UndoStack;
import org.glavo.oruto.scene3d.Node3D;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.gizmo.GizmoAxis;
import org.glavo.oruto.scene3d.gizmo.GizmoMode;
import org.glavo.oruto.scene3d.gizmo.GizmoSpace;
import org.glavo.oruto.scene3d.gizmo.TransformGizmo3D;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Ray;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.math.Vec4;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link TransformGizmo3D} screen-size invariance, hit-testing, drag math, snapping,
/// fine precision, cancel rollback, local/world orientation, and atomic {@link UndoStack} commits.
@NotNullByDefault
final class TransformGizmo3DTest {
    /// Creates a perspective camera positioned along {@code +Z} looking at the origin.
    private static PerspectiveCamera cameraAtZ(float z) {
        return new PerspectiveCamera(
                new Vec3(0f, 0f, z),
                Vec3.ZERO,
                Vec3.UNIT_Y,
                (float) Math.toRadians(45.0),
                0.1f,
                200f
        );
    }

    /// Computes projected logical pixel span of a world-space segment from {@code p0} to {@code p1}.
    private static float projectedPixelLength(PerspectiveCamera cam, Vec3 p0, Vec3 p1,
                                              float viewportW, float viewportH) {
        var vp = cam.viewProjectionMatrix(viewportW / viewportH);
        Vec4 c0 = vp.transformVec4(new Vec4(p0.x(), p0.y(), p0.z(), 1f));
        Vec4 c1 = vp.transformVec4(new Vec4(p1.x(), p1.y(), p1.z(), 1f));
        float x0 = (c0.x() / c0.w() * 0.5f + 0.5f) * viewportW;
        float y0 = (0.5f - c0.y() / c0.w() * 0.5f) * viewportH;
        float x1 = (c1.x() / c1.w() * 0.5f + 0.5f) * viewportW;
        float y1 = (0.5f - c1.y() / c1.w() * 0.5f) * viewportH;
        return (float) Math.hypot(x1 - x0, y1 - y0);
    }

    /// Verifies world scale grows linearly with distance so screen span stays constant within 1%.
    @Test
    void screenSizeInvarianceAcrossZoomDistances() {
        var gizmo = new TransformGizmo3D().targetScreenSpanDp(108f);
        float viewportW = 1280f;
        float viewportH = 720f;
        float[] distances = {2f, 10f, 50f};
        for (float d : distances) {
            PerspectiveCamera cam = cameraAtZ(d);
            float scale = gizmo.computeWorldScale(cam, viewportH);
            float spanPx = projectedPixelLength(cam, Vec3.ZERO, new Vec3(scale, 0f, 0f), viewportW, viewportH);
            assertEquals(108f, spanPx, 108f * 0.01f,
                    "Projected gizmo span at distance " + d + " should match targetScreenSpanDp within 1%");
        }
    }

    /// Verifies ray-axis translation along X/Y/Z and ray-plane translation on XY/XZ.
    @Test
    void rayAxisAndPlaneTranslation() {
        PerspectiveCamera cam = new PerspectiveCamera(
                new Vec3(0f, 4f, 10f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        float vh = 600f;
        var gizmo = new TransformGizmo3D().mode(GizmoMode.TRANSLATE).space(GizmoSpace.WORLD);
        float s = gizmo.computeWorldScale(cam, vh);

        // Axis X drag
        Ray hitX = new Ray(new Vec3(0.6f * s, 0f, 5f), new Vec3(0f, 0f, -1f));
        assertEquals(GizmoAxis.X, gizmo.hitTest(hitX, cam, vh));
        assertTrue(gizmo.beginDrag(hitX, cam, vh));
        Ray moveX = new Ray(new Vec3(0.6f * s + 2.25f, 0f, 5f), new Vec3(0f, 0f, -1f));
        Transform3D afterX = gizmo.updateDrag(moveX, cam, false, false);
        assertEquals(2.25f, afterX.position().x(), 1e-2f);
        assertEquals(0f, afterX.position().y(), 1e-3f);
        assertEquals(0f, afterX.position().z(), 1e-3f);
        gizmo.endDrag();

        // Axis Y drag
        gizmo.targetTransform(Transform3D.IDENTITY);
        s = gizmo.computeWorldScale(cam, vh);
        Ray hitY = new Ray(new Vec3(0f, 0.6f * s, 5f), new Vec3(0f, 0f, -1f));
        assertEquals(GizmoAxis.Y, gizmo.hitTest(hitY, cam, vh));
        assertTrue(gizmo.beginDrag(hitY, cam, vh));
        Ray moveY = new Ray(new Vec3(0f, 0.6f * s + 1.5f, 5f), new Vec3(0f, 0f, -1f));
        Transform3D afterY = gizmo.updateDrag(moveY, cam, false, false);
        assertEquals(1.5f, afterY.position().y(), 0.25f);
        gizmo.endDrag();

        // Axis Z drag from a side view
        PerspectiveCamera sideCam = new PerspectiveCamera(
                new Vec3(10f, 0f, 0f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        gizmo.targetTransform(Transform3D.IDENTITY);
        s = gizmo.computeWorldScale(sideCam, vh);
        Ray hitZ = new Ray(new Vec3(5f, 0f, 0.6f * s), new Vec3(-1f, 0f, 0f));
        assertEquals(GizmoAxis.Z, gizmo.hitTest(hitZ, sideCam, vh));
        assertTrue(gizmo.beginDrag(hitZ, sideCam, vh));
        Ray moveZ = new Ray(new Vec3(5f, 0f, 0.6f * s + 1.75f), new Vec3(-1f, 0f, 0f));
        Transform3D afterZ = gizmo.updateDrag(moveZ, sideCam, false, false);
        assertEquals(1.75f, afterZ.position().z(), 1e-2f);
        gizmo.endDrag();

        // Plane XY drag from front camera
        PerspectiveCamera frontCam = cameraAtZ(10f);
        gizmo.targetTransform(Transform3D.IDENTITY);
        s = gizmo.computeWorldScale(frontCam, vh);
        Ray hitXY = new Ray(new Vec3(0.4f * s, 0.4f * s, 5f), new Vec3(0f, 0f, -1f));
        assertEquals(GizmoAxis.XY, gizmo.hitTest(hitXY, frontCam, vh));
        assertTrue(gizmo.beginDrag(hitXY, frontCam, vh));
        Ray moveXY = new Ray(new Vec3(0.4f * s + 1.2f, 0.4f * s - 0.8f, 5f), new Vec3(0f, 0f, -1f));
        Transform3D afterXY = gizmo.updateDrag(moveXY, frontCam, false, false);
        assertEquals(1.2f, afterXY.position().x(), 1e-2f);
        assertEquals(-0.8f, afterXY.position().y(), 1e-2f);
        assertEquals(0f, afterXY.position().z(), 1e-3f);
        gizmo.endDrag();

        // Plane XZ drag from top camera
        PerspectiveCamera topCam = new PerspectiveCamera(
                new Vec3(0f, 10f, 0.01f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        gizmo.targetTransform(Transform3D.IDENTITY);
        s = gizmo.computeWorldScale(topCam, vh);
        Ray hitXZ = new Ray(new Vec3(0.4f * s, 5f, 0.4f * s), new Vec3(0f, -1f, 0f));
        assertEquals(GizmoAxis.XZ, gizmo.hitTest(hitXZ, topCam, vh));
        assertTrue(gizmo.beginDrag(hitXZ, topCam, vh));
        Ray moveXZ = new Ray(new Vec3(0.4f * s + 1.5f, 5f, 0.4f * s + 2.0f), new Vec3(0f, -1f, 0f));
        Transform3D afterXZ = gizmo.updateDrag(moveXZ, topCam, false, false);
        assertEquals(1.5f, afterXZ.position().x(), 1e-2f);
        assertEquals(0f, afterXZ.position().y(), 1e-3f);
        assertEquals(2.0f, afterXZ.position().z(), 1e-2f);
        gizmo.endDrag();
    }

    /// Verifies ray-plane rotation around the Y axis produces the exact signed angular delta and arc overlay.
    @Test
    void rayPlaneRotationAroundYAxis() {
        PerspectiveCamera topCam = new PerspectiveCamera(
                new Vec3(0f, 10f, 0.01f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        float vh = 600f;
        var gizmo = new TransformGizmo3D().mode(GizmoMode.ROTATE).space(GizmoSpace.WORLD);
        float ringR = 0.90f * gizmo.computeWorldScale(topCam, vh);

        // Start on +X side of the Y ring, drag to -Z side (+90° around +Y right-handed).
        Ray startRay = new Ray(new Vec3(ringR, 5f, 0f), new Vec3(0f, -1f, 0f));
        assertEquals(GizmoAxis.Y, gizmo.hitTest(startRay, topCam, vh));
        assertTrue(gizmo.beginDrag(startRay, topCam, vh));

        Ray rotRay = new Ray(new Vec3(0f, 5f, -ringR), new Vec3(0f, -1f, 0f));
        Transform3D rotated = gizmo.updateDrag(rotRay, topCam, false, false);
        assertEquals((float) (Math.PI * 0.5), gizmo.activeRotationAngleRadians(), 1e-3f);

        Vec3 rotatedX = rotated.rotation().rotate(Vec3.UNIT_X);
        assertEquals(0f, rotatedX.x(), 1e-3f);
        assertEquals(0f, rotatedX.y(), 1e-3f);
        assertEquals(-1f, rotatedX.z(), 1e-3f);

        // Verify active arc overlay node is emitted during rotation drag.
        List<Node3D> overlay = gizmo.buildOverlayNodes(topCam, vh);
        assertTrue(overlay.stream().anyMatch(n -> "gizmo-rotate-arc".equals(n.id())));
        gizmo.endDrag();
    }

    /// Verifies Ctrl snap increments (0.5 translate, 15° rotate, 0.1 scale) and Shift 0.1x precision.
    @Test
    void snappingAndFinePrecisionModifiers() {
        PerspectiveCamera frontCam = cameraAtZ(10f);
        float vh = 600f;

        // Translate snap (0.5) & Shift fine (0.1x)
        var gizmo = new TransformGizmo3D().mode(GizmoMode.TRANSLATE);
        float s = gizmo.computeWorldScale(frontCam, vh);
        Ray start = new Ray(new Vec3(0.6f * s, 0f, 5f), new Vec3(0f, 0f, -1f));
        assertTrue(gizmo.beginDrag(start, frontCam, vh));
        Ray move = new Ray(new Vec3(0.6f * s + 1.32f, 0f, 5f), new Vec3(0f, 0f, -1f));
        assertEquals(1.5f, gizmo.updateDrag(move, frontCam, true, false).position().x(), 1e-4f);
        assertEquals(0.132f, gizmo.updateDrag(move, frontCam, false, true).position().x(), 1e-3f);
        gizmo.endDrag();

        // Rotate snap (15°) & Shift fine (0.1x)
        PerspectiveCamera topCam = new PerspectiveCamera(
                new Vec3(0f, 10f, 0.01f), Vec3.ZERO, Vec3.UNIT_Y,
                (float) Math.toRadians(45.0), 0.1f, 100f);
        gizmo.mode(GizmoMode.ROTATE).targetTransform(Transform3D.IDENTITY);
        float ringR = 0.90f * gizmo.computeWorldScale(topCam, vh);
        Ray rStart = new Ray(new Vec3(ringR, 5f, 0f), new Vec3(0f, -1f, 0f));
        assertTrue(gizmo.beginDrag(rStart, topCam, vh));
        double angle22Deg = Math.toRadians(22.0);
        Ray rMove = new Ray(new Vec3((float) Math.cos(angle22Deg) * ringR, 5f,
                (float) (-Math.sin(angle22Deg) * ringR)), new Vec3(0f, -1f, 0f));
        gizmo.updateDrag(rMove, topCam, true, false);
        assertEquals((float) Math.toRadians(15.0), gizmo.activeRotationAngleRadians(), 1e-4f);
        gizmo.endDrag();

        // Scale snap (0.1) & Shift fine (0.1x)
        gizmo.mode(GizmoMode.SCALE).targetTransform(Transform3D.IDENTITY);
        float scaleFactor = gizmo.computeWorldScale(frontCam, vh);
        Ray sStart = new Ray(new Vec3(0.6f * scaleFactor, 0f, 5f), new Vec3(0f, 0f, -1f));
        assertEquals(GizmoAxis.X, gizmo.hitTest(sStart, frontCam, vh));
        assertTrue(gizmo.beginDrag(sStart, frontCam, vh));
        Ray sMove = new Ray(new Vec3((0.6f + 0.34f) * scaleFactor, 0f, 5f), new Vec3(0f, 0f, -1f));
        assertEquals(1.3f, gizmo.updateDrag(sMove, frontCam, true, false).scale().x(), 1e-4f);
        assertEquals(1.034f, gizmo.updateDrag(sMove, frontCam, false, true).scale().x(), 1e-3f);
        gizmo.endDrag();
    }

    /// Verifies cancelDrag rolls back without calling onCommit, and endDrag commits atomically to UndoStack.
    @Test
    void cancelRollbackAndUndoStackCommit() {
        PerspectiveCamera cam = cameraAtZ(10f);
        float vh = 600f;
        UndoStack undoStack = new UndoStack();
        AtomicReference<Transform3D> sceneTransform = new AtomicReference<>(Transform3D.IDENTITY);
        AtomicInteger commitCount = new AtomicInteger();

        var gizmo = new TransformGizmo3D()
                .mode(GizmoMode.TRANSLATE)
                .onChange(sceneTransform::set);
        gizmo.onCommit(t -> commitCount.incrementAndGet());

        float s = gizmo.computeWorldScale(cam, vh);
        Ray start = new Ray(new Vec3(0.6f * s, 0f, 5f), new Vec3(0f, 0f, -1f));
        Ray move = new Ray(new Vec3(0.6f * s + 2.0f, 0f, 5f), new Vec3(0f, 0f, -1f));

        // Cancel must revert and NEVER invoke onCommit.
        assertTrue(gizmo.beginDrag(start, cam, vh));
        gizmo.updateDrag(move, cam, false, false);
        assertEquals(2.0f, sceneTransform.get().position().x(), 1e-2f);
        Transform3D canceled = gizmo.cancelDrag();
        assertEquals(Transform3D.IDENTITY, canceled);
        assertEquals(Transform3D.IDENTITY, sceneTransform.get());
        assertEquals(0, commitCount.get());

        // Bind UndoStack and verify single atomic commit with exact undo/redo restoration.
        gizmo.bindUndoStack(undoStack, "Move Object", sceneTransform::set);
        assertTrue(gizmo.beginDrag(start, cam, vh));
        gizmo.updateDrag(new Ray(new Vec3(0.6f * s + 1.0f, 0f, 5f), new Vec3(0f, 0f, -1f)), cam, false, false);
        Transform3D committed = gizmo.updateDrag(move, cam, false, false);
        gizmo.endDrag();

        assertEquals(1, undoStack.count());
        assertEquals("Move Object", undoStack.undoTextSignal().get());
        assertEquals(committed, sceneTransform.get());

        assertTrue(undoStack.undo());
        assertEquals(Transform3D.IDENTITY, sceneTransform.get());
        assertEquals(Transform3D.IDENTITY, gizmo.targetTransform());

        assertTrue(undoStack.redo());
        assertEquals(committed, sceneTransform.get());
        assertEquals(committed, gizmo.targetTransform());
    }

    /// Verifies LOCAL vs WORLD axis orientation on a 90-degree Y-rotated target.
    @Test
    void localVsWorldAxisOrientation() {
        Quat rot90Y = Quat.fromAxisAngle(Vec3.UNIT_Y, (float) (Math.PI * 0.5));
        Transform3D rotated = new Transform3D(Vec3.ZERO, rot90Y, Vec3.ONE);
        var gizmo = new TransformGizmo3D().targetTransform(rotated);

        // WORLD space retains canonical axes.
        gizmo.mode(GizmoMode.TRANSLATE).space(GizmoSpace.WORLD);
        assertEquals(1f, gizmo.axisDirection(GizmoAxis.X).x(), 1e-4f);
        assertEquals(0f, gizmo.axisDirection(GizmoAxis.X).z(), 1e-4f);

        // LOCAL space rotates local +X to world -Z under +90° Y rotation.
        gizmo.space(GizmoSpace.LOCAL);
        Vec3 localX = gizmo.axisDirection(GizmoAxis.X);
        assertEquals(0f, localX.x(), 1e-4f);
        assertEquals(0f, localX.y(), 1e-4f);
        assertEquals(-1f, localX.z(), 1e-4f);

        // SCALE always operates in LOCAL space even when WORLD is requested.
        gizmo.mode(GizmoMode.SCALE).space(GizmoSpace.WORLD);
        assertEquals(GizmoSpace.LOCAL, gizmo.effectiveSpace());
        assertEquals(-1f, gizmo.axisDirection(GizmoAxis.X).z(), 1e-4f);
    }
}
