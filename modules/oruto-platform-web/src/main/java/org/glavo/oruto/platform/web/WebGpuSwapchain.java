package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical browser canvas, redrawn in full after every presentation.
@NotNullByDefault
final class WebGpuSwapchain implements GpuSwapchain {
    /// Negotiated browser endpoint.
    private final WebGpuDevice device;
    /// Extent of the next canvas.
    private WebGpuTexture target;
    /// Rejects further acquisitions.
    private boolean closed;

    /// Installs a borrowed backbuffer.
    WebGpuSwapchain(WebGpuDevice device, int width, int height) {
        this.device = device;
        target = canvas(width, height);
    }

    /// Describes the browser-owned presentation texture.
    private WebGpuTexture canvas(int width, int height) {
        return new WebGpuTexture(device, 0, new GpuTextureDescriptor(width, height, device.format,
                GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.COPY_SRC.mask()
                        | GpuTextureUsage.SAMPLED.mask(), "Canvas"));
    }

    /// Physical width.
    @Override public int width() { return target.width(); }
    /// Physical height.
    @Override public int height() { return target.height(); }
    /// Negotiated channel order.
    @Override public GpuTextureFormat format() { return device.format; }

    /// Replaces the extent before the next acquire.
    @Override public void resize(int width, int height) {
        device.check();
        if (closed) throw new IllegalStateException("Closed canvas");
        var replacement = canvas(width, height);
        target.close();
        target = replacement;
    }

    /// Backpressure skips the frame without blocking input.
    @Override public @Nullable GpuTexture acquireNextBackbuffer() {
        if (closed) throw new IllegalStateException("Closed canvas");
        return device.acquire(this) ? target : null;
    }

    /// Flushes the submission with its commit version.
    @Override public PresentationFeedback present(long commitVersion) {
        if (closed) throw new IllegalStateException("Closed canvas");
        return device.present(this, commitVersion);
    }

    /// Releases the borrowed canvas reference.
    @Override public void close() {
        closed = true;
        target.close();
    }
}
