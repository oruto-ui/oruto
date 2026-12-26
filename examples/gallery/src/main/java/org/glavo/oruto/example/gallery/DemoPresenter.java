package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.GlyphHintingMode;

import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import java.util.function.Consumer;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.host.FallbackSurfacePresenter;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.render.cpu.*;
import org.glavo.oruto.render.gpu.*;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Routes the primary window to a GPU on request and keeps popups on the software surface.
@NotNullByDefault
@SuppressWarnings("exports")
public final class DemoPresenter implements SurfacePresenter, AutoCloseable {
    /// Session lookup shared by CPU and GPU rendering threads.
    volatile @Nullable WindowHostSession session;

    /// Borrows an immutable snapshot for the software renderer.
    private @Nullable ImageView externalImage(ExternalSurfaceId id) {
        @Nullable var frame = session == null ? null : session.resolveExternalPixelFrame(id);
        if (frame == null) return null;
        @Nullable var format = switch (frame.format()) {
            case RGBA8_UNORM -> CpuPixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> CpuPixelFormat.BGRA8_UNORM;
            default -> null;
        };
        return format == null ? null : new ImageView(frame.pixels(), frame.width(), frame.height(), frame.strideBytes(),
                format, frame.premultipliedAlpha() ? CpuAlphaMode.PREMULTIPLIED : CpuAlphaMode.STRAIGHT, ColorSpace.SRGB);
    }

    /// Resolves offscreen hardware 3D passes and imported handles before falling back to pixel rows.
    private @Nullable GpuExternalSurface externalTexture(ExternalSurfaceId id) {
        if (session == null) return null;
        if (device != null) {
            session.drainRetiredExternal3d(device.deviceGeneration());
            if (device.capabilities().supports3dDepthPass()) {
                @Nullable var f3d = session.resolveExternal3dFrame(id);
                if (f3d != null) {
                    return new GpuExternalSurface.Rendered3d(f3d.width(), f3d.height(), f3d.revision(),
                            (dev, enc, col, dep) -> f3d.producer().render(dev, enc, col, dep));
                }
            }
        }
        @Nullable var shared = session.resolveExternalSharedFrame(id);
        if (shared != null) return new GpuExternalSurface.SharedSurface(shared);
        @Nullable var frame = session.resolveExternalPixelFrame(id);
        return frame == null ? null : new GpuExternalSurface.PixelSurface(frame);
    }

    /// Primary surface, shared with the UI session.
    private final Surface window;
    /// Optional device factory selected by the application.
    private @Nullable GpuHal hal;
    /// Negotiated per-surface backend, independent of native provider selection.
    private final @Nullable RemoteGpuCapability remote;
    /// Thread-local software presenters so concurrent popup/window render threads never share scratch buffers.
    private final java.util.concurrent.ConcurrentLinkedQueue<CpuSurfacePresenter> cpus = new java.util.concurrent.ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<CpuSurfacePresenter> cpu;
    /// Optional hardware path.
    private @Nullable FallbackSurfacePresenter fallback;
    /// Image and outline adapters.
    private final GpuRenderResources resources;
    /// Lazy GPU handles owned by the presentation thread.
    private @Nullable GpuDevice device;
    /// Batch processor.
    private @Nullable GpuRenderer renderer;
    /// Primary window presentation queue.
    private volatile @Nullable GpuSwapchain chain;

    /// Uses sRGB demo images with alpha and the same glyph outlines on both paths.
    public DemoPresenter(Surface window, RenderResources data, @Nullable GpuHal hal) {
        this(window, data, hal, null);
    }

