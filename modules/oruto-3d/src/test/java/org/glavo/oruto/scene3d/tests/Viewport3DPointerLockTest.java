package org.glavo.oruto.scene3d.tests;

import org.glavo.oruto.scene3d.*;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Infinite mouse orbit does not depend on changing absolute positions.
@NotNullByDefault
class Viewport3DPointerLockTest {
    /// Release, focus loss and closing during a drag all end relative navigation.
    @Test void orbit() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(400, 300), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var camera = new OrbitCameraController();
            session.mount(Viewport3DWidget.orbit(camera, cam ->
                    new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of())).pointerLockOnOrbit(true));
            float start = camera.azimuthRad();
            var down = new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.DOWN,
                    100, 100, 0, 0, 1, 1, 0, 100);
            session.onPointerEvent(down);
            assertTrue(session.isPointerLocked());
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.MOVE,
                    100, 100, 0, 0, 0, 1, 0, 200).withRelativeDelta(12, 4));
            assertNotEquals(start, camera.azimuthRad());
            session.onPointerEvent(new HostPointerEvent(1, HostPointerKind.MOUSE, HostPointerAction.UP,
                    100, 100, 0, 0, 1, 0, 0, 300));
            assertFalse(session.isPointerLocked());
            session.onPointerEvent(down);
            assertTrue(session.isPointerLocked());
            window.setFocused(false);
            assertFalse(session.isPointerLocked());
            window.setFocused(true);
            session.onPointerEvent(down);
            assertTrue(session.isPointerLocked());
        }
    }
}
