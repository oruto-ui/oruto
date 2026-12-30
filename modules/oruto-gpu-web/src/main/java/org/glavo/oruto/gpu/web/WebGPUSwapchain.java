package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.PresentationFeedback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Logical browser canvas, redrawn in full after every presentation.
@NotNullByDefault
final class WebGPUSwapchain implements GPUSwapchain, SwapchainColorCapability {
    /// Negotiated browser endpoint.
    private final WebGPUDevice device;
    /// Active presentation color mode.
    private SwapchainColorMode colorMode = SwapchainColorMode.SDR_SRGB;
    /// Active canvas storage format.
    private GPUTextureFormat activeFormat;
    /// Extent of the next canvas.
    private WebGPUTexture target;
    /// Rejects further acquisitions.
    private boolean closed;

    /// Installs a borrowed backbuffer.
    WebGPUSwapchain(WebGPUDevice device, int width, int height) {
        this.device = device;
        activeFormat = device.format;
        target = canvas(width, height);
    }

    /// Exposes optional Display P3 and extended HDR WebGPU canvas configuration.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == SwapchainColorCapability.class ? type.cast(this) : null;
    }

    /// Describes the browser-owned presentation texture.
    private WebGPUTexture canvas(int width, int height) {
        return new WebGPUTexture(device, 0, new GPUTextureDescriptor(width, height, activeFormat,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask()
                        | GPUTextureUsage.SAMPLED.mask(), "Canvas"));
    }

    /// Physical width.
    @Override public int width() { return target.width(); }
    /// Physical height.
    @Override public int height() { return target.height(); }
    /// Active canvas channel format.
    @Override public GPUTextureFormat format() { return activeFormat; }

    /// WebGPU supports Display P3 and extended rgba16float; WebGL2 remains SDR.
    @Override public boolean supportsMode(SwapchainColorMode mode) {
        if (device.capabilities().backendKind() != GPUBackendKind.WEBGPU) {
            return mode == SwapchainColorMode.SDR_SRGB;
        }
        return mode == SwapchainColorMode.SDR_SRGB
                || mode == SwapchainColorMode.WIDE_GAMUT_P3
                || mode == SwapchainColorMode.HDR_SCRGB_LINEAR;
    }

    /// Returns the currently active canvas color mode.
    @Override public SwapchainColorMode activeMode() { return colorMode; }

    /// Streams opcode 17 (CONFIGURE_COLOR_MODE) to reconfigure the browser canvas cleanly.
    @Override public boolean setMode(SwapchainColorMode mode) {
        device.check();
        if (closed) throw new IllegalStateException("Closed canvas");
        if (mode == colorMode) return true;
        if (!supportsMode(mode)) return false;
        device.commands.op(17).octet(mode.ordinal());
        colorMode = mode;
        activeFormat = mode == SwapchainColorMode.HDR_SCRGB_LINEAR
                ? GPUTextureFormat.RGBA16_FLOAT : device.format;
        var replacement = canvas(target.width(), target.height());
        target.close();
        target = replacement;
        return true;
    }

    /// Replaces the extent before the next acquire.
    @Override public void resize(int width, int height) {
        device.check();
        if (closed) throw new IllegalStateException("Closed canvas");
        var replacement = canvas(width, height);
        target.close();
        target = replacement;
    }

    /// Backpressure skips the frame without blocking input.
    @Override public @Nullable GPUTexture acquireNextBackbuffer() {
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