    /// Remote devices can be replaced repeatedly as browser capabilities change.
    public DemoPresenter(Surface window, RenderResources data, @Nullable GpuHal hal, @Nullable RemoteGpuCapability remote) {
        this.remote = remote;
        active = BackendOption.of(remote != null ? "raster" : hal == null ? "cpu" : hal.backendId());
        this.hal = hal;
        this.window = window;
        // The first flip-model Present permanently disables GDI on its HWND, even after
        // swapchain destruction. Keep the top-level HWND out of the GPU path from frame one.
        if (hal != null && remote == null) resetSurface();
        cpu = ThreadLocal.withInitial(() -> {
            var presenter = new CpuSurfacePresenter(new RenderResources(
                    data.images(), data.glyphs(), data.colors(), this::externalImage));
            cpus.add(presenter);
            return presenter;
        });
        resources = new GpuRenderResources(id -> {
            @Nullable var image = data.images().resolve(id);
            if (image == null) return null;
            var format = image.pixelFormat() == CpuPixelFormat.RGBA8_UNORM
                    ? GpuTextureFormat.RGBA8_UNORM : GpuTextureFormat.BGRA8_UNORM;
            return new GpuImageData(image.segment(), image.width(), image.height(), image.strideBytes(),
                    format, image.alphaMode() == CpuAlphaMode.PREMULTIPLIED);
        }, new GpuOutlines(data.glyphs()),
                data.colors(), this::externalTexture);
        fallback = hal != null ? new FallbackSurfacePresenter(this::gpu, this::recover) : null;
    }

    /// Last effective backend, also readable from the UI thread.
    private volatile BackendOption active;
    /// Retains an explicit raster choice across browser renegotiations.
    private boolean preferRemoteGpu = true;
    /// Invoked on the presenter thread when the effective selection changes.
    private volatile @Nullable Consumer<BackendOption> backendChangeListener;

    /// Returns the backend selected for the next presentation.
    public String activeBackendId() { return active.id(); }

    /// Returns a consistent snapshot of the badge and selection.
    public BackendOption activeBackendOption() { return active; }

    /// Observes both requested transitions and automatic recovery.
    public void setBackendChangeListener(@Nullable Consumer<BackendOption> listener) {
        backendChangeListener = listener;
    }

    /// Publishes only changes in the effective backend.
    private void activate(String id) {
        if (active.id().equals(id)) return;
        active = BackendOption.of(id);
        var listener = backendChangeListener;
        if (listener != null) listener.accept(active);
    }

    /// Starts a fresh fallback policy for each successful generation.
    private void selectNative(@Nullable GpuHal factory) {
        hal = factory;
        fallback = factory == null ? null : new FallbackSurfacePresenter(this::gpu, this::recover);
        activate(factory == null ? "cpu" : factory.backendId());
    }

    /// Obtains a fresh presentation target for initial GPU use or a backend change.
    private void resetSurface() {
        @Nullable var reset = window.queryCapability(PresentationSurfaceResetCapability.class);
        if (reset != null) reset.resetPresentationSurface();
    }

    /// Maps a negotiated browser remote device to its stable demo backend identifier.
    private static String remoteBackendId(GpuCapabilities caps) {
        if (caps.backendKind() == GpuBackendKind.GLES3) return "webgl2";
        if (caps.adapterName().contains("WebGL2") && caps.adapterName().contains("WebGPU")) return "webgpu+webgl2";
        return "webgpu";
    }

