package org.glavo.oruto.platform.xdg.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.platform.xdg.*;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.DisplayList;
import org.glavo.oruto.scene.tree.DisplayListNode;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.clipboard.ClipboardCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/// Exercises each advertised native display independently. Clipboard contents are untouched.
@NotNullByDefault
final class XDGWaylandAndXCBSmokeTest {
    /// Small enough to fit a nested compositor.
    private static final WindowDescriptor WINDOW = new WindowDescriptor("Oruto", new Size(180, 120), true, true);

    /// Explicit display selection must not silently fall back to another protocol.
    private static void requireDisplay(XDGDisplayBackend backend) {
        assumeTrue(new XDGPlatformHostProvider().isAvailable());
        String variable = backend == XDGDisplayBackend.WAYLAND ? "WAYLAND_DISPLAY" : "DISPLAY";
        assumeTrue(!System.getenv().getOrDefault(variable, "").isBlank(), variable + " unavailable");
    }

    /// Verifies the real UID and broker framing when a filesystem session bus is present.
    @Test void sessionBus() throws Exception {
        assumeTrue(new XDGPlatformHostProvider().isAvailable());
        String address = System.getenv().getOrDefault("DBUS_SESSION_BUS_ADDRESS", "");
        assumeTrue(org.glavo.oruto.platform.xdg.internal.dbus.DbusAddress.parse(address) != null);
        try (var bus = org.glavo.oruto.platform.xdg.internal.dbus.DbusConnection.connect(address)) {
            var reply = bus.call("org.freedesktop.DBus", "/org/freedesktop/DBus",
                    "org.freedesktop.DBus", "ListNames").get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(2, reply.type());
            assertTrue(reply.body().getFirst().items().stream().anyMatch(name -> name.text().equals(bus.uniqueName())));
        }
    }

    /// Checks the two handles consumed by Vulkan WSI.
    private static void handles(Surface surface, XDGDisplayBackend backend) {
        assertNotNull(surface.queryCapability(org.glavo.oruto.spi.a11y.AccessibilityCapability.class));
        var nativeView = Objects.requireNonNull(surface.queryCapability(NativeHandleCapability.class));
        assertEquals(backend == XDGDisplayBackend.WAYLAND ? NativeSurfaceKind.WAYLAND_SURFACE
                : NativeSurfaceKind.XCB_WINDOW, nativeView.nativeSurfaceKind());
        assertNotEquals(0, nativeView.nativeHandle());
        assertNotEquals(0, nativeView.nativeDisplayHandle());
        var metrics = surface.metrics();
        assertTrue(metrics.scaleFactor() > 0);
        assertEquals(Math.round(metrics.logicalSize().width() * metrics.scaleFactor()), metrics.physicalSize().width());
        assertEquals(Math.round(metrics.logicalSize().height() * metrics.scaleFactor()), metrics.physicalSize().height());
    }

    /// A worker wakes the platform loop after it has drained native setup messages.
    private static void wake(XDGPlatformHost host) throws InterruptedException {
        assertNotNull(host.queryCapability(org.glavo.oruto.spi.dialog.FileDialogCapability.class));
        assertNotNull(host.queryCapability(org.glavo.oruto.spi.host.SystemAppearanceCapability.class));
        var loop = host.eventLoop();
        var observed = new AtomicBoolean();
        var worker = Thread.startVirtualThread(() -> {
            LockSupport.parkNanos(10_000_000L);
            loop.post(() -> {
                observed.set(loop.isPlatformThread());
                loop.requestExit();
            });
        });
        loop.runLoop();
        worker.join();
        assertTrue(observed.get());
    }

