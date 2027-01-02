package org.glavo.oruto.scene3d.tests;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.scene3d.CameraControlMode;
import org.glavo.oruto.scene3d.CameraControls3D;
import org.glavo.oruto.scene3d.CameraPreset;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.OrthographicCamera;
import org.glavo.oruto.scene3d.PerspectiveCamera;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.ViewCube3D;
import org.glavo.oruto.scene3d.ViewCube3DWidget;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Vec3;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for {@link CameraControls3D}, {@link ViewCube3D}, and {@link ViewCube3DWidget}.
@NotNullByDefault
final class ViewCubeAndCameraControlsTest {
    /// Verifies clicking visible cube faces transitions CameraControls3D to canonical TOP, FRONT, and RIGHT views.
    @Test
    void viewCubeFaceClicksTransitionToCanonicalViews() {
        var controls = new CameraControls3D().damping(false);
        controls.animateToView(CameraPreset.ISOMETRIC, true);
        var cube = new ViewCube3DWidget(controls);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(ViewCube3DWidget.DEFAULT_SIZE_DP, ViewCube3DWidget.DEFAULT_SIZE_DP), 1f, Color.WHITE);
            ui.mount(cube);
            ui.commitFrame(0);

            float size = ViewCube3DWidget.DEFAULT_SIZE_DP;
            // Find and click the FRONT, RIGHT, and TOP faces from the isometric pose.
            for (CameraPreset expected : new CameraPreset[] {CameraPreset.TOP, CameraPreset.FRONT, CameraPreset.RIGHT}) {
                controls.animateToView(CameraPreset.ISOMETRIC, true);
                float[] pt = findFacePoint(cube, expected, size);
                assertNotNull(pt, "Expected visible face " + expected + " from ISOMETRIC pose");
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                        pt[0], pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                        pt[0], pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
                assertEquals(expected.azimuthRad(), controls.azimuthRad(), 1e-3f,
                        "Azimuth mismatch after clicking " + expected);
                assertEquals(expected.elevationRad(), controls.elevationRad(), 1e-3f,
                        "Elevation mismatch after clicking " + expected);
            }

