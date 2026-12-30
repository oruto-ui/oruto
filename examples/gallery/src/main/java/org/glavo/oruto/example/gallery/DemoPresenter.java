package org.glavo.oruto.example.gallery;

import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.AppPresenter;
import org.glavo.oruto.app.GPUSwitchResult;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.geometry.DamageRegion;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.host.PresentationMetrics;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.scene.SubpixelLayout;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.gpu.GPUAdapterInfo;
import org.glavo.oruto.spi.gpu.GPUBackend;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.spi.host.DisplayColorSpace;
import org.glavo.oruto.spi.surface.NativeHandleCapability;
import org.glavo.oruto.spi.surface.RemoteGPUCapability;
import org.glavo.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Gallery presenter facade delegating runtime switching, rollback, color negotiation,
/// and software fallback to {@link AppPresenter}.
@NotNullByDefault
public final class DemoPresenter implements SurfacePresenter, AutoCloseable {
    /// Primary surface, shared with the UI session.
    private final Surface window;
    /// Negotiated per-surface remote browser capability, if present.
    private final @Nullable RemoteGPUCapability remote;
    /// Underlying universal presenter owning swapchains, rollback, and CPU fallback.
    private final AppPresenter delegate;
    /// Session lookup shared by CPU and GPU rendering threads.
    volatile @Nullable WindowHostSession session;
    /// Latest effective backend option exposed to Gallery UI and tests.
    private volatile BackendOption active;
    /// Latest effective swapchain color mode observed from {@link #delegate}.
    private volatile SwapchainColorMode lastColorMode;
    /// Invoked when the effective backend option changes.
    private volatile @Nullable Consumer<BackendOption> backendChangeListener;
    /// Invoked when the effective swapchain color mode changes.
    private volatile @Nullable Consumer<SwapchainColorMode> swapchainColorModeListener;

    /// Uses sRGB demo images with alpha and the same glyph outlines on both paths.
    public DemoPresenter(Surface window, SceneRenderResources data, @Nullable GPUBackend hal) {
        this(window, data, hal, null);
    }

    /// Remote devices can be replaced repeatedly as browser capabilities change.
    public DemoPresenter(Surface window, SceneRenderResources data, @Nullable GPUBackend hal,
                         @Nullable RemoteGPUCapability remote) {
        this.window = Objects.requireNonNull(window, "window");
        this.remote = remote;
        this.delegate = new AppPresenter(window, data, hal, remote, AppLaunchConfig.DEFAULT_ATLAS_BUDGET_BYTES);
        this.active = BackendOption.of(delegate.currentBackendId(), delegate.currentAdapter(), false);
        this.lastColorMode = delegate.currentSwapchainColorMode();
    }

    /// Reports whether the selected backend depends on platform dispatch.
    @Override
    public boolean supportsIndependentPresentation(Surface surface) {
        return delegate.supportsIndependentPresentation(surface);
    }

    /// Returns the underlying {@link AppPresenter}.
    AppPresenter delegate() {
        return delegate;
    }

    /// Returns the backend selected for the next presentation.
    public String activeBackendId() {
        return active.id();
    }

    /// Returns a consistent snapshot of the badge and selection.
    public BackendOption activeBackendOption() {
        return active;
    }

    /// Returns the latest effective swapchain presentation color mode.
    public SwapchainColorMode activeSwapchainColorMode() {
        return delegate.currentSwapchainColorMode();
    }

    /// Observes both requested transitions and automatic recovery.
    public void setBackendChangeListener(@Nullable Consumer<BackendOption> listener) {
        backendChangeListener = listener;
    }

    /// Observes changes in the active swapchain color mode.
    public void setSwapchainColorModeListener(@Nullable Consumer<SwapchainColorMode> listener) {
        swapchainColorModeListener = listener;
    }

    /// Propagates the attached session to {@link #delegate} before delegating calls.
    private void syncSession() {
        delegate.attach(session);
    }

    /// Publishes changes in active backend option or swapchain color mode to registered listeners.
    private void notifyChanges() {
        String id = delegate.currentBackendId();
        @Nullable var adapter = delegate.currentAdapter();
        if (!active.id().equals(id) || !Objects.equals(active.adapter(), adapter)) {
            active = BackendOption.of(id, adapter, false);
            @Nullable var listener = backendChangeListener;
            if (listener != null) listener.accept(active);
        }
        SwapchainColorMode mode = delegate.currentSwapchainColorMode();
        if (lastColorMode != mode) {
            lastColorMode = mode;
            @Nullable var listener = swapchainColorModeListener;
            if (listener != null) listener.accept(mode);
        }
    }

