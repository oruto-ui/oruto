package org.glavo.oruto.app;

import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.ExternalSurfaceId;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.VariationCoordinates;
import org.glavo.oruto.core.host.FallbackSurfacePresenter;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.render.cpu.CpuAlphaMode;
import org.glavo.oruto.render.cpu.CpuPixelFormat;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.render.cpu.GlyphOutlineResolver;
import org.glavo.oruto.render.cpu.ImageView;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.render.gpu.GpuExternalSurface;
import org.glavo.oruto.render.gpu.GpuGlyphOutlineResolver;
import org.glavo.oruto.render.gpu.GpuImageData;
import org.glavo.oruto.render.gpu.GpuRenderResources;
import org.glavo.oruto.render.gpu.GpuRenderer;
import org.glavo.oruto.render.gpu.PagedAtlasCache;
import org.glavo.oruto.scene.GlyphBlueZones;
import org.glavo.oruto.scene.PathSink;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GpuBackendKind;
import org.glavo.oruto.spi.gpu.GpuCapabilities;
import org.glavo.oruto.spi.gpu.GpuDevice;
import org.glavo.oruto.spi.gpu.GpuDeviceLostException;
import org.glavo.oruto.spi.gpu.GpuHal;
import org.glavo.oruto.spi.gpu.GpuSwapchain;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.PresentationSurfaceResetCapability;
import org.glavo.oruto.spi.surface.RemoteGpuCapability;
import org.glavo.oruto.spi.surface.Surface;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Universal per-window presenter supporting native GPU backends, browser remote WebGPU/WebGL2,
/// offscreen 3D/shared/pixel external surfaces, thread-local CPU popups, and zero-crash CPU fallback.
@NotNullByDefault
@SuppressWarnings("exports")
public final class AppPresenter implements SurfacePresenter, AutoCloseable {
    /// UI thread that owns the exposed reactive backend signals.
    private final Thread ownerThread = Thread.currentThread();
    /// Primary surface eligible for GPU swapchain presentation.
    private final Surface window;
    /// Optional native GPU HAL selected for this window.
    private @Nullable GpuHal hal;
    /// Optional browser remote GPU capability for WebGPU/WebGL2 negotiation.
    private final @Nullable RemoteGpuCapability remote;
    /// GPU atlas cache budget in bytes (clamped to {@link AppLaunchConfig#MIN_ATLAS_BUDGET_BYTES}).
    private final long atlasBudgetBytes;
    /// Thread-local software presenters so concurrent popup/window threads never share scratch buffers.
    private final ConcurrentLinkedQueue<CpuSurfacePresenter> cpus = new ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<CpuSurfacePresenter> cpu;
    /// GPU resource bridge adapting images, glyph outlines, color glyphs, and external surfaces.
    private final GpuRenderResources gpuResources;
    /// Reactive identifier of the currently active renderer backend.
    private final Signal<String> backendIdSignal;
    /// Reactive human-readable label of the currently active renderer backend.
    private final Signal<String> backendLabelSignal;
    /// Latest effective backend identifier readable from any thread.
    private volatile String activeId;
    /// Latest effective backend label readable from any thread.
    private volatile String activeLabel;
    /// Attached window session used to resolve external pixel, shared, and 3D frames.
    private volatile @Nullable WindowHostSession session;
    /// Optional automatic CPU fallback handler for native GPU surfaces.
    private @Nullable FallbackSurfacePresenter fallback;
    /// Shared GPU atlas cache owned while a GPU device generation is open.
    private @Nullable PagedAtlasCache atlas;
    /// Lazily opened GPU device generation.
    private @Nullable GpuDevice device;
    /// Active GPU scene renderer.
    private @Nullable GpuRenderer renderer;
    /// Active window swapchain.
    private volatile @Nullable GpuSwapchain chain;

    /// Creates a presenter over an {@link AppAssets} store.
    public AppPresenter(Surface window, AppAssets assets, @Nullable GpuHal hal,
                        @Nullable RemoteGpuCapability remote, long atlasBudgetBytes) {
        this(window, Objects.requireNonNull(assets, "assets").renderResources(), hal, remote, atlasBudgetBytes);
    }