    /// Switches on the presenter thread inside a session barrier. Invalid choices leave the device intact.
    public synchronized BackendSwitchResult switchBackend(String target) {
        if (target.equals(active.id()) && remote == null) return new BackendSwitchResult(false, active, null);
        if (remote != null) {
            boolean isGpuTarget = target.equals("webgpu") || target.equals("webgl2")
                    || target.equals("webgpu+webgl2");
            if (!target.equals("raster") && !isGpuTarget && !target.equals("auto")) {
                return unavailable(target);
            }
            boolean automatic = target.equals("auto");
            boolean ready = remote.isRemoteGpuReady();
            if (isGpuTarget && !ready) return unavailable(target);
            preferRemoteGpu = !target.equals("raster");
            boolean wantGpu = preferRemoteGpu && ready;
            if (wantGpu && active.gpu()) return new BackendSwitchResult(false, active, null);
            if (!wantGpu && active.id().equals("raster")) return new BackendSwitchResult(false, active, null);
            @Nullable var factory = wantGpu ? remote.createRemoteGpuHal() : null;
            if (wantGpu && factory == null) {
                preferRemoteGpu = automatic;
                return unavailable(target);
            }
            hibernate();
            String id = "raster";
            if (factory != null) {
                try {
                    open(factory);
                    id = remoteBackendId(Objects.requireNonNull(device).capabilities());
                } catch (RuntimeException failure) {
                    closeGpu();
                    preferRemoteGpu = automatic;
                    return new BackendSwitchResult(false, active, "Browser GPU unavailable: " + failure.getMessage());
                }
            }
            activate(id);
            return new BackendSwitchResult(true, active, "Switched to " + active.label());
        }

        @Nullable GpuHal next;
        try {
            next = OrutoGalleryMain.gpu(target, window.queryCapability(NativeHandleCapability.class));
        } catch (RuntimeException unavailable) {
            return unavailable(target);
        }
        if (active.id().equals(next == null ? "cpu" : next.backendId())) {
            return new BackendSwitchResult(false, active, null);
        }
        var previous = hal;
        try {
            hibernate();
            resetSurface();
            if (next != null) open(next);
        } catch (RuntimeException failure) {
            try {
                closeGpu();
                resetSurface();
                if (previous != null) open(previous);
                selectNative(previous);
            } catch (RuntimeException recovery) {
                closeGpu();
                selectNative(null);
            }
            return new BackendSwitchResult(false, active, "Failed to switch to " + target + ": " + failure.getMessage());
        }
        selectNative(next);
        return new BackendSwitchResult(true, active, "Switched to " + active.label());
    }

    /// Reports rejected selections without altering native resources.
    private BackendSwitchResult unavailable(String target) {
        return new BackendSwitchResult(false, active, "Backend unavailable: " + target);
    }

    /// Releases the flip chain before painting the replacement DIB.
    private boolean recover(Surface surface, Scene scene, @Nullable Rect damage) {
        closeGpu();
        if (remote == null) {
            selectNative(null);
            resetSurface();
        } else {
            activate("raster");
        }
        return presentCpu(surface, scene, null);
    }