    /// Converts an {@link AppPresenter} switch outcome into Gallery's {@link BackendSwitchResult}.
    private BackendSwitchResult toResult(GPUSwitchResult result) {
        notifyChanges();
        return new BackendSwitchResult(result.switched(), active, result.message());
    }

    /// Switches to the supplied {@link BackendOption} (including specific physical adapters) inside a barrier.
    public synchronized BackendSwitchResult switchOption(BackendOption option) {
        Objects.requireNonNull(option, "option");
        @Nullable var adapter = option.adapter();
        return switchTarget(option.id(), adapter);
    }

    /// Switches on the presenter thread inside a session barrier. Invalid choices leave the device intact.
    public synchronized BackendSwitchResult switchBackend(String target) {
        return switchTarget(target, null);
    }

    /// Dispatches remote, CPU, and targeted physical-adapter switches through {@link AppPresenter}.
    private BackendSwitchResult switchTarget(String target, @Nullable GPUAdapterInfo adapter) {
        syncSession();
        if (remote != null) {
            boolean isGpuTarget = target.equals("webgpu") || target.equals("webgl2")
                    || target.equals("webgpu+webgl2");
            if (!target.equals("raster") && !isGpuTarget && !target.equals("auto")) {
                return new BackendSwitchResult(false, active, "Backend unavailable: " + target);
            }
            return toResult(delegate.switchRemoteMode(!target.equals("raster")));
        }
        if ("cpu".equals(target)) {
            return toResult(delegate.switchToCPU());
        }
        int adapterIndex = adapter == null ? -1 : adapter.adapterIndex();
        @Nullable GPUBackend next;
        try {
            next = OrutoGalleryMain.gpu(target, adapterIndex, window.queryCapability(NativeHandleCapability.class));
        } catch (RuntimeException unavailable) {
            return new BackendSwitchResult(false, active, "Backend unavailable: " + target);
        }
        if (next == null) {
            return toResult(delegate.switchToCPU());
        }
        return toResult(delegate.switchGPU(next, adapter));
    }

    /// Submits the latest physical size or skips a minimized window.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable Rect damage) {
        syncSession();
        boolean ok = delegate.present(surface, scene, damage);
        notifyChanges();
        return ok;
    }

    /// Reports the most recent work of the selected backend.
    @Override
    public @Nullable PresentationMetrics lastPresentationMetrics() {
        return delegate.lastPresentationMetrics();
    }

    /// Preserves disjoint damage through the presentation chain.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable DamageRegion damage) {
        syncSession();
        boolean ok = delegate.present(surface, scene, damage);
        notifyChanges();
        return ok;
    }

    /// Presents sampled values with the default submission identity.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion damage) {
        syncSession();
        boolean ok = delegate.present(surface, scene, pose, damage);
        notifyChanges();
        return ok;
    }

    /// Preserves the submission identity across backend boundaries.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable EvaluatedPose pose,
                           @Nullable DamageRegion damage, long presentationId) {
        syncSession();
        boolean ok = delegate.present(surface, scene, pose, damage, presentationId);
        notifyChanges();
        return ok;
    }

    /// Smoke runs require real GPU presentation.
    public boolean usingGPU() {
        return delegate.isUsingGPU();
    }

    /// Releases the entire device generation and software scratch memory.
    @Override
    public void hibernate() {
        syncSession();
        delegate.hibernate();
        notifyChanges();
    }

    /// Retires the swapchain and thread-local software presenters before the session destroys its HWND.
    @Override
    public void close() {
        syncSession();
        delegate.close();
    }

    /// Applies the selected text policy to both backends.
    void configureText(boolean lcd, GlyphHintingMode mode) {
        configureText(lcd ? SubpixelLayout.RGB_HORIZONTAL : SubpixelLayout.NONE, mode);
    }

    /// Applies subpixel and hinting policy to both CPU and GPU presenters.
    @Override
    public void configureText(SubpixelLayout layout, GlyphHintingMode mode) {
        delegate.configureText(layout, mode);
    }

    /// Updates display color capabilities and color-management policy for CPU and GPU presenters.
    @Override
    public void configureColor(DisplayColorSpace colorSpace, float hdrHeadroom, float sdrWhiteNits,
                               ColorManagementPolicy policy, ToneMappingMode toneMapping) {
        delegate.configureColor(colorSpace, hdrHeadroom, sdrWhiteNits, policy, toneMapping);
    }
}