    /// Creates a presenter over explicit {@link RenderResources}.
    public AppPresenter(Surface window, RenderResources resources, @Nullable GpuHal hal,
                        @Nullable RemoteGpuCapability remote, long atlasBudgetBytes) {
        this.window = Objects.requireNonNull(window, "window");
        Objects.requireNonNull(resources, "resources");
        this.hal = hal;
        this.remote = remote;
        this.atlasBudgetBytes = Math.max(AppLaunchConfig.MIN_ATLAS_BUDGET_BYTES, atlasBudgetBytes);
        String initialId = remote != null ? "raster" : hal == null ? "cpu" : hal.backendId();
        this.activeId = initialId;
        this.activeLabel = displayLabel(initialId);
        this.backendIdSignal = Signal.of(initialId);
        this.backendLabelSignal = Signal.of(this.activeLabel);
        // Reserve non-GPU presentation before the first flip-model Present so CPU fallback stays valid.
        if (hal != null && remote == null) resetSurface();
        this.cpu = ThreadLocal.withInitial(() -> {
            var presenter = new CpuSurfacePresenter(new RenderResources(
                    resources.images(), resources.glyphs(), resources.colors(), this::externalImage));
            cpus.add(presenter);
            return presenter;
        });
        this.gpuResources = new GpuRenderResources(
                id -> {
                    @Nullable var image = resources.images().resolve(id);
                    if (image == null) return null;
                    var format = image.pixelFormat() == CpuPixelFormat.RGBA8_UNORM
                            ? GpuTextureFormat.RGBA8_UNORM : GpuTextureFormat.BGRA8_UNORM;
                    return new GpuImageData(image.segment(), image.width(), image.height(),
                            image.strideBytes(), format, image.alphaMode() == CpuAlphaMode.PREMULTIPLIED);
                },
                new OutlinesAdapter(resources.glyphs()),
                resources.colors(),
                this::externalTexture);
        this.fallback = hal != null && remote == null
                ? new FallbackSurfacePresenter(this::presentGpu, this::recover) : null;
    }

    /// Attaches the owning {@link WindowHostSession} so external pixel, shared, and 3D surfaces resolve cleanly.
    public void attach(@Nullable WindowHostSession session) {
        this.session = session;
    }

    /// Reactive identifier of the active backend (`d3d11`, `vulkan`, `metal`, `opengl`, `gles`, `webgpu`, `webgl2`, `raster`, `cpu`).
    public ReadableSignal<String> activeBackendId() {
        return backendIdSignal;
    }

    /// Reactive human-readable label for UI diagnostics (`D3D11`, `Vulkan`, `Metal`, `OpenGL`, `GLES`, `WebGPU`, `WebGL2`, `Browser Raster`, `CPU`).
    public ReadableSignal<String> activeBackendLabel() {
        return backendLabelSignal;
    }

    /// Returns the latest backend identifier without requiring reactive subscription.
    public String currentBackendId() {
        return activeId;
    }

    /// Returns the latest human-readable backend label without requiring reactive subscription.
    public String currentBackendLabel() {
        return activeLabel;
    }

    /// Returns true when frames are currently presented through a live GPU swapchain.
    public boolean isUsingGpu() {
        return chain != null && (remote != null || (fallback != null && !fallback.isDegraded()));
    }

    /// Converts a backend identifier into a compact user-facing label.
    public static String displayLabel(String backendId) {
        return switch (backendId) {
            case "d3d11" -> "D3D11";
            case "vulkan" -> "Vulkan";
            case "metal" -> "Metal";
            case "opengl", "gl" -> "OpenGL";
            case "gles" -> "GLES";
            case "webgpu" -> "WebGPU";
            case "webgl2" -> "WebGL2";
            case "webgpu+webgl2" -> "WebGPU + WebGL2";
            case "raster" -> "Browser Raster";
            default -> "CPU";
        };
    }

    /// Maps negotiated browser remote GPU capabilities to a stable backend identifier.
    private static String remoteBackendId(GpuCapabilities caps) {
        if (caps.backendKind() == GpuBackendKind.GLES3) return "webgl2";
        if (caps.adapterName().contains("WebGL2") && caps.adapterName().contains("WebGPU")) return "webgpu+webgl2";
        return "webgpu";
    }

    /// Updates volatile snapshots and notifies UI-thread signals safely.
    private void publishBackend(String id) {
        if (activeId.equals(id)) return;
        String label = displayLabel(id);
        activeId = id;
        activeLabel = label;
        if (Thread.currentThread() == ownerThread) {
            backendIdSignal.set(id);
            backendLabelSignal.set(label);
        } else {
            @Nullable var attached = session;
            if (attached != null) {
                attached.runtime().scheduleAfterCommit(() -> {
                    if (Thread.currentThread() == ownerThread) {
                        backendIdSignal.set(activeId);
                        backendLabelSignal.set(activeLabel);
                    }
                });
            }
        }
    }

