package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.Com.*;
import static org.glavo.oruto.gpu.d3d11.internal.D3D11SwapchainDesc.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Adaptive DXGI swapchain for a borrowed HWND with optional scRGB HDR promotion.
@NotNullByDefault
final class D3D11Swapchain implements GPUSwapchain, SwapchainColorCapability {
    /// DXGI_FORMAT_B8G8R8A8_UNORM.
    private static final int DXGI_FORMAT_BGRA8_UNORM = 87;
    /// DXGI_FORMAT_R16G16B16A16_FLOAT.
    private static final int DXGI_FORMAT_R16G16B16A16_FLOAT = 10;
    /// DXGI_COLOR_SPACE_RGB_FULL_G22_NONE_P709 (sRGB).
    private static final int DXGI_COLOR_SPACE_SRGB = 0;
    /// DXGI_COLOR_SPACE_RGB_FULL_G10_NONE_P709 (linear scRGB).
    private static final int DXGI_COLOR_SPACE_SCRGB = 10;
    /// DXGI_SWAP_CHAIN_COLOR_SPACE_SUPPORT_FLAG_PRESENT.
    private static final int COLOR_SPACE_SUPPORT_PRESENT = 0x1;

    /// Becomes valid only after the first complete presentation of this size.
    private boolean retained;
    /// Reused empty dirty-rectangle descriptor.
    private final MemorySegment parameters = Arena.ofAuto().allocate(32, 8);

    /// The dedicated sampled attachment survives presentation.
    @Override public boolean retainsPreviousFrame() { return retained; }

    /// Borrowed device.
    private final D3D11Device device;
    /// Surface used for feedback.
    private final Surface surface;
    /// DXGI queue.
    private final Com chain;
    /// Optional IDXGISwapChain3 interface for wide-gamut and scRGB color-space negotiation.
    private final @Nullable Com chain3;
    /// Whether the active flip swapchain advertises scRGB presentation support.
    private final boolean scRgbSupported;
    /// Active presentation color mode.
    private SwapchainColorMode colorMode = SwapchainColorMode.SDR_SRGB;
    /// Active backbuffer texture format.
    private GPUTextureFormat activeFormat = GPUTextureFormat.BGRA8_UNORM;
    /// Controls the resize count and compatible presentation method.
    private final D3D11SwapchainDesc mode;
    /// VSync interval.
    private final int interval;
    /// Backbuffer view between resizes.
    private @Nullable D3D11Texture back;
    /// DXGI output buffer for the retained sRGB attachment.
    private @Nullable Com output;
    /// Acquisition state.
    private boolean acquired;

    /// Creates the swapchain without acquiring any platform-module reference.
    D3D11Swapchain(D3D11Device device, Surface surface, int width, int height, FramePacingConfig pacing) {
        this.device = device;
        this.surface = surface;
        interval = pacing.mode() == FramePacingMode.UNCAPPED ? 0 : 1;
        @Nullable NativeHandleCapability handle = surface.queryCapability(NativeHandleCapability.class);
        long hwnd = handle == null ? 0 : handle.nativeHandle();
        if (hwnd == 0) throw new IllegalArgumentException("Missing HWND");
        validate(width, height);
        @Nullable Com queriedChain3 = null;
        boolean supportsScRgb = false;
        try (var arena = Arena.ofConfined()) {
            @Nullable var flip = createFlip(arena, device.ptr(), hwnd, width, height);
            if (flip != null) {
                chain = flip.chain();
                mode = flip.mode();
                var out = arena.allocate(ADDRESS);
                var iid3 = ints(arena, 0x94d99bdb, 0x4ab0f1f8, 0xa07d36b2, 0xb1da0e17);
                if (QueryInterface.accepted(QueryInterface.result(chain.ptr(), iid3, out))) {
                    queriedChain3 = new Com(out.get(ADDRESS, 0));
                    var flags = arena.allocate(JAVA_INT);
                    int hr = CheckColorSpaceSupport.result(queriedChain3.ptr(), DXGI_COLOR_SPACE_SCRGB, flags);
                    supportsScRgb = CheckColorSpaceSupport.accepted(hr)
                            && (flags.get(JAVA_INT, 0) & COLOR_SPACE_SUPPORT_PRESENT) != 0;
                }
            } else {
                mode = DISCARD;
                try (var factory = create(CreateDXGIFactory1, mode.factoryId(arena))) {
                    chain = create(CreateSwapChain, factory.ptr(), device.ptr(),
                            mode.build(arena, width, height, hwnd, false));
                }
            }
        }
        chain3 = queriedChain3;
        scRgbSupported = supportsScRgb;
        try {
            buffer(width, height);
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            if (chain3 != null) chain3.close();
            chain.close();
            throw failure;
        }
    }

