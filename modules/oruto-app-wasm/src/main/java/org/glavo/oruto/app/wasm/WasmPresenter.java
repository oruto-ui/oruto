package org.glavo.oruto.app.wasm;

import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.app.AppRenderResources;
import org.glavo.oruto.app.SwapchainColorController;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DeadlineHandle;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.render.cpu.CPUSurfacePresenter;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.render.gpu.GPUColorConfig;
import org.glavo.oruto.render.gpu.GPUExternalSurface;
import org.glavo.oruto.render.gpu.GPURenderer;
import org.glavo.oruto.render.gpu.GPURenderResources;
import org.glavo.oruto.scene.resource.SceneExternalSurface;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUDeviceLostException;
import org.glavo.oruto.spi.gpu.GPUSwapchain;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.FramePacingConfig;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/// Inline presentation with a full repaint after each renderer change.
@NotNullByDefault
public final class WasmPresenter implements SurfacePresenter, AutoCloseable {
    /// Backend in use or pending negotiation.
    @NotNullByDefault
    public enum Backend {
        /// Software presentation.
        CPU,
        /// An outstanding request keeps the current software frame interactive.
        REQUESTING,
        /// WebGPU canvas presentation.
        WEBGPU,
        /// WebGL2 canvas presentation.
        WEBGL2
    }

    /// Owns the current DOM canvas and browser event loop.
    private final WasmCanvas canvas;
    /// Directory containing both browser GPU clients and shader manifests.
    private final String assetBase;
    /// Shared across successive device generations.
    private final ResourceLifecycleTracker tracker;
    /// Observable selection across device generations.
    private final Signal<Backend> backend = Signal.of(Backend.CPU);
    /// Observable active swapchain color mode.
    private final Signal<SwapchainColorMode> swapchainColorMode = Signal.of(SwapchainColorMode.SDR_SRGB);
    /// On-demand swapchain color-space promotion and demotion hysteresis controller.
    private final SwapchainColorController colorController;
    /// Pending one-shot deadline for swapchain demotion.
    /// Shared demotion deadline and external-3D lifecycle helper.
    private final org.glavo.oruto.app.SwapchainColorLifecycle colorLifecycle =
            new org.glavo.oruto.app.SwapchainColorLifecycle();
    /// Until the initial request resolves, a resize must not claim the canvas for software.
    private boolean readyToPresent;
    /// Automatic selection can try WebGL2 after a WebGPU failure.
    private boolean automatic;
    /// A manual CPU selection cancels recovery of the last lost context.
    private boolean restoreGl;
    /// The first software frame on a new canvas has no retained pixels.
    private boolean repaint = true;
    /// Text rasterization settings persist across device replacement.
    private SubpixelLayout order = SubpixelLayout.NONE;
    /// Vertical alignment policy.
    private GlyphHintingMode hinting = GlyphHintingMode.NONE;
    /// Software path also used when the browser declines the adapter request.
    private final SceneRenderResources software;
    /// Created only when a frame needs software rasterization.
    private @Nullable CPUSurfacePresenter cpu;
    /// Same glyph outlines as software presentation.
    private final GPURenderResources resources;
    /// Owns the external surfaces mounted by this window.
    private @Nullable WindowHostSession session;
    /// Cleanup handle retained through the session's close callback.
    private WindowHostSession.@Nullable External3DResources external3DResources;
    /// Browser device, if negotiated.
    private @Nullable GPUDevice device;
    /// Scene encoder for this device generation.
    private @Nullable GPURenderer renderer;
    /// Allocated lazily when the canvas is visible and has a nonzero size.
    private @Nullable GPUSwapchain chain;

    /// Shares the application's retirement tracker with the GPU atlas.
    WasmPresenter(WasmCanvas canvas, String assetBase, SceneRenderResources fonts, ResourceLifecycleTracker tracker) {
        this.canvas = canvas;
        this.assetBase = assetBase;
        this.tracker = tracker;
        this.colorController = new SwapchainColorController(this::scheduleDemotion, swapchainColorMode::set);
        software = new SceneRenderResources(fonts.images(), fonts.glyphs(), fonts.colors(),
                id -> AppRenderResources.image(session, id));
        resources = new GPURenderResources(fonts.images(), fonts.glyphs(), fonts.colors(), id ->
                switch (AppRenderResources.externalSurface(session, id,
                        device != null && device.capabilities().supports3DDepthPass())) {
                    case null -> null;
                    case SceneExternalSurface.PixelSurface px -> new GPUExternalSurface.PixelSurface(px.frame());
                    case SceneExternalSurface.PlanarYUVSurface yuv -> {
                        @Nullable var fallback = yuv.frame().pixelFallback();
                        @Nullable var frame = fallback == null ? null : fallback.get();
                        yield frame == null ? null : new GPUExternalSurface.PixelSurface(frame);
                    }
                    case SceneExternalSurface.SharedSurface sh -> new GPUExternalSurface.SharedSurface(sh.frame());
                    case SceneExternalSurface.Rendered3D r3d -> new GPUExternalSurface.Rendered3D(
                            r3d.width(), r3d.height(), r3d.revision(), r3d.producer()::render);
                });
    }

