package org.glavo.oruto.scene3d.tests;

import org.jetbrains.annotations.NotNullByDefault;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.glavo.oruto.core.input.PointerAction.*;
import static org.junit.jupiter.api.Assertions.*;

/// Combined touch control and native trackpad updates on the orbit camera.
@NotNullByDefault
final class Viewport3DScaleGestureTest {
    /// Uses an empty scene to isolate camera input from picking.
    private static Viewport3DWidget viewport(OrbitCameraController camera) {
        return Viewport3DWidget.orbit(camera, cam -> new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of()));
    }

    /// Publishes the viewport's input geometry.
    private static UIRuntime mount(Viewport3DWidget viewport) {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(400, 300), 1, Color.WHITE);
        ui.mount(viewport);
        ui.commitFrame(0);
        return ui;
    }

    /// Sends a direct touch on the viewport.
    private static void send(UIRuntime ui, int id, PointerAction action, float x, float y) {
        ui.inputDispatcher().dispatch(new PointerEvent(id, PointerKind.TOUCH, action, x, y,
                1, ui.surfaceGeneration(), ui.commitVersion()));
    }

    /// A moving orbit finger joins a second finger without a stuck capture or an extra orbit step.
    @Test void orbitToScale() {
        var camera = new OrbitCameraController();
        var viewport = viewport(camera);
        try (var ui = mount(viewport)) {
            float start = camera.azimuthRad();
            float distance = camera.distance();
            send(ui, 1, DOWN, 130, 150);
            send(ui, 1, MOVE, 150, 150);
            float azimuth = camera.azimuthRad();
            assertNotEquals(start, azimuth);
            assertNotNull(ui.inputDispatcher().capturedTarget(1));
            send(ui, 2, DOWN, 250, 150);
            send(ui, 2, MOVE, 350, 150);
            assertEquals(distance / 2, camera.distance(), 1e-5);
            assertEquals(azimuth, camera.azimuthRad(), 1e-5);
            assertNull(ui.inputDispatcher().capturedTarget(1));
            assertNull(ui.inputDispatcher().capturedTarget(2));
            send(ui, 2, MOVE, 250, 150);
            assertEquals(distance, camera.distance(), 1e-5);
            var target = camera.target();
            send(ui, 1, MOVE, 170, 150);
            send(ui, 2, MOVE, 270, 150);
            assertNotEquals(target, camera.target());
            send(ui, 2, MOVE, 170, 250);
            assertEquals(azimuth - Math.PI / 2, camera.azimuthRad(), 1e-5);
            send(ui, 2, UP, 170, 250);
            send(ui, 1, UP, 170, 150);
            assertFalse(ui.inputDispatcher().gestureArena().hasAnyActiveArena());
        }
    }

    /// Trackpad controls honor the individual camera switches.
    @Test void nativeGestures() {
        var camera = new OrbitCameraController();
        var viewport = viewport(camera);
        try (var ui = mount(viewport)) {
            float distance = camera.distance();
            float azimuth = camera.azimuthRad();
            for (boolean enabled : List.of(false, true)) {
                viewport.orbitEnabled(enabled).zoomEnabled(enabled);
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, MAGNIFY, 150, 150,
                        1, ui.surfaceGeneration(), ui.commitVersion()).withGestureValues(2, 0));
                ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, ROTATE, 150, 150,
                        2, ui.surfaceGeneration(), ui.commitVersion()).withGestureValues(1, 0.4f));
                assertEquals(enabled ? distance / 2 : distance, camera.distance(), 1e-5);
                assertEquals(enabled ? azimuth - 0.4 : azimuth, camera.azimuthRad(), 1e-5);
            }
        }
    }
}