            // Verify digit keyboard shortcut switches cleanly to BACK.
            ui.focusManager().requestFocus(new org.glavo.oruto.core.focus.FocusTarget(cube, null),
                    org.glavo.oruto.core.focus.FocusOrigin.PROGRAMMATIC);
            ui.inputDispatcher().dispatch(new KeyEvent(
                    KeyAction.DOWN, PhysicalKey.DIGIT_2, null, null, false, "2", 0, 1L));
            assertEquals(CameraPreset.BACK.azimuthRad(), controls.azimuthRad(), 1e-3f);
            assertEquals(CameraPreset.BACK.elevationRad(), controls.elevationRad(), 1e-3f);
        }
    }

    /// Scans the cube widget rect to find an interior point hitting {@code target}.
    private static float @org.jetbrains.annotations.Nullable [] findFacePoint(
            ViewCube3DWidget cube, CameraPreset target, float size) {
        for (int y = 2; y < (int) size - 2; y += 2) {
            for (int x = 2; x < (int) size - 2; x += 2) {
                if (cube.hitTestFace(x, y, size) == target) {
                    return new float[] {x, y};
                }
            }
        }
        return null;
    }

    /// Verifies fitToBounds frames arbitrary bounds cleanly for both perspective and orthographic cameras.
    @Test
    void fitToBoundsFramesArbitraryAABB() {
        var controls = new CameraControls3D().damping(false).fovYDegrees(45f);
        AABB box = new AABB(new Vec3(4f, -2f, 6f), new Vec3(10f, 4f, 12f));
        controls.fitToBounds(box, 1.25f, true);

        assertEquals(box.center().x(), controls.target().x(), 1e-4f);
        assertEquals(box.center().y(), controls.target().y(), 1e-4f);
        assertEquals(box.center().z(), controls.target().z(), 1e-4f);
        assertTrue(controls.distance() > box.radius(), "Perspective camera must sit outside bounding sphere");

        controls.setOrthographic(true);
        controls.fitToBounds(box, 1.2f, true);
        assertInstanceOf(OrthographicCamera.class, controls.camera());
        assertEquals(box.radius() * 1.2f, controls.orthoHalfHeight(), 1e-3f);
    }

    /// Verifies Perspective <-> Orthographic toggle preserves exact apparent visual height at target.
    @Test
    void projectionTogglePreservesApparentVisualHeight() {
        var controls = new CameraControls3D(Vec3.ZERO, 12f, 0.5f, 0.3f, 50f).damping(false);
        PerspectiveCamera persp = assertInstanceOf(PerspectiveCamera.class, controls.camera());
        float expectedHeight = 2f * controls.distance() * (float) Math.tan(persp.fovYRadians() * 0.5);

        assertTrue(controls.toggleProjection());
        OrthographicCamera ortho = assertInstanceOf(OrthographicCamera.class, controls.camera());
        assertEquals(expectedHeight, 2f * ortho.halfHeight(), 1e-3f);

        assertFalse(controls.toggleProjection());
        PerspectiveCamera restored = assertInstanceOf(PerspectiveCamera.class, controls.camera());
        float restoredHeight = 2f * controls.distance() * (float) Math.tan(restored.fovYRadians() * 0.5);
        assertEquals(expectedHeight, restoredHeight, 1e-3f);
    }

    /// Verifies FLY mode WASD/QE movement and look pivoting around the current eye position.
    @Test
    void flyModeMoveAndLook() {
        var controls = new CameraControls3D(Vec3.ZERO, 5f, 0f, 0f, 45f)
                .damping(false)
                .mode(CameraControlMode.FLY);
        Vec3 startEye = controls.camera().position();
        assertEquals(0f, startEye.x(), 1e-4f);
        assertEquals(0f, startEye.y(), 1e-4f);
        assertEquals(5f, startEye.z(), 1e-4f);

        // Forward moves along -Z, right along +X, up along +Y.
        controls.flyMove(1f, 0.5f, 0.25f, 2f);
        Vec3 movedEye = controls.camera().position();
        assertEquals(1f, movedEye.x(), 1e-4f);
        assertEquals(0.5f, movedEye.y(), 1e-4f);
        assertEquals(3f, movedEye.z(), 1e-4f);

        // Looking rotates direction while keeping the eye stationary.
        controls.flyLook(20f, -10f, 0.01f);
        Vec3 lookedEye = controls.camera().position();
        assertEquals(movedEye.x(), lookedEye.x(), 1e-3f);
        assertEquals(movedEye.y(), lookedEye.y(), 1e-3f);
        assertEquals(movedEye.z(), lookedEye.z(), 1e-3f);
        assertNotEquals(0f, controls.azimuthRad(), 1e-4f);
    }

    /// Verifies damped orbit smoothly converges and settles cleanly to hasActiveMotion() == false.
    @Test
    void dampedOrbitConvergesAndSettlesToIdle() {
        var controls = new CameraControls3D(Vec3.ZERO, 6f, 0f, 0f, 45f)
                .damping(true)
                .dampingFactor(0.15f);
        assertFalse(controls.hasActiveMotion());

        controls.orbit(100f, -30f, 0.01f);
        assertTrue(controls.hasActiveMotion());
        float initialAz = controls.azimuthRad();

        // First step moves partway toward the goal, not instantly.
        assertTrue(controls.step(1f / 60f));
        assertNotEquals(initialAz, controls.azimuthRad());
        assertTrue(Math.abs(controls.azimuthRad()) < 1f);

        // Step until settled; must converge cleanly well within 200 frames.
        int steps = 0;
        while (controls.step(1f / 60f) && steps < 200) {
            steps++;
        }
        assertFalse(controls.hasActiveMotion(), "Damped motion must settle to zero active motion");
        assertEquals(-1f, controls.azimuthRad(), 1e-3f);
        assertEquals(-0.3f, controls.elevationRad(), 1e-3f);
    }

    /// Verifies Viewport3DWidget.controls(...).showViewCube(true) drives damped orbit and ViewCube clicks
    /// on a demand-driven FrameTicker that settles back to exact 0 active tickers in UIRuntime.
    @Test
    void viewportControlsAndViewCubeSettleToZeroActiveTickers() {
        var controls = new CameraControls3D(Vec3.ZERO, 6f, 0f, 0f, 45f)
                .damping(true)
                .dampingFactor(0.18f);
        var viewport = Viewport3DWidget.controls(controls, cam ->
                        new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of()))
                .preferHardwareGPU(false)
                .showViewCube(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(viewport);
            ui.commitFrame(0);
            assertEquals(0, ui.activeTickers(), "Idle viewport must register 0 active tickers");
            assertFalse(viewport.isCameraTickerActive());

            // Trigger damped preset animation and confirm ticker wakes.
            controls.animateToView(CameraPreset.ISOMETRIC, false);
            viewport.invalidateScene();
            assertTrue(viewport.isCameraTickerActive());
            assertEquals(1, ui.activeTickers());

            long timeNanos = 16_666_667L;
            int frames = 0;
            while (viewport.isCameraTickerActive() && frames < 150) {
                ui.commitFrame(timeNanos);
                timeNanos += 16_666_667L;
                frames++;
            }
            assertFalse(controls.hasActiveMotion(), "Damped preset animation must settle cleanly");
            assertFalse(viewport.isCameraTickerActive(), "Camera ticker must stop once settled");
            assertEquals(0, ui.activeTickers(), "UIRuntime must have exact 0 active tickers after settling");

            // Verify clicking the managed corner ViewCube3DWidget wakes and settles back to 0 active tickers.
            ViewCube3DWidget cube = viewport.children().stream()
                    .filter(ViewCube3DWidget.class::isInstance)
                    .map(ViewCube3DWidget.class::cast)
                    .findFirst()
                    .orElseThrow();
            float size = cube.sizeDp();
            float originX = 400f - size - 12f;
            float originY = 12f;
            float[] pt = findFacePoint(cube, CameraPreset.TOP, size);
            assertNotNull(pt, "TOP face must be visible from ISOMETRIC pose");
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    originX + pt[0], originY + pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    originX + pt[0], originY + pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
            assertTrue(viewport.isCameraTickerActive(), "ViewCube click must wake damped camera ticker");
            assertEquals(1, ui.activeTickers());

            frames = 0;
            while (viewport.isCameraTickerActive() && frames < 150) {
                ui.commitFrame(timeNanos);
                timeNanos += 16_666_667L;
                frames++;
            }
            assertEquals(0, ui.activeTickers(), "UIRuntime must return to 0 active tickers after ViewCube snap");
            assertEquals(CameraPreset.TOP.elevationRad(), controls.elevationRad(), 1e-3f);
        }
    }

    /// Verifies reduced motion / disabled animations snap camera transitions instantly with 0 active tickers.
    @Test
    void disabledAnimationsSnapImmediatelyWithZeroTickers() {
        var controls = new CameraControls3D(Vec3.ZERO, 6f, 0f, 0f, 45f)
                .damping(true)
                .dampingFactor(0.12f);
        var viewport = Viewport3DWidget.controls(controls, cam ->
                        new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of()))
                .preferHardwareGPU(false)
                .showViewCube(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(400f, 300f), 1f, Color.WHITE);
            ui.mount(viewport);
            ui.updateEnvironment(Environment.empty().with(Environment.REDUCED_MOTION, true));
            ui.commitFrame(0);

            controls.animateToView(CameraPreset.RIGHT, false);
            viewport.invalidateScene();
            assertEquals(0, ui.activeTickers(), "Reduced motion must keep 0 active tickers");
            assertFalse(viewport.isCameraTickerActive());
            assertFalse(controls.hasActiveMotion(), "Reduced motion must snap immediately to goal");
            assertEquals(CameraPreset.RIGHT.azimuthRad(), controls.azimuthRad(), 1e-3f);
        }
    }

    /// Verifies the declarative {@link ViewCube3D} spec mounts a configured {@link ViewCube3DWidget}.
    @Test
    void declarativeViewCubeSpecMountsWidget() {
        var controls = new CameraControls3D().damping(false);
        controls.animateToView(CameraPreset.ISOMETRIC, true);
        int[] changes = {0};
        var spec = ViewCube3D.of(controls)
                .sizeDp(96f)
                .onCameraChanged(() -> changes[0]++);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(96f, 96f), 1f, Color.WHITE);
            ui.mount(spec);
            ui.commitFrame(0);

            ViewCube3DWidget cube = assertInstanceOf(ViewCube3DWidget.class, ui.root());
            assertSame(controls, cube.controls());
            assertEquals(96f, cube.sizeDp());

            float[] pt = findFacePoint(cube, CameraPreset.FRONT, 96f);
            assertNotNull(pt, "Expected visible FRONT face from ISOMETRIC pose");
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.DOWN,
                    pt[0], pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, PointerAction.UP,
                    pt[0], pt[1], 1, ui.surfaceGeneration(), ui.commitVersion()));
            assertEquals(1, changes[0]);
            assertEquals(CameraPreset.FRONT.azimuthRad(), controls.azimuthRad(), 1e-3f);
        }
    }
}
