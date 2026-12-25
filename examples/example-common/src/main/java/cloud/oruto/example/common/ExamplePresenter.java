package cloud.oruto.example.common;

import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.base.resource.VariationCoordinates;
import cloud.oruto.core.host.FallbackSurfacePresenter;
import cloud.oruto.core.host.SurfacePresenter;
import cloud.oruto.render.cpu.CpuAlphaMode;
import cloud.oruto.render.cpu.CpuPixelFormat;
import cloud.oruto.render.cpu.CpuSurfacePresenter;
import cloud.oruto.render.cpu.GlyphOutlineResolver;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.render.gpu.GpuGlyphOutlineResolver;
import cloud.oruto.render.gpu.GpuImageData;
import cloud.oruto.render.gpu.GpuRenderResources;
import cloud.oruto.render.gpu.GpuRenderer;
import cloud.oruto.scene.GlyphBlueZones;
import cloud.oruto.scene.PathSink;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.gpu.GpuDevice;
import cloud.oruto.spi.gpu.GpuDeviceLostException;
import cloud.oruto.spi.gpu.GpuHal;
import cloud.oruto.spi.gpu.GpuSwapchain;
import cloud.oruto.spi.gpu.GpuTextureFormat;
import cloud.oruto.spi.surface.FramePacingConfig;
import cloud.oruto.spi.surface.PresentationSurfaceResetCapability;
import cloud.oruto.spi.surface.Surface;
import java.util.Objects;
import java.util.concurrent.ConcurrentLinkedQueue;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Presents the primary window through an optional GPU backend and keeps popups on thread-local CPU rasterizers.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ExamplePresenter implements SurfacePresenter, AutoCloseable {
    /// Primary surface eligible for GPU swapchain presentation.
    private final Surface window;
    /// Optional GPU HAL selected at launch.
    private @Nullable GpuHal hal;
    /// Thread-local software presenters safe across popup and window threads.
    private final ConcurrentLinkedQueue<CpuSurfacePresenter> cpus = new ConcurrentLinkedQueue<>();
    /// Per-thread software presenter lookup.
    private final ThreadLocal<CpuSurfacePresenter> cpu;
    /// GPU resource bridge adapting images, glyph outlines, and color glyphs.
    private final GpuRenderResources gpuResources;
    /// Automatic CPU fallback handler when GPU initialization or presentation fails.
    private @Nullable FallbackSurfacePresenter fallback;
    /// Lazily opened GPU device.
    private @Nullable GpuDevice device;
    /// Active GPU scene renderer.
    private @Nullable GpuRenderer renderer;
    /// Active window swapchain.
    private volatile @Nullable GpuSwapchain chain;
    /// Human-readable active renderer badge text.
    private volatile String activeLabel;

    /// Creates a presenter over the given window surface, shared render resources, and optional GPU HAL.
    public ExamplePresenter(Surface window, RenderResources resources, @Nullable GpuHal hal) {
        this.window = window;
        this.hal = hal;
        this.activeLabel = hal == null ? "CPU" : displayLabel(hal.backendId());
        if (hal != null) resetSurface();
        this.cpu = ThreadLocal.withInitial(() -> {
            var instance = new CpuSurfacePresenter(resources);
            cpus.add(instance);
            return instance;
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
                resources.colors());
        this.fallback = hal == null ? null : new FallbackSurfacePresenter(this::presentGpu, this::recover);
    }

    /// Formats a backend identifier for compact UI status pills.
    private static String displayLabel(String backendId) {
        return switch (backendId) {
            case "d3d11" -> "D3D11";
            case "vulkan" -> "Vulkan";
            case "metal" -> "Metal";
            case "webgpu" -> "WebGPU";
            default -> "CPU";
        };
    }

    /// Returns the human-readable name of the active backend.
    public String activeBackendLabel() {
        return activeLabel;
    }

    /// Returns true while presentation is actively using a GPU swapchain.
    public boolean usingGpu() {
        return chain != null && fallback != null && !fallback.isDegraded();
    }

    /// Keeps the top-level native window outside flip-model ownership so CPU fallback can paint cleanly.
    private void resetSurface() {
        @Nullable var reset = window.queryCapability(PresentationSurfaceResetCapability.class);
        if (reset != null) reset.resetPresentationSurface();
    }

    /// Renders one frame for either the primary window or an anchored popup.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        if (surface != window) return cpu.get().present(surface, scene, logicalDamage);
        if (surface.metrics().physicalSize().isEmpty()) return false;
        if (fallback == null) return cpu.get().present(surface, scene, logicalDamage);
        return fallback.present(surface, scene, logicalDamage);
    }

    /// Opens the GPU device on first frame and submits the scene to the swapchain.
    private boolean presentGpu(Surface surface, Scene scene, @Nullable Rect damage) {
        if (chain == null) {
            try {
                var size = window.metrics().physicalSize();
                device = Objects.requireNonNull(hal).createDevice();
                renderer = new GpuRenderer(device);
                chain = device.createSwapchain(window, size.width(), size.height(), FramePacingConfig.DEFAULT);
            } catch (IllegalStateException | UnsupportedOperationException unavailable) {
                return false;
            }
        }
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

    /// Permanently degrades to software presentation if the GPU device fails or is lost.
    private boolean recover(Surface surface, Scene scene, @Nullable Rect damage) {
        close();
        hal = null;
        activeLabel = "CPU";
        resetSurface();
        return cpu.get().present(surface, scene, null);
    }

    /// Trims GPU resources and CPU scratch buffers on window hibernation.
    @Override
    public void hibernate() {
        try {
            close();
        } finally {
            for (var instance : cpus) instance.hibernate();
        }
    }

    /// Releases the GPU swapchain, renderer, and device in safe teardown order.
    @Override
    public void close() {
        @Nullable GpuDevice adapter = device;
        @Nullable GpuRenderer batches = renderer;
        @Nullable GpuSwapchain queue = chain;
        try (adapter; batches; queue) {
            chain = null;
            renderer = null;
            device = null;
            if (batches != null) {
                try {
                    batches.collectCompleted();
                } catch (GpuDeviceLostException ignored) {
                    // Device loss already retired queued work.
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
