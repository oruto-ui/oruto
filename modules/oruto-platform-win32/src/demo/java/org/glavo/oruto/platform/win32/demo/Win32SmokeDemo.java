package org.glavo.oruto.platform.win32.demo;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.ImageResourceId;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.scene.OutlineAdapter;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ImageWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.scene.resource.SceneAlphaMode;
import org.glavo.oruto.scene.resource.ScenePixelFormat;
import org.glavo.oruto.scene.resource.SceneImageView;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.nativeview.NativeViewHostCapability;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.spi.surface.SoftwarePresentCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.SurfaceLifecycleState;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.glavo.oruto.example.gallery.DemoFonts;
import org.glavo.oruto.example.gallery.DemoPresenter;
import org.glavo.oruto.example.gallery.OrutoGalleryMain;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Opens the showcase by default. Pass `--smoke` for a hidden self-check or `--preview=file.png`
/// to save the first interactive frame without showing a window.
@NotNullByDefault
public final class Win32SmokeDemo {
    /// Entry point only.
    private Win32SmokeDemo() {}

    /// Aborts on any native callback failure or rendering mismatch.
    public static void main(String @Unmodifiable [] args) throws IOException, InterruptedException {
        long start = System.nanoTime();
        var options = new ArrayList<>(List.of(args));
        boolean d3d11 = options.remove("--backend=d3d11");
        options.remove("--backend=cpu");
        if (!options.equals(List.of("--smoke"))) {
            var shared = new ArrayList<>(List.of(args));
            shared.add("--platform=win32");
            OrutoGalleryMain.main(shared.toArray(String[]::new));
            return;
        }
        smoke(d3d11);
        System.out.println("Win32 smoke OK in " + (System.nanoTime() - start) / 1_000_000 + " ms");
    }