    /// Resizes before mapping must be visible immediately and must not be replayed out of order.
    @Test void x11InitialBounds() throws InterruptedException {
        requireDisplay(XDGDisplayBackend.X11);
        try (var host = new XDGPlatformHost(XDGDisplayBackend.X11);
             var window = host.createWindow(new WindowDescriptor("Placement", new Size(120, 100), false, false))) {
            var placement = Objects.requireNonNull(window.queryCapability(WindowPlacementCapability.class));
            var target = new Rect(60, 80, 240, 180);
            var earlier = new Rect(30, 40, 200, 160);
            placement.setScreenBounds(earlier);
            placement.setScreenBounds(target);
            float scale = window.metrics().scaleFactor();
            var actual = placement.screenBounds();
            assertEquals(Math.round(target.x() * scale), Math.round(actual.x() * scale));
            assertEquals(Math.round(target.y() * scale), Math.round(actual.y() * scale));
            var expected = new IntSize(Math.round(target.width() * scale), Math.round(target.height() * scale));
            assertEquals(expected, window.metrics().physicalSize());
            assertEquals(actual.size(), window.metrics().logicalSize());
            var sizes = new ArrayList<IntSize>();
            window.setEventListener(new SurfaceEventListener() {
                /// Record changes after the final requested size.
                @Override public void onMetricsChanged(SurfaceMetrics metrics) {
                    sizes.add(metrics.physicalSize());
                }
            });
            window.setVisible(true);
            wake(host);
            var obsolete = new IntSize(Math.round(earlier.width() * scale), Math.round(earlier.height() * scale));
            assertFalse(sizes.contains(obsolete), sizes.toString());
        }
    }

    /// A frame with obsolete dimensions must not reach a Wayland shared memory buffer.
    @Test void waylandStaleFrame() {
        requireDisplay(XDGDisplayBackend.WAYLAND);
        try (var host = new XDGPlatformHost(XDGDisplayBackend.WAYLAND);
             var window = host.createWindow(WINDOW)) {
            window.setVisible(true);
            var output = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
            var size = window.metrics().physicalSize();
            try (var frame = Objects.requireNonNull(output.acquireFrame(size.width() + 12, size.height()))) {
                frame.present();
                assertEquals(frame.pixels().byteSize(), frame.lastSyncedBytes());
            }
            try (var frame = Objects.requireNonNull(output.acquireFrame(size.width(), size.height()))) {
                frame.present();
                assertEquals(2 * frame.pixels().byteSize(), frame.lastSyncedBytes());
            }
        }
    }

