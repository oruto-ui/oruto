package cloud.oruto.example.common;

import cloud.oruto.app.AppPresenter;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.core.host.SurfacePresenter;
import cloud.oruto.core.host.WindowHostSession;
import cloud.oruto.render.cpu.RenderResources;
import cloud.oruto.scene.tree.Scene;
import cloud.oruto.spi.gpu.GpuHal;
import cloud.oruto.spi.surface.Surface;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Example window presenter delegating GPU/CPU presentation, popup isolation, and fallback to {@link AppPresenter}.
@NotNullByDefault
@SuppressWarnings("exports")
public final class ExamplePresenter implements SurfacePresenter, AutoCloseable {
    /// Universal presenter handling native GPU, remote GPU, 3D surfaces, popups, and CPU fallback.
    private final AppPresenter delegate;

    /// Creates a presenter over the given window surface, shared render resources, and optional GPU HAL.
    public ExamplePresenter(Surface window, RenderResources resources, @Nullable GpuHal hal) {
        this(window, resources, hal, 32L << 20);
    }

    /// Creates a presenter with an explicit GPU atlas budget for large full-screen surfaces.
    public ExamplePresenter(Surface window, RenderResources resources, @Nullable GpuHal hal, long atlasBudgetBytes) {
        this.delegate = new AppPresenter(window, resources, hal, null, Math.max(32L << 20, atlasBudgetBytes));
    }

    /// Attaches the owning session so external pixel, shared, and 3D surfaces resolve cleanly.
    public void attach(@Nullable WindowHostSession session) {
        delegate.attach(session);
    }

    /// Returns the human-readable name of the active backend.
    public String activeBackendLabel() {
        return delegate.currentBackendLabel();
    }

    /// Returns true while presentation is actively using a GPU swapchain.
    public boolean usingGpu() {
        return delegate.isUsingGpu();
    }

    /// Renders one frame for either the primary window or an anchored popup.
    @Override
    public boolean present(Surface surface, Scene scene, @Nullable Rect logicalDamage) {
        return delegate.present(surface, scene, logicalDamage);
    }

    /// Trims GPU resources and CPU scratch buffers on window hibernation.
    @Override
    public void hibernate() {
        delegate.hibernate();
    }

    /// Releases the GPU swapchain, renderer, device, and cached CPU scratch buffers in safe teardown order.
    @Override
    public void close() {
        delegate.close();
    }
}
