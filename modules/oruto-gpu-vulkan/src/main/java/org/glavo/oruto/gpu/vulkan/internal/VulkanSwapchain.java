package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.Arena;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;
import static java.lang.foreign.ValueLayout.*;

/// Single-queue presentation with separate acquisition, presentation semaphore lifetimes, and color-space negotiation.
@NotNullByDefault
final class VulkanSwapchain implements GPUSwapchain, SwapchainColorCapability {
    /// A surface change requires new images.
    private static final int OUT_OF_DATE = -1000001004;
    /// The image remains usable through presentation.
    private static final int SUBOPTIMAL = 1000001003;
    /// VK_COLOR_SPACE_SRGB_NONLINEAR_KHR.
    private static final int CS_SRGB = 0;
    /// VK_COLOR_SPACE_DISPLAY_P3_NONLINEAR_EXT.
    private static final int CS_DISPLAY_P3 = 1000104001;
    /// VK_COLOR_SPACE_EXTENDED_SRGB_LINEAR_EXT.
    private static final int CS_EXTENDED_LINEAR_SRGB = 1000104002;
    /// VK_COLOR_SPACE_HDR10_ST2084_EXT.
    private static final int CS_HDR10_ST2084 = 1000104008;

    /// Matched Vulkan format and color-space pair for one swapchain mode.
    @NotNullByDefault
    private record SurfaceFormatPair(int vkFormat, int vkColorSpace) {}

    /// Cached surface formats indexed by {@link SwapchainColorMode#ordinal()}.
    private final @Nullable SurfaceFormatPair[] modeFormats = new SurfaceFormatPair[SwapchainColorMode.values().length];
    /// Currently active presentation color mode.
    private SwapchainColorMode activeColorMode = SwapchainColorMode.SDR_SRGB;
    /// Queue and dispatch owner.
    private final VulkanDevice d;
    /// Borrowed platform window.
    private final Surface window;
    /// Frame latency limit and present mode preference.
    private final FramePacingConfig pacing;
    /// Vulkan surface.
    private long surface;
    /// Active generation.
    private long chain;
    /// Borrowed swapchain images with owned views.
    private final List<VulkanTexture> images = new ArrayList<>();
    /// One presentation semaphore per image, reusable after reacquisition.
    private long[] ready = new long[0];
    /// Image availability semaphores indexed by in-flight slot.
    private final long[] acquire;
    /// Last queue wait on each acquisition semaphore.
    private final long[] retire;
    /// Current acquire slot.
    private int slot;
    /// Index awaiting submission or presentation.
    private int index = -1;
    /// True between queue submission and presentation.
    private boolean queued;
    /// Recreate at the next acquisition after a surface change.
    private boolean stale;

