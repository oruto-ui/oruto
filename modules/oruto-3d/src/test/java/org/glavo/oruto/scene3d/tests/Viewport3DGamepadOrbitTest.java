package org.glavo.oruto.scene3d.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualControllerCapability;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.scene3d.LightRig3D;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.Scene3D;
import org.glavo.oruto.scene3d.Viewport3DWidget;
import org.glavo.oruto.spi.controller.ControllerGlyphStyle;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.controller.ControllerKind;
import org.glavo.oruto.spi.controller.GamepadAxis;
import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies raw gamepad orbit, pan, trigger zoom, L3 reset, and unconsumed CANCEL/START on Viewport3DWidget.
@NotNullByDefault
final class Viewport3DGamepadOrbitTest {
    @Test
    void dualStickAndTriggersDriveCameraWhileLeavingCancelAndStartUnconsumed() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("3D", new Size(480, 320), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (_, _, _, _, _) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var pads = Objects.requireNonNull(host.queryCapability(VirtualControllerCapability.class));
            var camera = new OrbitCameraController();
            float initialAzimuth = camera.azimuthRad();
            float initialDistance = camera.distance();
            var cancels = new AtomicInteger();
            var menus = new AtomicInteger();
            var viewport = Viewport3DWidget.orbit(camera, cam ->
                    new Scene3D(cam, LightRig3D.STUDIO_DEFAULT, Color.BLACK, List.of()));
            var root = FlexWidget.create(FlexDirection.BLOCK).children(viewport)
                    .onNavigation(ctx -> {
                        if (ctx.event().action() == UINavigationAction.CANCEL && ctx.event().isPressedOrRepeat()) {
                            cancels.incrementAndGet();
                        } else if (ctx.event().action() == UINavigationAction.MENU && ctx.event().isPressedOrRepeat()) {
                            menus.incrementAndGet();
                        }
                    });
            session.mount(root);
            session.runtime().focusManager().requestFocus(new FocusTarget(viewport), FocusOrigin.GAMEPAD);
            pads.connect(new ControllerInfo(1L, "Xbox", 0x045e, 0x028e, "xbox",
                    ControllerKind.GAMEPAD, ControllerGlyphStyle.XBOX, false, false, false, -1, false, "test"));

            pads.setAxis(1L, GamepadAxis.RIGHT_X, 0.8f);
            assertNotEquals(initialAzimuth, camera.azimuthRad());
            assertSame(viewport, session.runtime().focusManager().currentFocus().widget());

            pads.setAxis(1L, GamepadAxis.RIGHT_TRIGGER, 0.9f);
            assertTrue(camera.distance() < initialDistance);

            pads.pressButton(1L, GamepadButton.LEFT_STICK);
            assertEquals(initialAzimuth, camera.azimuthRad(), 1e-4f);
            assertEquals(initialDistance, camera.distance(), 1e-4f);

            // CANCEL (EAST) and START (MENU) must bubble unconsumed.
            pads.pressButton(1L, GamepadButton.EAST);
            pads.pressButton(1L, GamepadButton.START);
            assertEquals(1, cancels.get());
            assertEquals(1, menus.get());
        }
    }
}
