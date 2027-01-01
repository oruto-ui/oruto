package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.base.geometry.*;

import java.lang.foreign.MemorySegment;
import java.util.*;

import org.glavo.oruto.platform.macos.*;
import org.glavo.oruto.platform.macos.internal.MacOSVersion;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.gpu.metal.MetalGPUBackend;
import org.glavo.oruto.gpu.metal.MetalGPUBackendProvider;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;

/// Standalone Thread 0 integration entry point.
@NotNullByDefault
public final class MacOSLiveSmoke {
    /// Static launcher only.
    private MacOSLiveSmoke() {}

    /// Installs a native menu on the AppKit thread and verifies idempotent removal.
    private static void checkApplicationMenu(MacOSPlatformHost host) {
        var bridge = Objects.requireNonNull(host.queryCapability(AppMenuCapability.class));
        var item = new AppMenuItem("save", "Save", "Ctrl+S", false, true, false, List.of());
        bridge.setApplicationMenu(List.of(new AppMenu("File", List.of(item))), id -> {});
        bridge.clearApplicationMenu();
        bridge.clearApplicationMenu();
    }

    /// Matches the host and widget both selecting merged mode before the widget is removed.
    private static void checkTitlebar(WindowSurface surface, boolean supportsMerged) {
        var title = Objects.requireNonNull(surface.queryCapability(TitlebarCapability.class));
        var parent = Objects.requireNonNull(surface.queryCapability(NativeViewHostCapability.class));
        var window = ptr(MemorySegment.ofAddress(parent.parentNativeHandle()), "window");
        assertWindowButtonsHidden(window, false);
        title.setTitlebarMode(TitlebarMode.MERGED);
        title.setTitlebarMode(TitlebarMode.MERGED);
        assertEquals(supportsMerged ? TitlebarMode.MERGED : TitlebarMode.SYSTEM, title.titlebarMode());
        assertEquals(Rect.EMPTY, title.captionControlsInset());
        assertWindowButtonsHidden(window, supportsMerged);
        title.setTitlebarMode(TitlebarMode.SYSTEM);
        assertEquals(TitlebarMode.SYSTEM, title.titlebarMode());
        assertWindowButtonsHidden(window, false);
    }

    /// Checks the actual close, miniaturize and zoom buttons of a decorated window.
    private static void assertWindowButtonsHidden(MemorySegment window, boolean hidden) {
        for (long kind = 0; kind < 3; kind++) {
            var button = (MemorySegment) msg("pl", window, "standardWindowButton:", kind);
            assertNotEquals(0L, button.address(), "Missing window button " + kind);
            assertEquals(hidden, flag(button, "isHidden"), "Window button " + kind);
        }
    }

    /// A retained NSWindow must no longer reference the closed surface's callback receiver.
    private static void checkWindowTeardown(MacOSPlatformHost host, WindowDescriptor descriptor) {
        var surface = host.createWindow(descriptor);
        var parent = Objects.requireNonNull(surface.queryCapability(NativeViewHostCapability.class));
        var view = MemorySegment.ofAddress(parent.parentNativeHandle());
        var title = Objects.requireNonNull(surface.queryCapability(TitlebarCapability.class));
        var window = ptr(ptr(view, "window"), "retain");
        try {
            assertEquals(view.address(), ptr(window, "contentView").address());
            surface.close();
            assertThrows(IllegalStateException.class, () -> title.setTitlebarMode(TitlebarMode.SYSTEM));
            assertNotEquals(view.address(), ptr(window, "contentView").address());
            assertNotEquals(view.address(), ptr(window, "firstResponder").address());
        } finally {
            send(window, "release");
        }
    }