    /// Wraps a platform window on the selected graphics queue.
    VulkanSwapchain(VulkanDevice device, Surface window, int width, int height, FramePacingConfig pacing) {
        this.d = device;
        this.window = window;
        this.pacing = pacing;
        acquire = new long[pacing.maxInFlightFrames()];
        retire = new long[acquire.length];
        surface = WsiSurface.create(d, window);
        try {
            resize(width, height);
            d.live.add(this);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    /// Exposes optional VK_EXT_swapchain_colorspace promotion.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == SwapchainColorCapability.class ? type.cast(this) : null;
    }

    /// Physical image width.
    @Override public int width() { return images.getFirst().width(); }

    /// Physical image height.
    @Override public int height() { return images.getFirst().height(); }

    /// Byte order or HDR storage format of the active swapchain mode.
    @Override public GPUTextureFormat format() { return images.getFirst().format(); }

    /// Reports whether the surface advertises a matching format and color space for {@code mode}.
    @Override public boolean supportsMode(SwapchainColorMode mode) {
        return modeFormats[mode.ordinal()] != null;
    }

    /// Returns the currently active presentation color mode.
    @Override public SwapchainColorMode activeMode() { return activeColorMode; }

    /// Recreates the swapchain for {@code mode} using {@code oldSwapchain} handoff.
    @Override public boolean setMode(SwapchainColorMode mode) {
        d.ensureOpen();
        if (surface == 0 || index >= 0) throw new IllegalStateException("Swapchain closed or acquired");
        if (mode == activeColorMode) return true;
        if (!supportsMode(mode)) return false;
        int w = width(), h = height();
        SwapchainColorMode previous = activeColorMode;
        try {
            if (recreate(w, h, mode) && modeFormats[mode.ordinal()] != null) {
                activeColorMode = mode;
                return true;
            }
            return false;
        } catch (GPUDeviceLostException lost) {
            throw lost;
        } catch (RuntimeException failure) {
            recreate(w, h, previous);
            return false;
        }
    }

    /// Probes all supported SDR, Display P3, scRGB linear, and HDR10 PQ surface format pairs.
    private void probeSurfaceFormats(Arena arena) {
        java.util.Arrays.fill(modeFormats, null);
        var count = arena.allocate(JAVA_INT);
        d.check(d.vk.call(GET_SURFACE_FORMATS, d.physical, surface, count, 0L));
        int n = count.get(JAVA_INT, 0);
        var formats = arena.allocate(8L * n, 4);
        d.check(d.vk.call(GET_SURFACE_FORMATS, d.physical, surface, count, formats));
        boolean sdrBgra = false, sdrRgba = false, p3Bgra = false, p3Rgba = false;
        boolean scRgb = false, pq10 = false;
        for (int i = 0; i < n; i++) {
            int fmt = formats.get(JAVA_INT, 8L * i);
            int cs = formats.get(JAVA_INT, 8L * i + 4);
            if (cs == CS_SRGB) {
                if (fmt == 50 || fmt == 0) sdrBgra = true;
                if (fmt == 43) sdrRgba = true;
            } else if (cs == CS_DISPLAY_P3) {
                if (fmt == 50) p3Bgra = true;
                if (fmt == 43) p3Rgba = true;
            } else if (cs == CS_EXTENDED_LINEAR_SRGB && fmt == 97) {
                scRgb = true;
            } else if (cs == CS_HDR10_ST2084 && fmt == 64) {
                pq10 = true;
            }
        }
        if (sdrBgra) modeFormats[SwapchainColorMode.SDR_SRGB.ordinal()] = new SurfaceFormatPair(50, CS_SRGB);
        else if (sdrRgba) modeFormats[SwapchainColorMode.SDR_SRGB.ordinal()] = new SurfaceFormatPair(43, CS_SRGB);
        if (p3Bgra) modeFormats[SwapchainColorMode.WIDE_GAMUT_P3.ordinal()] = new SurfaceFormatPair(50, CS_DISPLAY_P3);
        else if (p3Rgba) modeFormats[SwapchainColorMode.WIDE_GAMUT_P3.ordinal()] = new SurfaceFormatPair(43, CS_DISPLAY_P3);
        if (scRgb) modeFormats[SwapchainColorMode.HDR_SCRGB_LINEAR.ordinal()] = new SurfaceFormatPair(97, CS_EXTENDED_LINEAR_SRGB);
        if (pq10) modeFormats[SwapchainColorMode.HDR_PQ10.ordinal()] = new SurfaceFormatPair(64, CS_HDR10_ST2084);
    }

    /// Selects the cached format and color-space pair for {@code targetMode}.
    private SurfaceFormatPair selectFormat(Arena arena, SwapchainColorMode targetMode) {
        probeSurfaceFormats(arena);
        @Nullable var pair = modeFormats[targetMode.ordinal()];
        if (pair != null) return pair;
        @Nullable var fallback = modeFormats[SwapchainColorMode.SDR_SRGB.ordinal()];
        if (fallback != null) return fallback;
        throw new IllegalStateException("Surface lacks an sRGB format");
    }

    /// Selects mailbox or immediate mode for uncapped rendering, with FIFO as fallback.
    private int presentMode(Arena arena) {
        if (pacing.mode() != FramePacingMode.UNCAPPED) return 2;
        var count = arena.allocate(JAVA_INT);
        d.check(d.vk.call(GET_PRESENT_MODES, d.physical, surface, count, 0L));
        var modes = arena.allocate(JAVA_INT, count.get(JAVA_INT, 0));
        d.check(d.vk.call(GET_PRESENT_MODES, d.physical, surface, count, modes));
        int best = 2;
        for (int n = 0; n < count.get(JAVA_INT, 0); n++) {
            int mode = modes.getAtIndex(JAVA_INT, n);
            if (mode == 1) return 1;
            if (mode == 0) best = 0;
        }
        return best;
    }

    /// Replaces all native images after pending presentation has drained.
    @Override public void resize(int width, int height) {
        if (!recreate(width, height)) throw new IllegalStateException("Surface is minimized");
    }

    /// Rebuilds the swapchain, returning false when the surface extent clamps to zero (minimized).
    private boolean recreate(int width, int height) {
        return recreate(width, height, activeColorMode);
    }

    /// Rebuilds the swapchain for {@code targetMode}, returning false when minimized.
    private boolean recreate(int width, int height, SwapchainColorMode targetMode) {
        d.ensureOpen();
        if (surface == 0 || index >= 0) throw new IllegalStateException("Swapchain closed or acquired");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid image extent");
        if (chain != 0) d.idle();
        try (var arena = Arena.ofConfined()) {
            var caps = arena.allocate(52, 4);
            d.check(d.vk.call(GET_SURFACE_CAPABILITIES, d.physical, surface, caps));
            int max = caps.get(JAVA_INT, 4);
            int desired = caps.get(JAVA_INT, 0) + 1;
            var selected = selectFormat(arena, targetMode);
            if (modeFormats[targetMode.ordinal()] == null) {
                activeColorMode = SwapchainColorMode.SDR_SRGB;
            }
            int format = selected.vkFormat();
            int colorSpace = selected.vkColorSpace();
            int supported = caps.get(JAVA_INT, 48);
            int usage = 0x11; // Color attachment and transfer source for backdrop copies.
            if ((supported & usage) != usage) throw new IllegalStateException("Unsupported image usage");
            boolean sampled = (supported & 0x04) != 0;
            if (sampled) usage |= 0x04;
            width = Math.clamp(width, caps.get(JAVA_INT, 16), caps.get(JAVA_INT, 24));
            height = Math.clamp(height, caps.get(JAVA_INT, 20), caps.get(JAVA_INT, 28));
            if (width == 0 || height == 0) return false;
            var info = struct(arena, 104, 1000001000);
            put(info, 24, surface);
            i(info, 32, max == 0 ? desired : Math.min(max, desired));
            i(info, 36, format);
            i(info, 40, colorSpace);
            i(info, 44, width);
            i(info, 48, height);
            i(info, 52, 1);
            i(info, 56, usage);
            i(info, 80, caps.get(JAVA_INT, 40));
            i(info, 84, Integer.lowestOneBit(caps.get(JAVA_INT, 44)));
            i(info, 88, presentMode(arena));
            i(info, 92, 1);
            put(info, 96, chain);
            var out = arena.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_SWAPCHAIN, d.handle, info, 0L, out));
            releaseImages();
            chain = out.get(JAVA_LONG, 0);
            var count = arena.allocate(JAVA_INT);
            d.check(d.vk.call(GET_SWAPCHAIN_IMAGES, d.handle, chain, count, 0L));
            var handles = arena.allocate(JAVA_LONG, count.get(JAVA_INT, 0));
            d.check(d.vk.call(GET_SWAPCHAIN_IMAGES, d.handle, chain, count, handles));
            ready = new long[count.get(JAVA_INT, 0)];
            var gpuFormat = switch (format) {
                case 50 -> GPUTextureFormat.BGRA8_UNORM;
                case 97 -> GPUTextureFormat.RGBA16_FLOAT;
                case 64 -> GPUTextureFormat.RGB10A2_UNORM;
                default -> GPUTextureFormat.RGBA8_UNORM;
            };
            for (int n = 0; n < ready.length; n++) {
                images.add(new VulkanTexture(d, handles.getAtIndex(JAVA_LONG, n), width, height, gpuFormat, sampled));
                ready[n] = semaphore(arena);
            }
            for (int n = 0; n < acquire.length; n++) {
                if (acquire[n] == 0) acquire[n] = semaphore(arena);
            }
            stale = false;
            return true;
        }
    }

    /// Creates an unsignaled binary semaphore.
    private long semaphore(Arena arena) {
        var out = arena.allocate(JAVA_LONG);
        d.check(d.vk.call(CREATE_SEMAPHORE, d.handle, struct(arena, 24, 9), 0L, out));
        return out.get(JAVA_LONG, 0);
    }

    /// Acquires one image and retries once after an out-of-date surface.
    @Override public @Nullable GPUTexture acquireNextBackbuffer() {
        d.ensureOpen();
        if (chain == 0 || d.acquired != null || index >= 0) throw new IllegalStateException("Invalid acquisition");
        d.awaitSerial(retire[slot]);
        try (var arena = Arena.ofConfined()) {
            var out = arena.allocate(JAVA_INT);
            for (int attempt = 0; attempt < 2; attempt++) {
                if (stale) {
                    var size = window.metrics().physicalSize();
                    if (size.isEmpty() || !recreate(size.width(), size.height())) return null;
                }
                long result = d.vk.acquireNextImageKHR(d.handle, chain, -1L, available(), 0L, out);
                stale = result == OUT_OF_DATE || result == SUBOPTIMAL;
                if (result == OUT_OF_DATE) continue;
                if (result != SUBOPTIMAL) d.check(result);
                index = out.get(JAVA_INT, 0);
                d.acquired = this;
                return current();
            }
            return null;
        }
    }

    /// Wait semaphore for the next submission.
    long available() { return acquire[slot]; }

    /// Presentation wait semaphore for this specific image.
    long finished() { return ready[index]; }

    /// Backbuffer requiring a transition before submission.
    VulkanTexture current() { return images.get(index); }

    /// Retires the acquisition wait against the successful submission.
    void submitted() {
        retire[slot] = d.submitted;
        slot = (slot + 1) % acquire.length;
        queued = true;
    }

    /// Presents exactly once after submission, issuing a minimal transition pass if nothing rendered.
    @Override public PresentationFeedback present(long commitVersion) {
        d.ensureOpen();
        if (!queued) {
            if (index < 0) throw new IllegalStateException("No submission to present");
            try (var encoder = d.beginFrame()) {
                encoder.beginRenderPass(current(), GPULoadOp.load(), new GPUViewport(0, 0, width(), height()));
                encoder.endRenderPass();
                d.submit(encoder);
            }
        }
        try (var arena = Arena.ofConfined()) {
            var info = struct(arena, 64, 1000001001);
            i(info, 16, 1);
            ptr(info, 24, arena.allocateFrom(JAVA_LONG, finished()));
            i(info, 32, 1);
            ptr(info, 40, arena.allocateFrom(JAVA_LONG, chain));
            ptr(info, 48, arena.allocateFrom(JAVA_INT, index));
            long result = d.vk.queuePresentKHR(d.queue, info);
            queued = false;
            index = -1;
            if (result == OUT_OF_DATE || result == SUBOPTIMAL) stale = true;
            else d.check(result);
            return new PresentationFeedback(window.surfaceGeneration(), commitVersion, System.nanoTime(),
                    0, result == OUT_OF_DATE ? 1 : 0);
        }
    }

    /// Drops image views before returning their borrowed storage.
    private void releaseImages() {
        for (var image : images) image.close();
        images.clear();
        for (long semaphore : ready) d.vk.call(DESTROY_SEMAPHORE, d.handle, semaphore, 0L);
        if (chain != 0) d.vk.call(DESTROY_SWAPCHAIN, d.handle, chain, 0L);
        chain = 0;
        ready = new long[0];
    }

    /// Retires the native surface while preserving its platform owner.
    @Override public void close() {
        if (surface == 0) return;
        if (d.acquired == this) d.acquired = null;
        index = -1;
        queued = false;
        try {
            if (chain != 0 && !d.isLost()) d.idle();
        } finally {
            releaseImages();
            for (long semaphore : acquire) d.vk.call(DESTROY_SEMAPHORE, d.handle, semaphore, 0L);
            d.vk.call(DESTROY_SURFACE, d.vk.instance, surface, 0L);
            chain = surface = 0;
            d.live.remove(this);
        }
    }
}
