package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;

/// Presentation queue borrowing its CAMetalLayer from the host with P3 and EDR HDR support.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalSwapchain implements GpuSwapchain, SwapchainColorCapability {
    /// Device and command queue.
    private final MetalDevice device;
    /// Layer owned by the window.
    private final MemorySegment layer;
    /// Generation provider.
    private final Surface surface;
    /// Whether {@code setColorspace:} is available on the layer.
    private final boolean p3Supported;
    /// Whether {@code setWantsExtendedDynamicRangeContent:} and {@code setColorspace:} are available.
    private final boolean edrSupported;
    /// Active presentation color mode.
    private SwapchainColorMode colorMode = SwapchainColorMode.SDR_SRGB;
    /// Active drawable texture format.
    private GpuTextureFormat activeFormat = GpuTextureFormat.BGRA8_UNORM;
    /// Configured physical extent.
    private int width, height;
    /// Retained only between acquire and present.
    private MemorySegment drawable = MemorySegment.NULL;
    /// Borrowed view of the acquired texture.
    private @Nullable MetalTexture image;
    /// Prevents messages to a retired layer.
    private boolean closed;

    /// Requires an explicitly typed Metal layer.
    MetalSwapchain(MetalDevice device, Surface surface, int width, int height, FramePacingConfig pacing) {
        @Nullable var cap = surface.queryCapability(NativeHandleCapability.class);
        if (cap == null || cap.nativeSurfaceKind() != NativeSurfaceKind.MACOS_METAL_LAYER || cap.nativeHandle() == 0)
            throw new UnsupportedOperationException("Expected a CAMetalLayer");
        this.device = device;
        this.surface = surface;
        layer = MemorySegment.ofAddress(cap.nativeHandle());
        p3Supported = responds(layer, "setColorspace:");
        edrSupported = p3Supported && responds(layer, "setWantsExtendedDynamicRangeContent:");
        try (var pool = pool()) {
            resize(width, height);
            send(layer, "setDevice:", device.device);
            send(layer, "setPixelFormat:", 81L);
            send(layer, "setFramebufferOnly:", (byte) 0);
            if (responds(layer, "setDisplaySyncEnabled:"))
                send(layer, "setDisplaySyncEnabled:", (byte) (pacing.mode() == FramePacingMode.UNCAPPED ? 0 : 1));
        }
        device.live.add(this);
    }

    /// Exposes optional Display P3 and EDR swapchain promotion.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == SwapchainColorCapability.class ? type.cast(this) : null;
    }

    /// Physical drawable width.
    @Override public int width() { return width; }
    /// Physical drawable height.
    @Override public int height() { return height; }
    /// Active drawable format.
    @Override public GpuTextureFormat format() { return activeFormat; }

    /// Reports whether the Metal layer supports {@code mode}.
    @Override public boolean supportsMode(SwapchainColorMode mode) {
        return switch (mode) {
            case SDR_SRGB -> true;
            case WIDE_GAMUT_P3 -> p3Supported;
            case HDR_SCRGB_LINEAR -> edrSupported;
            case HDR_PQ10 -> false;
        };
    }

    /// Returns the currently active presentation color mode.
    @Override public SwapchainColorMode activeMode() { return colorMode; }

    /// Updates CAMetalLayer pixel format, color space, and EDR flag safely.
    @Override public boolean setMode(SwapchainColorMode mode) {
        device.checkLive();
        if (closed || image != null) throw new IllegalStateException("Cannot change color mode while acquired");
        if (mode == colorMode) return true;
        if (!supportsMode(mode)) return false;
        String symbol = switch (mode) {
            case SDR_SRGB -> "kCGColorSpaceSRGB";
            case WIDE_GAMUT_P3 -> "kCGColorSpaceDisplayP3";
            case HDR_SCRGB_LINEAR -> "kCGColorSpaceExtendedLinearSRGB";
            case HDR_PQ10 -> "";
        };
        try (var pool = pool()) {
            var cs = createCgColorSpace(symbol);
            if (cs.address() == 0 && mode != SwapchainColorMode.SDR_SRGB) return false;
            boolean hdr = mode == SwapchainColorMode.HDR_SCRGB_LINEAR;
            try {
                send(layer, "setPixelFormat:", hdr ? 115L : 81L);
                if (responds(layer, "setWantsExtendedDynamicRangeContent:")) {
                    send(layer, "setWantsExtendedDynamicRangeContent:", (byte) (hdr ? 1 : 0));
                }
                if (cs.address() != 0) send(layer, "setColorspace:", cs);
            } finally {
                releaseCgColorSpace(cs);
            }
            activeFormat = hdr ? GpuTextureFormat.RGBA16_FLOAT : GpuTextureFormat.BGRA8_UNORM;
            colorMode = mode;
            return true;
        }
    }

    /// Applies the new physical size to subsequent acquisitions.
    @Override public void resize(int w, int h) {
        device.checkLive();
        if (closed || image != null) throw new IllegalStateException("Cannot resize swapchain");
        if (w <= 0 || h <= 0 || w > 16384 || h > 16384) throw new IllegalArgumentException("Invalid drawable size");
        try (var arena = Arena.ofConfined(); var pool = pool()) {
            send(layer, "setDrawableSize:", doubles(MetalStructs.drawableSize(arena, w, h)));
            width = w;
            height = h;
        }
    }

    /// A temporarily unavailable layer does not imply device loss.
    @Override public @Nullable GpuTexture acquireNextBackbuffer() {
        device.checkLive();
        if (closed || image != null) throw new IllegalStateException("Cannot acquire drawable");
        try (var pool = pool()) {
            var next = ptr(layer, "nextDrawable");
            if (next.address() == 0) return null;
            var texture = ptr(next, "texture");
            if (texture.address() == 0) return null;
            int w = (int) number(texture, "width");
            int h = (int) number(texture, "height");
            if (w <= 0 || h <= 0) return null;
            width = w;
            height = h;
            int usage = GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.COPY_SRC.mask()
                    | GpuTextureUsage.SAMPLED.mask();
            image = new MetalTexture(device, new GpuTextureDescriptor(w, h, format(), usage, "Drawable"), texture, true);
            drawable = retain(next);
            return image;
        }
    }

    /// Enqueues presentation immediately after the rendering submission on the same queue.
    @Override public PresentationFeedback present(long commitVersion) {
        device.checkLive();
        if (image == null) throw new IllegalStateException("No acquired drawable");
        try (var pool = pool()) {
            var command = ptr(device.queue, "commandBuffer");
            if (command.address() == 0) throw device.markLost("Metal presentation unavailable");
            send(command, "presentDrawable:", drawable);
            send(command, "commit");
            return new PresentationFeedback(surface.surfaceGeneration(), commitVersion, System.nanoTime(), 0, 0);
        } finally {
            detach();
        }
    }

    /// Invalidates the borrowed image before returning the drawable.
    private void detach() {
        if (image == null) return;
        image.close();
        image = null;
        release(drawable);
        drawable = MemorySegment.NULL;
    }

    /// Drops only references owned by this swapchain.
    @Override public void close() {
        if (closed) return;
        closed = true;
        detach();
        device.live.remove(this);
    }
}