    /// Submits the latest physical size or skips a minimized window.
    @Override public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        return present(surface, scene, damage == null ? null : DamageRegion.of(damage));
    }

    /// Counters belong to the current presentation thread, including popup rendering.
    private final ThreadLocal<@Nullable PresentationMetrics> metrics = new ThreadLocal<>();

    /// Publishes counters only after a successful CPU submission.
    private boolean presentCpu(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        var presenter = software();
        if (!presenter.present(surface, scene, damage)) return false;
        metrics.set(PresentationMetrics.from(presenter.lastRenderStats()));
        return true;
    }

    /// Reports the most recent work of the selected backend.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return metrics.get();
    }

    /// Preserves disjoint damage through the presentation chain.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        metrics.remove();
        if (surface != window) return presentCpu(surface, scene, damage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (remote != null) return browser(remote, scene, damage);
        if (fallback == null) return presentCpu(surface, scene, damage);
        return fallback.present(surface, scene, damage);
    }

    /// A busy remote swapchain retries after acknowledgement. Only device loss changes backend.
    private boolean browser(RemoteGpuCapability capability, Scene scene, @Nullable DamageRegion damage) {
        if (device == null && !capability.isRemoteGpuReady()) activate("raster");
        if (device != null && (device.isLost() || !capability.isRemoteGpuReady())) {
            closeGpu();
            damage = null;
            activate("raster");
            System.out.println("Browser renderer: Raster PNG");
        }
        if (preferRemoteGpu && capability.isRemoteGpuReady()) {
            try {
                if (device == null) {
                    @Nullable var factory = capability.createRemoteGpuHal();
                    if (factory == null) return presentCpu(window, scene, null);
                    open(factory);
                    var caps = Objects.requireNonNull(device).capabilities();
                    activate(remoteBackendId(caps));
                    damage = null;
                    System.out.println("Browser renderer: " + caps.adapterName());
                }
                return submit(scene, damage == null ? null : damage.bounds());
            } catch (GpuDeviceLostException lost) {
                System.out.println("Browser renderer: Raster PNG (" + lost.getMessage() + ")");
                return recover(window, scene, null);
            }
        }
        return presentCpu(window, scene, damage);
    }

    /// Allocates a new device generation for the latest surface extent.
    private void open(GpuHal factory) {
        var size = window.metrics().physicalSize();
        device = factory.createDevice(window);
        renderer = new GpuRenderer(device);
        chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
    }

    /// Creates the adapter and presentation queue on first use.
    private boolean gpu(Surface surface, Scene scene, @Nullable Rect damage) {
        if (chain == null) {
            try {
                open(java.util.Objects.requireNonNull(hal));
            } catch (IllegalStateException | UnsupportedOperationException unavailable) {
                System.err.println("GPU backend unavailable: " + unavailable.getMessage());
                return false;
            }
        }
        return submit(scene, damage);
    }

    /// Resizes between submissions, never while a backbuffer is acquired.
    private boolean submit(Scene scene, @Nullable Rect damage) {
        var size = window.metrics().physicalSize();
        if (size.width() != chain.width() || size.height() != chain.height()) {
            chain.resize(size.width(), size.height());
            damage = null;
        }
        // An unchanged retained surface is already current. Skipping it is not a device failure.
        if (chain.retainsPreviousFrame() && damage != null && damage.intersect(new Rect(0, 0,
                chain.width() / scene.scaleFactor(), chain.height() / scene.scaleFactor())).isEmpty()) return true;
        renderer.configureText(order, hinting);
        return renderer.renderToSwapchain(scene, chain, resources, damage) != null;
    }

    /// Smoke runs require real GPU presentation.
    public boolean usingGpu() {
        return chain != null && (remote != null || fallback != null && !fallback.isDegraded());
    }

    /// Releases the entire device generation and software scratch memory.
    @Override public void hibernate() {
        try {
            closeGpu();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
        }
    }

    /// Retires the GPU device generation without tearing down thread-local software presenters.
    private void closeGpu() {
        @Nullable GpuDevice adapter = device;
        @Nullable GpuRenderer batches = renderer;
        @Nullable GpuSwapchain queue = chain;
        if (adapter != null && session != null && !adapter.isLost()) {
            try {
                session.releaseExternal3dResources(adapter.deviceGeneration());
            } catch (RuntimeException ignored) {
                // Device loss or teardown race already invalidated cached 3D buffers.
            }
        }
        try (adapter; batches; queue) {
            chain = null;
            renderer = null;
            device = null;
            if (batches != null) {
                try {
                    batches.collectCompleted();
                } catch (GpuDeviceLostException ignored) {
                    // Device loss already invalidated the pending generation.
                }
            }
        }
    }

    /// Retires the swapchain and thread-local software presenters before the session destroys its HWND.
    @Override public void close() {
        try {
            closeGpu();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
            cpus.clear();
            cpu.remove();
        }
    }

    /// Keeps the normalized variation instance identical on the CPU and GPU.
    @NotNullByDefault
    private record GpuOutlines(GlyphOutlineResolver source) implements GpuGlyphOutlineResolver {
        @Override public void beginHinting(FontResourceId id, float ppem, float baseline,
                                           org.glavo.oruto.scene.GlyphBlueZones lines) {
            source.beginHinting(id, ppem, baseline, lines);
        }

        /// Emits a default design.
        @Override public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
            return source.emitOutline(id, glyph, size, sink);
        }

        /// Emits the design selected during shaping.
        @Override public boolean emitOutline(FontResourceId id, int glyph, float size,
                                             VariationCoordinates coordinates, PathSink sink) {
            return source.emitOutline(id, glyph, size, coordinates, sink);
        }
    }

    private volatile SubpixelLayout order = SubpixelLayout.NONE;
    private volatile GlyphHintingMode hinting = GlyphHintingMode.NONE;

    void configureText(boolean lcd, boolean snap) {
        order = lcd ? SubpixelLayout.RGB_HORIZONTAL : SubpixelLayout.NONE;
        hinting = snap ? GlyphHintingMode.AUTO_VERTICAL : GlyphHintingMode.NONE;
    }

    private CpuSurfacePresenter software() {
        var presenter = cpu.get();
        presenter.configureText(order, hinting);
        return presenter;
    }
}