    /// Drives a hidden window through native message dispatch and a final in-flight frame.
    private static void smoke(boolean d3d11) throws InterruptedException {
        var callbacks = new AtomicReference<@Nullable Throwable>();
        var tracker = new ResourceLifecycleTracker();
        var id = new ImageResourceId(1);
        var releases = new AtomicInteger();
        tracker.registerBorrowed(ResourceKey.of(id), releases::incrementAndGet);
        var image = new SceneImageView(MemorySegment.ofArray(new byte[] {0, 0, 0, -1}), 1, 1, 4,
                ScenePixelFormat.RGBA8_UNORM, SceneAlphaMode.OPAQUE, ColorSpace.SRGB);
        var fallback = DemoFonts.fallback();
        if (!fallback.emitOutline(fallback.glyphId('A'), 16, true,
                new OutlineAdapter(org.glavo.oruto.scene.Path.builder()))) {
            throw new AssertionError("Missing fallback glyph");
        }
        var fonts = new DemoFonts(tracker);
        var resources = fonts.resources(key -> key.equals(id) ? image : null);
        var completed = new LinkedBlockingQueue<Long>();
        try (var host = new Win32PlatformHost()) {
            host.setUncaughtUpcallHandler(error -> callbacks.compareAndSet(null, error));
            var window = host.createWindow(new WindowDescriptor("Oruto smoke", new Size(200, 100), false, false));
            var runtime = new UIRuntime();
            long hwnd = Objects.requireNonNull(window.queryCapability(NativeViewHostCapability.class)).parentNativeHandle();
            var target = Objects.requireNonNull(window.queryCapability(NativeHandleCapability.class));
            var presenter = new DemoPresenter(window, resources, d3d11 ? new D3D11GPUBackend() : null);
            // DXGI may synchronously send messages to the owner thread during presentation.
            var mode = d3d11 ? RenderThreadingMode.INLINE : RenderThreadingMode.DEDICATED_RENDER_THREAD;
            try (fonts; presenter; var session = new WindowHostSession(host, window, runtime,
                    (surface, scene, pose, damage, presentationId) -> {
                        if (!presenter.present(surface, scene, pose, damage, presentationId)) return false;
                        if (surface == window) completed.add(scene.commitVersion());
                        return true;
                    }, tracker, mode)) {
                var clicks = new AtomicInteger();
                var button = Button.of("Advance", clicks::incrementAndGet);
                var root = RowWidget.create().children(
                        BoxWidget.create().size(10, 10).style(s -> s.bg(Color.srgb(1, 0, 0))),
                        BoxWidget.create().size(10, 10).style(s -> s.bg(Color.srgb(0, 1, 0))),
                        button, ImageWidget.of(id, new Size(8, 8)),
                        TextWidget.of("A\u591c\uD83D\uDE03"));
                session.mount(root, Environment.empty()
                        .with(Environment.FONT_MANAGER, fonts.manager()).with(TextWidget.FONTS, fonts.chain()));
                await(completed, runtime.commitVersion());

                // Exercise fractional DPI independently of the monitor hosting the test.
                runtime.configureViewport(new Size(160, 80), 1.25f, Color.WHITE);
                for (int i = 0; i < 2; i++) {
                    runtime.requestCommit(DirtyDomain.PAINT);
                    session.commit();
                    await(completed, runtime.commitVersion());
                }
                if (!d3d11) checkPixels(window);
                var anchor = new PopupAnchor(new Rect(4, 4, 16, 8), Point.ZERO, PopupFlipRule.FLIP_BOTH);
                try (var popup = session.openPopup(anchor, new Size(48, 24), BoxWidget.create())) {
                    popup.surface().reposition(anchor, new Size(56, 28));
                }

                var bounds = Objects.requireNonNull(button.layoutGeometry()).snappedLogicalBounds();
                float scale = window.metrics().scaleFactor();
                long xy = Math.round(bounds.centerX() * scale) | (long) Math.round(bounds.centerY() * scale) << 16;
                long version = runtime.commitVersion();
                host.postMessage(hwnd, 0x0201, 1, xy); // WM_LBUTTONDOWN
                host.postMessage(hwnd, 0x0202, 0, xy); // WM_LBUTTONUP
                host.eventLoop().post(host.eventLoop()::requestExit);
                host.eventLoop().runLoop();
                session.commit();
                if (d3d11 && !presenter.usingGPU()) throw new AssertionError("DXGI did not present");
                if (clicks.get() != 1 || runtime.commitVersion() <= version || releases.get() != 0) {
                    throw new AssertionError("Mouse activation or resource lifetime failed");
                }
                if (d3d11) {
                    // A GDI blit can succeed without updating the screen if DXGI ever owned the parent.
                    long gpuTarget = target.nativeHandle();
                    if (gpuTarget == hwnd) throw new AssertionError("DXGI presented to the top-level HWND");
                    session.runOnPresentBarrier(() -> {
                        if (!presenter.switchBackend("cpu").switched()) throw new AssertionError("CPU switch failed");
                    });
                    session.commit();
                    if (target.nativeHandle() == gpuTarget || presenter.usingGPU()) {
                        throw new AssertionError("CPU retained the flip-model target");
                    }
                    checkPixels(window);
                }
            }
            if (window.lifecycleState() != SurfaceLifecycleState.CLOSED || releases.get() != 1
                    || tracker.activeResourceCount() != 0) {
                throw new AssertionError("Window or image survived session close");
            }
        }
        if (callbacks.get() != null) throw new AssertionError("Native callback failed", callbacks.get());
    }

    /// Waits for each requested version so the consumer cannot coalesce the three test frames.
    private static void await(LinkedBlockingQueue<Long> frames, long version) throws InterruptedException {
        if (version < 1 || !Long.valueOf(version).equals(frames.poll(10, TimeUnit.SECONDS))) {
            throw new AssertionError("Missing presentation for version " + version);
        }
    }

    /// Checks the native top-down BGRA pixels on both sides of the shared edge.
    private static void checkPixels(Surface window) {
        var capability = Objects.requireNonNull(window.queryCapability(SoftwarePresentCapability.class));
        try (var frame = Objects.requireNonNull(capability.acquireFrame(200, 100))) {
            for (int y = 0; y < 13; y++) {
                for (int x = 0; x < 25; x++) {
                    int pixel = frame.pixels().get(ValueLayout.JAVA_INT_UNALIGNED, y * frame.strideBytes() + 4L * x);
                    if ((pixel & 0xffffff) != (x < 13 ? 0xff0000 : 0x00ff00)) {
                        throw new AssertionError("Invalid shared edge at " + x + ", " + y);
                    }
                }
            }
        }
    }
}