    /// Current backend or pending negotiation.
    public Backend backend() { return backend.get(); }

    /// Reactive active swapchain presentation color mode.
    public ReadableSignal<SwapchainColorMode> activeSwapchainColorMode() { return swapchainColorMode; }

    /// Returns the browser canvas owned by this presenter.
    public WasmCanvas canvas() { return canvas; }

    /// Applies the same settings to both renderers and refreshes retained pixels.
    public void configureText(boolean lcd, boolean snap) {
        configureText(lcd ? SubpixelLayout.RGB_HORIZONTAL : SubpixelLayout.NONE,
                snap ? GlyphHintingMode.AUTO_VERTICAL : GlyphHintingMode.NONE);
    }

    /// Shares the active text policy across software and accelerated presentation.
    @Override public void configureText(SubpixelLayout layout, GlyphHintingMode mode) {
        order = layout;
        hinting = mode;
        if (cpu != null) cpu.configureText(order, hinting);
        if (renderer != null) renderer.configureText(order, hinting);
        repaint = true;
        redraw();
    }

    /// Updates display color capabilities and color-management policy across CPU and GPU presentation.
    @Override public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                                         ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        colorController.configure(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
        if (cpu != null) {
            cpu.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                    colorController.toneMapping(), colorController.policy());
        }
        repaint = true;
        redraw();
    }

    /// Schedules a single browser wakeup when a swapchain demotion deadline expires.
    private void scheduleDemotion(long deadlineNanos) {
        cancelDemotion();
        @Nullable var attached = session;
        if (attached == null || attached.runtime().isClosed()) return;
        colorLifecycle.scheduleDemotion(attached, deadlineNanos, this::redraw);
    }

    /// Cancels any armed swapchain demotion deadline.
    private void cancelDemotion() {
        colorLifecycle.cancelDemotion();
    }

    /// Mounts once after negotiation. Explicit GPU choices fall back directly to software.
    void start(String mode, Runnable mount) {
        Runnable ready = () -> {
            readyToPresent = true;
            mount.run();
        };
        switch (mode) {
            case "cpu" -> ready.run();
            case "webgl2" -> request(Backend.WEBGL2, ready);
            case "webgpu" -> request(Backend.WEBGPU, ready);
            default -> {
                automatic = true;
                request(Backend.WEBGPU, ready);
            }
        }
    }

    /// Switches to cpu, webgpu or webgl2 through software without remounting the session.
    public void select(String id, Runnable failed) {
        if (backend.peek() == Backend.REQUESTING) return;
        automatic = false;
        var target = switch (id) {
            case "webgpu" -> Backend.WEBGPU;
            case "webgl2" -> Backend.WEBGL2;
            default -> Backend.CPU;
        };
        if (target == Backend.CPU) restoreGl = false;
        if (target == backend.peek()) return;
        useCPU();
        if (target != Backend.CPU) request(target, () -> {
            if (backend.peek() == Backend.CPU) failed.run();
        });
    }

    /// Keeps the software renderer available during a device request.
    private void request(Backend target, Runnable ready) {
        restoreGl = target == Backend.WEBGL2;
        backend.set(Backend.REQUESTING);
        Consumer<@Nullable GPUDevice> connected = adapter -> {
            if (adapter == null) {
                if (automatic && target == Backend.WEBGPU) {
                    request(Backend.WEBGL2, ready);
                    return;
                }
                backend.set(Backend.CPU);
            } else {
                releaseSoftware();
                device = adapter;
                renderer = new GPURenderer(adapter, tracker);
                renderer.configureText(order, hinting);
                backend.set(target);
            }
            ready.run();
            redraw();
        };
        if (target == Backend.WEBGL2) canvas.requestWebGL2(assetBase, connected, this::redraw, this::restoreWebGL2);
        else canvas.requestWebGPU(assetBase, connected, this::redraw);
    }

    /// A restored context cannot reuse the previous device's textures or pipelines.
    private void restoreWebGL2() {
        if (!restoreGl || session == null) return;
        if (device != null && device.isLost()) useCPU();
        if (backend.peek() == Backend.CPU) request(Backend.WEBGL2, () -> {});
    }

    /// Retires the current GPU generation and schedules a full software frame.
    private void useCPU() {
        if (device == null) return;
        closeGPU();
        repaint = true;
        backend.set(Backend.CPU);
        redraw();
    }

    /// Wakes the browser even when the scene itself did not change.
    private void redraw() {
        if (session == null) return;
        session.runtime().requestCommit(DirtyDomain.PAINT);
        canvas.window().requestWakeup();
    }

    /// Attaches the window before its first presentation.
    void attach(WindowHostSession session) {
        external3DResources = session.external3DResources();
        this.session = session;
        session.addCloseListener(this::close);
    }

    /// Delivers sampled callbacks, disjoint damage, and submission identity to the active canvas backend.
    @Override public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                                     @Nullable DamageRegion damage, long presentationId) {
        if (!readyToPresent) return true;
        if (device == null || renderer == null) return presentCPU(surface, scene, pose, damage);
        try {
            if (device.isLost()) throw new GPUDeviceLostException("Canvas device lost");
            org.glavo.oruto.app.SwapchainColorLifecycle.drainRetiredExternal3D(external3DResources, device);
            var size = surface.metrics().physicalSize();
            boolean recreated = false;
            if (chain == null) {
                chain = device.createSwapchain(surface, size.width(), size.height(), FramePacingConfig.DEFAULT);
                recreated = true;
            } else if (chain.width() != size.width() || chain.height() != size.height()) {
                chain.resize(size.width(), size.height());
                recreated = true;
            }
            if (recreated) {
                // Never skip painting a newly allocated or resized blank swapchain.
                damage = null;
            }
            boolean modeSwitched = colorController.prepareFrame(device, chain, cfg -> renderer.configureColor(
                    new GPUColorConfig(cfg.targetColorSpace(), cfg.targetHeadroom(), cfg.sdrWhiteScale(),
                            cfg.toneMapping(), cfg.policy(), cfg.sdrWhiteNits(), cfg.pqOutput())), scene);
            if (!recreated && !modeSwitched && damage != null && damage.isEmpty()) {
                return true;
            }
            return renderer.renderToSwapchain(scene, pose, chain, resources, null, presentationId) != null;
        } catch (GPUDeviceLostException lost) {
            boolean tryGl = automatic && backend.peek() == Backend.WEBGPU;
            useCPU();
            if (tryGl) request(Backend.WEBGL2, () -> {});
            return presentCPU(surface, scene, pose, damage);
        }
    }

    /// The new canvas must receive all pixels before it can accept damage updates.
    private boolean presentCPU(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                               @Nullable DamageRegion damage) {
        if (cpu == null) {
            cpu = new CPUSurfacePresenter(software, 1);
            cpu.configureText(order, hinting);
        }
        cpu.configureColor(colorController.displayHeadroom(), colorController.sdrWhiteNits(),
                colorController.toneMapping(), colorController.policy());
        boolean presented = cpu.present(surface, scene, pose, repaint ? null : damage);
        if (presented) repaint = false;
        return presented;
    }

    /// Drops GPU resources after retiring the device so no pending fence can block collection.
    private void closeGPU() {
        @Nullable var swapchain = chain;
        @Nullable var batches = renderer;
        @Nullable var adapter = device;
        chain = null;
        renderer = null;
        device = null;
        cancelDemotion();
        colorController.reset();
        try (swapchain; adapter) {
            if (batches != null) {
                batches.hibernate();
                batches.close();
            }
            org.glavo.oruto.app.SwapchainColorLifecycle.releaseExternal3DIfLive(external3DResources, adapter);
        } finally {
            if (batches != null) {
                batches.collectCompleted();
            }
        }
    }

    /// Drops the software workspace after GPU promotion or suspension.
    private void releaseSoftware() {
        if (cpu == null) return;
        cpu.hibernate();
        cpu = null;
        repaint = true;
    }

    /// Trims cached workspaces without retiring an active device.
    @Override public void hibernate() {
        if (renderer != null) renderer.hibernate();
        releaseSoftware();
    }

    /// Releases all presentation resources with the window.
    @Override public void close() {
        cancelDemotion();
        closeGPU();
        external3DResources = null;
        session = null;
        releaseSoftware();
    }
}