    /// Owns the first accepted flip chain and its resize policy.
    @NotNullByDefault
    private record Flip(Com chain, D3D11SwapchainDesc mode) {}

    /// Tries native sizing before stretch for each flip effect.
    private static @Nullable Flip createFlip(Arena arena, MemorySegment device, long hwnd, int width, int height) {
        var out = arena.allocate(ADDRESS);
        if (!CreateDXGIFactory1.accepted(CreateDXGIFactory1.result(FLIP_DISCARD.factoryId(arena), out))) return null;
        try (var factory = new Com(out.get(ADDRESS, 0))) {
            var window = MemorySegment.ofAddress(hwnd);
            for (var mode : java.util.List.of(FLIP_DISCARD, FLIP_SEQUENTIAL)) {
                for (int attempt = 0; attempt < 2; attempt++) {
                    var desc = mode.build(arena, width, height, hwnd, attempt != 0);
                    out.set(ADDRESS, 0, NULL);
                    int hr = CreateSwapChainForHwnd.result(factory.ptr(), device, window, desc, NULL, NULL, out);
                    if (CreateSwapChainForHwnd.accepted(hr)) return new Flip(new Com(out.get(ADDRESS, 0)), mode);
                }
            }
        }
        return null;
    }

    /// Rejects invalid dimensions before detaching the current buffer.
    private static void validate(int w, int h) {
        if (w < 1 || h < 1 || w > 16384 || h > 16384) throw new IllegalArgumentException("Invalid backbuffer extent");
    }

    /// Acquires ID3D11Texture2D and creates an sRGB render target view.
    private void buffer(int w, int h) {
        try (var arena = Arena.ofConfined()) {
            var iid = ints(arena, 0x6f15aaf2, 0x4e89d208, 0x9548b49a, 0x9c4fd335);
            var desc = new GPUTextureDescriptor(w, h, format(), GPUTextureUsage.COPY_SRC.mask()
                    | GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(), "Backbuffer");
            var flip = create(GetBuffer, chain.ptr(), 0, iid);
            try {
                back = new D3D11Texture(device, desc, null);
                output = flip;
                retained = false;
            } catch (RuntimeException | Error failure) {
                flip.close();
                throw failure;
            }
        }
    }