    /// Resolves an immutable external pixel frame for CPU rasterization.
    private @Nullable ImageView externalImage(ExternalSurfaceId id) {
        @Nullable var attached = session;
        if (attached == null) return null;
        @Nullable var frame = attached.resolveExternalPixelFrame(id);
        if (frame == null) return null;
        @Nullable var format = switch (frame.format()) {
            case RGBA8_UNORM -> CpuPixelFormat.RGBA8_UNORM;
            case BGRA8_UNORM -> CpuPixelFormat.BGRA8_UNORM;
            default -> null;
        };
        return format == null ? null : new ImageView(frame.pixels(), frame.width(), frame.height(),
                frame.strideBytes(), format,
                frame.premultipliedAlpha() ? CpuAlphaMode.PREMULTIPLIED : CpuAlphaMode.STRAIGHT,
                ColorSpace.SRGB);
    }

    /// Resolves offscreen hardware 3D passes, shared GPU handles, or pixel fallbacks.
    private @Nullable GpuExternalSurface externalTexture(ExternalSurfaceId id) {
        @Nullable var attached = session;
        if (attached == null) return null;
        @Nullable var adapter = device;
        if (adapter != null) {
            attached.drainRetiredExternal3d(adapter.deviceGeneration());
            if (adapter.capabilities().supports3dDepthPass()) {
                @Nullable var f3d = attached.resolveExternal3dFrame(id);
                if (f3d != null) {
                    return new GpuExternalSurface.Rendered3d(f3d.width(), f3d.height(), f3d.revision(),
                            (dev, enc, col, dep) -> f3d.producer().render(dev, enc, col, dep));
                }
            }
        }
        @Nullable var shared = attached.resolveExternalSharedFrame(id);
        if (shared != null) return new GpuExternalSurface.SharedSurface(shared);
        @Nullable var frame = attached.resolveExternalPixelFrame(id);
        return frame == null ? null : new GpuExternalSurface.PixelSurface(frame);
    }

    /// Requests a fresh native presentation surface before switching into or out of flip-model ownership.
    private void resetSurface() {
        @Nullable var reset = window.queryCapability(PresentationSurfaceResetCapability.class);
        if (reset != null) reset.resetPresentationSurface();
    }

