package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.spi.clipboard.*;
import org.glavo.oruto.spi.controller.ControllerCapability;
import org.glavo.oruto.spi.ime.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.sdl3.SDL3PlatformHostProvider;
import org.junit.jupiter.api.Assumptions;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Exercises actual SDL calls only when the optional runtime is available.
@NotNullByDefault
class SDL3LiveSmokeTest {
    /// Runs both presentation paths on the dummy video driver.
    @Test void windowsAndTimers() throws Exception {
        var provider = new SDL3PlatformHostProvider();
        Assumptions.assumeTrue(provider.isAvailable());
        for (var mode : List.of("renderer", "surface")) {
            var options = Map.of("sdl3.videoDriver", "dummy", "sdl3.presentMode", mode, "sdl3.rendererDriver", "software");
            try (var host = provider.create(options);
                 var window = host.createWindow(new WindowDescriptor("Test", new Size(64, 48), true, true))) {
                assertThrows(IllegalStateException.class, () -> provider.create(options));
                assertFalse(host.queryCapability(DisplayTopologyCapability.class).displays().isEmpty());
                assertNotNull(host.queryCapability(SystemAppearanceCapability.class).currentAppearance());
                assertNotNull(host.queryCapability(SystemPowerCapability.class).currentPowerState());
                assertNotNull(host.queryCapability(ControllerCapability.class).connectedControllers());
                assertNotNull(window.queryCapability(DropTargetCapability.class));
                var caption = window.queryCapability(TitlebarCapability.class);
                caption.setTitlebarMode(TitlebarMode.MERGED);
                caption.setTitlebarMode(TitlebarMode.SYSTEM);
                var locks = host.queryCapability(WakeLockCapability.class);
                try (var lease = locks.acquire(WakeLockKind.DISPLAY, "Test")) {
                    assertTrue(lease.isActive());
                }
                var states = window.queryCapability(WindowStateCapability.class);
                states.setSizeConstraints(WindowSizeConstraints.min(new Size(10, 10)));
                states.setSizeConstraints(WindowSizeConstraints.UNCONSTRAINED);
                states.cancelAttention();
                assertTrue(window.queryCapability(PointerLockCapability.class).setPointerLocked(false));
                var output = window.queryCapability(SoftwarePresentCapability.class);
                assertFalse(window.supportsIndependentSoftwarePresentation());
                try (var frame = output.acquireFrame(64, 48)) {
                    assertTrue(frame.bgraOrder());
                    frame.pixels().fill((byte) 127);
                    frame.present();
                    assertEquals(64 * 48 * 4, frame.lastSyncedBytes());
                }
                try (var frame = output.acquireFrame(64, 48)) {
                    assertEquals(127, frame.pixels().get(java.lang.foreign.ValueLayout.JAVA_BYTE, 5));
                    frame.presentExact(IntDamageRegion.of(List.of(new IntRect(1, 2, 2, 3), new IntRect(50, 40, 2, 1))));
                    assertEquals(32, frame.lastSyncedBytes());
                }
                var lifecycle = window.queryCapability(HibernationCapability.class);
                long generation = window.surfaceGeneration();
                lifecycle.hibernate();
                assertNull(output.acquireFrame(64, 48));
                lifecycle.resume();
                assertEquals(generation, window.surfaceGeneration());
                try (var frame = output.acquireFrame(64, 48)) { frame.present(); }
                window.setVisible(true);
                var ime = window.queryCapability(IMEInputCapability.class);
                ime.setActive(true, IMEInputMode.PASSWORD);
                ime.cancelComposition();
                ime.setActive(false, IMEInputMode.TEXT);
                var anchor = new PopupAnchor(new Rect(1, 1, 2, 3), new Point(0, 0), PopupFlipRule.NONE);
                try (var popup = window.createPopup(anchor, new Size(12, 12))) {
                    assertEquals(anchor, popup.anchor());
                    assertNotNull(popup.queryCapability(IMEInputCapability.class));
                    popup.reposition(anchor, new Size(14, 14));
                }
                assertEquals("dummy", ((SDL3PlatformHost) host).videoDriver());
                var clipboard = host.queryCapability(ClipboardCapability.class);
                clipboard.write(DataTransfer.builder().putText("test").putHTML("<b>test</b>").build());
                assertTrue(clipboard.hasFormat("text/plain;charset=utf-8"));
                assertEquals("test", clipboard.readAsync().join().getText());
                assertEquals("<b>test</b>", clipboard.readAsync().join().getHTML());
                clipboard.write(DataTransfer.ofText("next"));
                assertEquals("next", clipboard.readAsync().join().getText());
                var loop = host.eventLoop();
                var order = new ArrayList<Integer>();
                var painted = new AtomicBoolean();
                window.setEventListener(new SurfaceEventListener() {
                    /// Records event loop paint delivery.
                    @Override public void onPaintRequested() { painted.set(true); }
                });
                window.requestWakeup();
                var worker = Thread.ofPlatform().start(() -> {
                    loop.post(() -> order.add(loop.isPlatformThread() ? 1 : -1));
                    loop.post(() -> {
                        order.add(2);
                        long due = host.nanoTime() + 25_000_000L;
                        loop.scheduleAt(due + 1, loop::requestExit);
                        loop.scheduleAt(due, () -> order.add(host.nanoTime() >= due ? 3 : -1));
                        loop.scheduleAt(due, () -> order.add(-1)).run();
                        loop.scheduleAt(due, () -> order.add(4));
                    });
                });
                loop.runLoop();
                worker.join();
                assertEquals(List.of(1, 2, 3, 4), order);
                assertTrue(painted.get());
            }
        }
    }
}