    /// Exercises the retained software path, popup placement and surface lifecycle.
    private static void software(XDGDisplayBackend backend) throws InterruptedException {
        requireDisplay(backend);
        var errors = new ArrayList<Throwable>();
        try (var host = new XDGPlatformHost(backend)) {
            host.setUncaughtUpcallHandler(errors::add);
            assertEquals(backend, host.activeBackend());
            assertNotNull(host.queryCapability(ClipboardCapability.class));
            var controllers = Objects.requireNonNull(host.queryCapability(org.glavo.oruto.spi.controller.ControllerCapability.class));
            controllers.setListener(new org.glavo.oruto.spi.controller.ControllerListener() {});
            assertFalse(controllers.setRumble(-1, 1, 1, 10));
            controllers.setListener(null);
            assertTrue(controllers.connectedControllers().isEmpty());
            var power = Objects.requireNonNull(host.queryCapability(org.glavo.oruto.spi.host.SystemPowerCapability.class));
            assertNotNull(power.currentPowerState());
            power.setListener(value -> assertNotNull(value));
            power.setListener(null);
            var shell = Objects.requireNonNull(host.queryCapability(org.glavo.oruto.spi.host.DesktopLaunchCapability.class));
            assertThrows(IllegalArgumentException.class, () -> shell.openURI(java.net.URI.create("javascript:a")));
            var missing = java.nio.file.Path.of("missing-" + System.nanoTime());
            assertFalse(shell.openPath(missing).join());
            assertFalse(shell.revealInFileManager(missing).join());
            var clipboard = Objects.requireNonNull(host.queryCapability(org.glavo.oruto.spi.clipboard.ClipboardCapability.class));
            var changes = new java.util.concurrent.atomic.AtomicInteger();
            clipboard.setChangeListener(changes::incrementAndGet);
            // Only disposable CI desktops may have their selection replaced.
            boolean disposable = "true".equals(System.getenv("CI"));
            if (disposable) {
                clipboard.write(org.glavo.oruto.spi.clipboard.DataTransfer.ofText("Oruto"));
                assertEquals(1, changes.get());
            }
            clipboard.setChangeListener(null);
            if (disposable) {
                clipboard.write(org.glavo.oruto.spi.clipboard.DataTransfer.ofText("Done"));
                assertEquals(1, changes.get());
            }
            try (var window = host.createWindow(WINDOW)) {
                window.setVisible(true);
                handles(window, backend);
                var title = Objects.requireNonNull(window.queryCapability(TitlebarCapability.class));
                title.setTitlebarMode(TitlebarMode.MERGED);
                assertEquals(TitlebarMode.MERGED, title.titlebarMode());
                var overlay = Objects.requireNonNull(window.queryCapability(OverlayCapability.class));
                overlay.setClickThrough(true);
                overlay.setClickThrough(false);
                var cursor = Objects.requireNonNull(window.queryCapability(CursorCapability.class));
                for (var shape : CursorShape.values()) cursor.setCursor(shape);
                assertNotNull(window.queryCapability(DropTargetCapability.class));
                try (var session = new WindowHostSession(host, window, new UIRuntime(), new CPUSurfacePresenter()::present,
                        new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
                    session.mount(BoxWidget.create().width(60).height(32));
                    long initial = session.presentedCommitVersion();
                    assertTrue(initial > 0);
                    var output = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
                    var size = window.metrics().physicalSize();
                    try (var frame = Objects.requireNonNull(output.acquireFrame(size.width(), size.height()))) {
                        assertTrue(frame.bgraOrder());
                        frame.pixels().set(ValueLayout.JAVA_INT_UNALIGNED, frame.strideBytes() + 4L, 0xff806040);
                        frame.present(new IntRect(1, 1, 1, 1));
                    }
                    var anchor = new PopupAnchor(new Rect(4, 4, 10, 8), Point.ZERO, PopupFlipRule.FLIP_BOTH);
                    try (var popup = window.createPopup(anchor, new Size(60, 40))) {
                        handles(popup, backend);
                        popup.reposition(anchor, new Size(64, 44));
                        assertEquals(anchor, popup.anchor());
                    }
                    var lifecycle = Objects.requireNonNull(window.queryCapability(HibernationCapability.class));
                    lifecycle.hibernate();
                    assertEquals(SurfaceLifecycleState.HIBERNATED, window.lifecycleState());
                    lifecycle.resume();
                    assertEquals(SurfaceLifecycleState.ACTIVE, window.lifecycleState());
                    session.commit();
                    assertTrue(session.presentedCommitVersion() > initial);
                    wake(host);
                }
            }
        }
        if (!errors.isEmpty()) fail("XDG upcall failed", errors.getFirst());
    }

    /// Uses an independent native surface for the GPU swapchain.
    private static void vulkan(XDGDisplayBackend backend) {
        requireDisplay(backend);
        assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0, "No Vulkan adapter");
        var errors = new ArrayList<Throwable>();
        try (var host = new XDGPlatformHost(backend)) {
            host.setUncaughtUpcallHandler(errors::add);
            try (var window = host.createWindow(WINDOW);
                 var device = VulkanGPUBackend.createDefault();
                 var renderer = new GPURenderer(device)) {
                window.setVisible(true);
                handles(window, backend);
                var metrics = window.metrics();
                var size = metrics.physicalSize();
                var draw = DisplayList.record(canvas -> canvas.fillCircle(40, 35, 20, Brush.solid(Color.BLACK)));
                try (var chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT)) {
                    for (int frame = 1; frame <= 2; frame++) {
                        var scene = Scene.of(frame, metrics.logicalSize(), metrics.scaleFactor(), Color.WHITE,
                                new DisplayListNode(1, Point.ZERO, draw));
                        @Nullable var feedback = renderer.renderToSwapchain(scene, chain, GPURenderResources.EMPTY, null);
                        assertNotNull(feedback);
                        assertEquals(frame, feedback.commitVersion());
                    }
                }
            }
        }
        if (!errors.isEmpty()) fail("WSI upcall failed", errors.getFirst());
    }

    /// Compositor-backed shared memory.
    @Test void waylandSoftware() throws InterruptedException { software(XDGDisplayBackend.WAYLAND); }

    /// XCB image transfers.
    @Test void x11Software() throws InterruptedException { software(XDGDisplayBackend.X11); }

    /// VK_KHR_wayland_surface.
    @Test void waylandVulkan() { vulkan(XDGDisplayBackend.WAYLAND); }

    /// VK_KHR_xcb_surface.
    @Test void x11Vulkan() { vulkan(XDGDisplayBackend.X11); }
}