    /// Exposes optional swapchain color-space promotion on flip-model swapchains.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == SwapchainColorCapability.class ? type.cast(this) : null;
    }

    /// Physical width.
    @Override public int width() { return Objects.requireNonNull(back).width(); }
    /// Physical height.
    @Override public int height() { return Objects.requireNonNull(back).height(); }
    /// Active backbuffer format.
    @Override public GPUTextureFormat format() { return activeFormat; }

    /// Reports whether this swapchain supports {@code targetMode}.
    @Override public boolean supportsMode(SwapchainColorMode targetMode) {
        return switch (targetMode) {
            case SDR_SRGB -> true;
            case HDR_SCRGB_LINEAR -> scRgbSupported;
            case WIDE_GAMUT_P3, HDR_PQ10 -> false;
        };
    }

    /// Returns the currently active swapchain color mode.
    @Override public SwapchainColorMode activeMode() { return colorMode; }

    /// Switches between SDR BGRA8 sRGB and HDR/wide-gamut R16G16B16A16_FLOAT scRGB presentation.
    @Override public boolean setMode(SwapchainColorMode targetMode) {
        if (acquired) throw new IllegalStateException("Backbuffer in use");
        if (targetMode == colorMode) return true;
        if (!supportsMode(targetMode) || chain3 == null) return false;
        int w = width(), h = height();
        SwapchainColorMode prevMode = colorMode;
        GPUTextureFormat prevFormat = activeFormat;
        int prevDxgiFormat = prevFormat == GPUTextureFormat.RGBA16_FLOAT
                ? DXGI_FORMAT_R16G16B16A16_FLOAT : DXGI_FORMAT_BGRA8_UNORM;
        int prevColorSpace = prevFormat == GPUTextureFormat.RGBA16_FLOAT
                ? DXGI_COLOR_SPACE_SCRGB : DXGI_COLOR_SPACE_SRGB;
        boolean nextHdr = targetMode == SwapchainColorMode.HDR_SCRGB_LINEAR;
        int nextDxgiFormat = nextHdr ? DXGI_FORMAT_R16G16B16A16_FLOAT : DXGI_FORMAT_BGRA8_UNORM;
        int nextColorSpace = nextHdr ? DXGI_COLOR_SPACE_SCRGB : DXGI_COLOR_SPACE_SRGB;
        GPUTextureFormat nextFormat = nextHdr ? GPUTextureFormat.RGBA16_FLOAT : GPUTextureFormat.BGRA8_UNORM;
        detach();
        try {
            int hr = ResizeBuffers.result(chain.ptr(), mode.bufferCount, w, h, nextDxgiFormat, 0);
            if (ResizeBuffers.accepted(hr)) {
                int csHr = SetColorSpace1.result(chain3.ptr(), nextColorSpace);
                if (SetColorSpace1.accepted(csHr)) {
                    activeFormat = nextFormat;
                    colorMode = targetMode;
                    buffer(w, h);
                    return true;
                }
            }
            // Restore the previous valid format and color space after a non-fatal rejection.
            ResizeBuffers.check(chain.ptr(), mode.bufferCount, w, h, prevDxgiFormat, 0);
            SetColorSpace1.result(chain3.ptr(), prevColorSpace);
            activeFormat = prevFormat;
            colorMode = prevMode;
            buffer(w, h);
            return false;
        } catch (GPUDeviceLostException lost) {
            device.removed();
            throw lost;
        }
    }

    /// Unbinds all direct and indirect references before ResizeBuffers.
    @Override public void resize(int width, int height) {
        validate(width, height);
        if (acquired) throw new IllegalStateException("Backbuffer in use");
        if (back != null && width == width() && height == height()) return;
        detach();
        int dxgiFormat = activeFormat == GPUTextureFormat.RGBA16_FLOAT
                ? DXGI_FORMAT_R16G16B16A16_FLOAT : DXGI_FORMAT_BGRA8_UNORM;
        try {
            ResizeBuffers.check(chain.ptr(), mode.bufferCount, width, height, dxgiFormat, 0);
            if (activeFormat == GPUTextureFormat.RGBA16_FLOAT && chain3 != null) {
                SetColorSpace1.result(chain3.ptr(), DXGI_COLOR_SPACE_SCRGB);
            }
            buffer(width, height);
        } catch (GPUDeviceLostException lost) {
            device.removed();
            throw lost;
        }
    }

    /// Borrows buffer zero until presentation.
    @Override public @Nullable GPUTexture acquireNextBackbuffer() {
        if (acquired) throw new IllegalStateException("Backbuffer already acquired");
        acquired = back != null;
        return back;
    }

    /// Reports submission time when hardware presentation telemetry is unavailable.
    @Override public PresentationFeedback present(long commitVersion) {
        if (!acquired) throw new IllegalStateException("No acquired backbuffer");
        acquired = false;
        try {
            if (output != null) CopyResource.run(device.context(), output.ptr(), Objects.requireNonNull(back).handle.ptr());
            if (mode == DISCARD) Present.check(chain.ptr(), interval, 0);
            else Present1.check(chain.ptr(), interval, 0, parameters);
            retained = true;
            return new PresentationFeedback(surface.surfaceGeneration(), commitVersion, System.nanoTime(), 0, 0);
        } catch (GPUDeviceLostException lost) {
            device.removed();
            throw lost;
        }
    }

    /// Breaks context references before retiring the buffer.
    private void detach() {
        if (back == null) return;
        ClearState.run(device.context());
        back.close();
        back = null;
        if (output != null) {
            output.close();
            output = null;
        }
        Flush.run(device.context());
    }

    /// Closes the queue without destroying the HWND.
    @Override public void close() {
        detach();
        if (chain3 != null) chain3.close();
        chain.close();
        device.live.remove(this);
    }
}