    /// Exercises hidden windows, native panels and a worker wakeup.
    @SuppressWarnings("try")
    public static void main(String[] args) throws InterruptedException {
        var errors=new ArrayList<Throwable>();
        var descriptor=new WindowDescriptor("AppKit smoke",new Size(240,140),true,true);
        // Drain objects created outside the event loop while Java callbacks can still run.
        try (var host=new MacOSPlatformHost(); var scope=pool()) {
            host.setUncaughtUpcallHandler(errors::add);
            checkApplicationMenu(host);
            checkWindowTeardown(host, descriptor);
            assertNotNull(host.queryCapability(SystemAppearanceCapability.class));
            @Nullable var controllers = host.queryCapability(org.glavo.oruto.spi.controller.ControllerCapability.class);
            if (controllers != null) {
                controllers.setListener(new org.glavo.oruto.spi.controller.ControllerListener() {});
                assertFalse(controllers.setRumble(-1, 1, 1, 10));
                controllers.setListener(null);
                assertTrue(controllers.connectedControllers().isEmpty());
            }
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
            try (var w=host.createWindow(descriptor);
                 var session=new WindowHostSession(host,w,new UIRuntime(),new CPUSurfacePresenter()::present,
                         new ResourceLifecycleTracker(),RenderThreadingMode.INLINE)) {
                session.mount(BoxWidget.create().width(60).height(32));
                assertTrue(session.presentedCommitVersion()>0);
                assertNotNull(w.queryCapability(SoftwarePresentCapability.class));
                var version = MacOSVersion.current();
                if (!version.isAtLeast(10, 11)) assertNull(w.queryCapability(NativeHandleCapability.class));
                checkTitlebar(w, version.isAtLeast(10, 10));
                if (!version.isAtLeast(10, 10)) {
                    assertNull(host.queryCapability(org.glavo.oruto.spi.tray.TrayCapability.class));
                    assertNull(w.queryCapability(org.glavo.oruto.spi.a11y.AccessibilityCapability.class));
                    assertFalse(Objects.requireNonNull(w.queryCapability(WindowBackdropCapability.class))
                            .isBackdropSupported(WindowBackdrop.MICA));
                }
                Objects.requireNonNull(w.queryCapability(CursorCapability.class)).setCursor(CursorShape.TEXT);
                var overlay=Objects.requireNonNull(w.queryCapability(OverlayCapability.class));
                overlay.setClickThrough(true);
                overlay.setClickThrough(false);
                var anchor=new PopupAnchor(new Rect(0,0,20,20),Point.ZERO,PopupFlipRule.FLIP_BOTH);
                try (var popup=w.createPopup(anchor,new Size(80,48))) { assertEquals(anchor,popup.anchor()); }
                var h=Objects.requireNonNull(w.queryCapability(HibernationCapability.class));
                h.hibernate();
                assertEquals(SurfaceLifecycleState.HIBERNATED,w.lifecycleState());
                h.resume();
                session.commit();
                assertEquals(SurfaceLifecycleState.ACTIVE,w.lifecycleState());
            }
            if (new MetalGPUBackendProvider().isAvailable()) try (var window=host.createWindow(descriptor);
                                                             var gpu=MetalGPUBackend.createDefault()) {
                assertNotNull(window.queryCapability(NativeHandleCapability.class));
                var size=window.metrics().physicalSize();
                try (var chain=gpu.createSwapchain(window,size.width(),size.height(),FramePacingConfig.DEFAULT);
                     var encoder=gpu.beginFrame()) {
                    var image=Objects.requireNonNull(chain.acquireNextBackbuffer());
                    encoder.beginRenderPass(image,GPULoadOp.clear(org.glavo.oruto.base.color.Color.TRANSPARENT),
                            new GPUViewport(0,0,size.width(),size.height()));
                    encoder.endRenderPass();
                    gpu.submit(encoder);
                    chain.present(1);
                }
            }
            var loop=host.eventLoop();
            var order = new ArrayList<Integer>();
            var worker = Thread.startVirtualThread(() -> {
                loop.post(() -> order.add(1));
                loop.post(() -> {
                    order.add(2);
                    long due = host.nanoTime() + 5_000_000L;
                    loop.scheduleAt(due + 1, loop::requestExit);
                    loop.scheduleAt(due, () -> order.add(3));
                    loop.scheduleAt(due, () -> order.add(-1)).run();
                    loop.scheduleAt(due, () -> order.add(4));
                });
            });
            loop.runLoop();
            worker.join();
            assertEquals(List.of(1, 2, 3, 4), order);
        }
        if (!errors.isEmpty()) throw new AssertionError(errors.getFirst());
    }
}