    /// Presents one frame for the primary window or an anchored popup surface.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return present(surface, scene, logicalDamage == null ? null : DamageRegion.of(logicalDamage));
    }

    /// Counters belong to the current presentation thread, including popup rendering.
    private final ThreadLocal<@Nullable PresentationMetrics> metrics = new ThreadLocal<>();

    /// Publishes counters only after a successful CPU submission.
    private boolean presentCpu(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        var presenter = cpu.get();
        if (!presenter.present(surface, scene, damage)) return false;
        metrics.set(PresentationMetrics.from(presenter.lastRenderStats()));
        return true;
    }

    /// Reports the most recent work of the selected backend.
    @Override public @Nullable PresentationMetrics lastPresentationMetrics() {
        return metrics.get();
    }

    /// Preserves disjoint damage through the presentation chain.
    @Override public boolean present(Surface surface, Scene scene, @Nullable DamageRegion logicalDamage) {
        metrics.remove();
        if (surface != window) return presentCpu(surface, scene, logicalDamage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (remote != null) return presentRemote(remote, scene, logicalDamage);
        if (fallback == null) return presentCpu(surface, scene, logicalDamage);
        return fallback.present(surface, scene, logicalDamage);
    }

    /// Presents through negotiated browser remote WebGPU/WebGL2, falling back to raster PNG on loss.
    private boolean presentRemote(RemoteGpuCapability capability, Scene scene, @Nullable DamageRegion damage) {
        if (device == null && !capability.isRemoteGpuReady()) publishBackend("raster");
        if (device != null && (device.isLost() || !capability.isRemoteGpuReady())) {
            closeGpu();
            damage = null;
            publishBackend("raster");
        }
        if (capability.isRemoteGpuReady()) {
            try {
                if (device == null) {
                    @Nullable var factory = capability.createRemoteGpuHal();
                    if (factory == null) return presentCpu(window, scene, null);
                    openGpu(factory);
                    var caps = Objects.requireNonNull(device).capabilities();
                    publishBackend(remoteBackendId(caps));
                    damage = null;
                }
                return submitGpu(scene, damage == null ? null : damage.bounds());
            } catch (GpuDeviceLostException lost) {
                return recover(window, scene, null);
            }
        }
        return presentCpu(window, scene, damage);
    }

    /// Opens the GPU device generation on first frame and submits the scene.
    private boolean presentGpu(Surface surface, Scene scene, @Nullable Rect damage) {
        if (chain == null) {
            try {
                openGpu(Objects.requireNonNull(hal));
            } catch (IllegalStateException | UnsupportedOperationException unavailable) {
                return false;
            }
        }
        return submitGpu(scene, damage);
    }

    /// Allocates a device, atlas cache, renderer, and swapchain for the current physical size.
    private void openGpu(GpuHal factory) {
        var size = window.metrics().physicalSize();
        var adapter = factory.createDevice(window);
        @Nullable PagedAtlasCache cache = null;
        @Nullable GpuRenderer batches = null;
        @Nullable GpuSwapchain swapchain = null;
        try {
            cache = new PagedAtlasCache(adapter, new ResourceLifecycleTracker(), atlasBudgetBytes);
            batches = new GpuRenderer(cache);
            swapchain = adapter.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
            device = adapter;
            atlas = cache;
            renderer = batches;
            chain = swapchain;
        } catch (RuntimeException | Error ex) {
            @Nullable PagedAtlasCache toCloseCache = cache;
            @Nullable GpuRenderer toCloseBatches = batches;
            @Nullable GpuSwapchain toCloseSwapchain = swapchain;
            try (adapter; toCloseCache; toCloseBatches; toCloseSwapchain) {
                throw ex;
            }
        }
    }

    /// Submits the latest scene to the active swapchain, resizing between frames when necessary.
    private boolean submitGpu(Scene scene, @Nullable Rect damage) {
        var swapchain = Objects.requireNonNull(chain);
        var size = window.metrics().physicalSize();
        if (size.width() != swapchain.width() || size.height() != swapchain.height()) {
            swapchain.resize(size.width(), size.height());
            damage = null;
        }
        if (swapchain.retainsPreviousFrame() && damage != null && damage.intersect(new Rect(0, 0,
                swapchain.width() / scene.scaleFactor(), swapchain.height() / scene.scaleFactor())).isEmpty()) {
            return true;
        }
        return Objects.requireNonNull(renderer).renderToSwapchain(scene, swapchain, gpuResources, damage) != null;
    }

    /// Releases failed GPU state and paints the replacement software frame cleanly.
    private boolean recover(Surface surface, Scene scene, @Nullable Rect damage) {
        closeGpu();
        if (remote == null) {
            hal = null;
            fallback = null;
            publishBackend("cpu");
            resetSurface();
        } else {
            publishBackend("raster");
        }
        return presentCpu(surface, scene, null);
    }

    /// Releases GPU resources and trims software scratch buffers on hibernation.
    @Override
    public void hibernate() {
        try {
            closeGpu();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
        }
    }

    /// Retires the GPU device generation and thread-local CPU presenters.
    @Override
    public void close() {
        try {
            closeGpu();
        } finally {
            for (var presenter : cpus) presenter.hibernate();
            cpus.clear();
            cpu.remove();
        }
    }

    /// Safely releases the active GPU generation without disturbing thread-local software presenters.
    private void closeGpu() {
        @Nullable GpuDevice adapter = device;
        @Nullable PagedAtlasCache cache = atlas;
        @Nullable GpuRenderer batches = renderer;
        @Nullable GpuSwapchain queue = chain;
        @Nullable WindowHostSession attached = session;
        if (adapter != null && attached != null && !adapter.isLost()) {
            try {
                attached.releaseExternal3dResources(adapter.deviceGeneration());
            } catch (RuntimeException ignored) {
                // Device loss or teardown race already invalidated cached 3D buffers.
            }
        }
        try (adapter; cache; batches; queue) {
            chain = null;
            renderer = null;
            atlas = null;
            device = null;
            if (cache != null) cache.purgeAll();
            if (batches != null) {
                try {
                    batches.collectCompleted();
                } catch (GpuDeviceLostException ignored) {
                    // Device loss already retired pending frames.
                }
            }
        }
    }

    /// Bridges CPU glyph outline lookup into the GPU renderer contract.
    @NotNullByDefault
    private record OutlinesAdapter(GlyphOutlineResolver source) implements GpuGlyphOutlineResolver {
        /// Prepares vertical hinting metrics for the active glyph batch.
        @Override
        public void beginHinting(FontResourceId id, float ppem, float baseline, GlyphBlueZones lines) {
            source.beginHinting(id, ppem, baseline, lines);
        }

        /// Emits default glyph outlines.
        @Override
        public boolean emitOutline(FontResourceId id, int glyph, float size, PathSink sink) {
            return source.emitOutline(id, glyph, size, sink);
        }

        /// Emits variable-axis glyph outlines.
        @Override
        public boolean emitOutline(FontResourceId id, int glyph, float size,
                                   VariationCoordinates coordinates, PathSink sink) {
            return source.emitOutline(id, glyph, size, coordinates, sink);
        }
    }
}
