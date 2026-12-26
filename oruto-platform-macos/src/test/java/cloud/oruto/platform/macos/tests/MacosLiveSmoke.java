package cloud.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.spi.host.*;
import cloud.oruto.spi.surface.*;
import cloud.oruto.base.geometry.*;

import java.util.*;

import cloud.oruto.platform.macos.*;
import cloud.oruto.platform.macos.internal.MacosVersion;
import static org.junit.jupiter.api.Assertions.*;

import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.host.*;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.gpu.metal.MetalGpuHal;
import cloud.oruto.gpu.metal.MetalGpuHalProvider;
import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.resource.ResourceLifecycleTracker;

/// Standalone Thread 0 integration entry point.
@NotNullByDefault
public final class MacosLiveSmoke {
    /// Static launcher only.
    private MacosLiveSmoke() {}
    /// Exercises hidden windows, native panels and a worker wakeup.
    public static void main(String[] args) throws InterruptedException {
        var errors=new ArrayList<Throwable>();
        var descriptor=new WindowDescriptor("AppKit smoke",new Size(240,140),true,true);
        try (var host=new MacosPlatformHost()) {
            host.setUncaughtUpcallHandler(errors::add);
            assertNotNull(host.queryCapability(SystemAppearanceCapability.class));
            @Nullable var controllers = host.queryCapability(cloud.oruto.spi.controller.ControllerCapability.class);
            if (controllers != null) {
                controllers.setListener(new cloud.oruto.spi.controller.ControllerListener() {});
                assertFalse(controllers.setRumble(-1, 1, 1, 10));
                controllers.setListener(null);
                assertTrue(controllers.connectedControllers().isEmpty());
            }
            var power = Objects.requireNonNull(host.queryCapability(cloud.oruto.spi.host.SystemPowerCapability.class));
            assertNotNull(power.currentPowerState());
            power.setListener(value -> assertNotNull(value));
            power.setListener(null);
            var shell = Objects.requireNonNull(host.queryCapability(cloud.oruto.spi.host.DesktopLaunchCapability.class));
            assertThrows(IllegalArgumentException.class, () -> shell.openUri(java.net.URI.create("javascript:a")));
            var missing = java.nio.file.Path.of("missing-" + System.nanoTime());
            assertFalse(shell.openPath(missing).join());
            assertFalse(shell.revealInFileManager(missing).join());
            var clipboard = Objects.requireNonNull(host.queryCapability(cloud.oruto.spi.clipboard.ClipboardCapability.class));
            var changes = new java.util.concurrent.atomic.AtomicInteger();
            clipboard.setChangeListener(changes::incrementAndGet);
            // Only disposable CI desktops may have their selection replaced.
            boolean disposable = "true".equals(System.getenv("CI"));
            if (disposable) {
                clipboard.write(cloud.oruto.spi.clipboard.DataTransfer.ofText("Oruto"));
                assertEquals(1, changes.get());
            }
            clipboard.setChangeListener(null);
            if (disposable) {
                clipboard.write(cloud.oruto.spi.clipboard.DataTransfer.ofText("Done"));
                assertEquals(1, changes.get());
            }
            try (var w=host.createWindow(descriptor);
                 var session=new WindowHostSession(host,w,new UiRuntime(),new CpuSurfacePresenter()::present,
                         new ResourceLifecycleTracker(),RenderThreadingMode.INLINE)) {
                session.mount(Box.create().width(60).height(32));
                assertTrue(session.presentedCommitVersion()>0);
                assertNotNull(w.queryCapability(SoftwarePresentCapability.class));
                var version = MacosVersion.current();
                if (!version.isAtLeast(10, 11)) assertNull(w.queryCapability(NativeHandleCapability.class));
                var title = Objects.requireNonNull(w.queryCapability(TitlebarCapability.class));
                title.setTitlebarMode(TitlebarMode.MERGED);
                assertEquals(version.isAtLeast(10, 10) ? TitlebarMode.MERGED : TitlebarMode.SYSTEM, title.titlebarMode());
                if (!version.isAtLeast(10, 10)) {
                    assertNull(host.queryCapability(cloud.oruto.spi.tray.TrayCapability.class));
                    assertNull(w.queryCapability(cloud.oruto.spi.a11y.AccessibilityCapability.class));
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
            if (new MetalGpuHalProvider().isAvailable()) try (var window=host.createWindow(descriptor);
                                                             var gpu=MetalGpuHal.createDefault()) {
                assertNotNull(window.queryCapability(NativeHandleCapability.class));
                var size=window.metrics().physicalSize();
                try (var chain=gpu.createSwapchain(window,size.width(),size.height(),FramePacingConfig.DEFAULT);
                     var encoder=gpu.beginFrame()) {
                    var image=Objects.requireNonNull(chain.acquireNextBackbuffer());
                    encoder.beginRenderPass(image,GpuLoadOp.clear(cloud.oruto.base.color.Color.TRANSPARENT),
                            new GpuViewport(0,0,size.width(),size.height()));
                    encoder.endRenderPass();
                    gpu.submit(encoder);
                    chain.present(1);
                }
            } catch (UnsupportedOperationException ex) {
                if (!"No system Metal device".equals(ex.getMessage())) throw ex;
            }
            var loop=host.eventLoop();
            var worker=Thread.startVirtualThread(() -> loop.post(loop::requestExit));
            loop.runLoop();
            worker.join();
        }
        if (!errors.isEmpty()) throw new AssertionError(errors.getFirst());
    }
}
