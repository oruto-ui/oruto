package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.COM.*;
import static org.glavo.oruto.gpu.d3d11.internal.D3D11CompositionPolicy.*;
import static org.glavo.oruto.gpu.d3d11.internal.D3D11SwapchainDesc.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Adaptive DXGI swapchain for a borrowed HWND with optional DirectComposition,
/// waitable-object frame latency pacing, and scRGB HDR promotion.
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
    private final COM chain;
    /// Optional IDXGISwapChain3 interface for wide-gamut and scRGB color-space negotiation.
    private final @Nullable COM chain3;
    /// Optional IDXGISwapChain2 interface for waitable frame-latency pacing.
    private final @Nullable COM chain2;
    /// Optional DirectComposition device owning {@link #dcompTarget} and {@link #dcompVisual}.
    private final @Nullable COM dcompDevice;
    /// Optional DirectComposition target bound to the surface HWND.
    private final @Nullable COM dcompTarget;
    /// Optional DirectComposition visual hosting the composition swapchain.
    private final @Nullable COM dcompVisual;
    /// Optional DXGI waitable frame latency handle closed via `CloseHandle`.
    private @Nullable MemorySegment waitableHandle;
    /// DXGI swapchain creation flags preserved across every `ResizeBuffers` call.
    private final int swapchainFlags;
    /// Selected presentation path.
    private final SwapchainPath path;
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
    private @Nullable COM output;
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
        @Nullable COM queriedChain3 = null;
        @Nullable COM queriedChain2 = null;
        @Nullable COM activeDcompDevice = null;
        @Nullable COM activeDcompTarget = null;
        @Nullable COM activeDcompVisual = null;
        @Nullable MemorySegment activeWaitable = null;
        int activeFlags = 0;
        SwapchainPath selectedPath;
        boolean supportsScRgb = false;
        try (var arena = Arena.ofConfined()) {
            boolean tryDcomp = D3D11CompositionPolicy.isEnabled() && DCompositionCreateDevice.available();
            @Nullable var flip = tryDcomp ? createComposition(arena, device.ptr(), hwnd, width, height) : null;
            if (flip == null) {
                flip = createFlip(arena, device.ptr(), hwnd, width, height);
            }
            if (flip != null) {
                chain = flip.chain();
                mode = flip.mode();
                activeFlags = flip.flags();
                activeDcompDevice = flip.dcompDevice();
                activeDcompTarget = flip.dcompTarget();
                activeDcompVisual = flip.dcompVisual();
                selectedPath = activeDcompDevice != null
                        ? SwapchainPath.DIRECT_COMPOSITION
                        : (activeFlags & DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT) != 0
                                ? SwapchainPath.HWND_WAITABLE
                                : SwapchainPath.HWND_FLIP;
                var out = arena.allocate(ADDRESS);
                if ((activeFlags & DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT) != 0) {
                    var iid2 = ints(arena, 0xa8be2ac4, 0x4946199f, 0x597931b3, 0xe78db99f);
                    out.set(ADDRESS, 0, NULL);
                    if (QueryInterface.accepted(QueryInterface.result(chain.ptr(), iid2, out))) {
                        queriedChain2 = new COM(out.get(ADDRESS, 0));
                        SetMaximumFrameLatency.result(queriedChain2.ptr(), 1);
                        var waitHandle = GetFrameLatencyWaitableObject.pointer(queriedChain2.ptr());
                        if (waitHandle.address() != 0) activeWaitable = waitHandle;
                    }
                }
                var iid3 = ints(arena, 0x94d99bdb, 0x4ab0f1f8, 0xa07d36b2, 0xb1da0e17);
                out.set(ADDRESS, 0, NULL);
                if (QueryInterface.accepted(QueryInterface.result(chain.ptr(), iid3, out))) {
                    queriedChain3 = new COM(out.get(ADDRESS, 0));
                    var flags = arena.allocate(JAVA_INT);
                    int hr = CheckColorSpaceSupport.result(queriedChain3.ptr(), DXGI_COLOR_SPACE_SCRGB, flags);
                    supportsScRgb = CheckColorSpaceSupport.accepted(hr)
                            && (flags.get(JAVA_INT, 0) & COLOR_SPACE_SUPPORT_PRESENT) != 0;
                }
            } else {
                mode = DISCARD;
                selectedPath = SwapchainPath.HWND_LEGACY_DISCARD;
                try (var factory = create(CreateDXGIFactory1, mode.factoryId(arena))) {
                    chain = create(CreateSwapChain, factory.ptr(), device.ptr(),
                            mode.build(arena, width, height, hwnd, false));
                }
            }
        }
        chain3 = queriedChain3;
        chain2 = queriedChain2;
        dcompDevice = activeDcompDevice;
        dcompTarget = activeDcompTarget;
        dcompVisual = activeDcompVisual;
        waitableHandle = activeWaitable;
        swapchainFlags = activeFlags;
        path = selectedPath;
        scRgbSupported = supportsScRgb;
        try {
            buffer(width, height);
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            closeResources();
            throw failure;
        }
    }

    /// Owns the first accepted flip chain and its optional DirectComposition visual tree.
    @NotNullByDefault
    private record Flip(
            COM chain,
            D3D11SwapchainDesc mode,
            int flags,
            @Nullable COM dcompDevice,
            @Nullable COM dcompTarget,
            @Nullable COM dcompVisual
    ) {}

    /// Attempts to build a Windows 8.1+ DirectComposition swapchain with `DXGI_SCALING_NONE` preferred.
    /// Returns {@code null} on any non-device-lost unavailability so callers degrade cleanly to HWND swapchains.
    private static @Nullable Flip createComposition(Arena arena, MemorySegment device, long hwnd, int width, int height) {
        var out = arena.allocate(ADDRESS);
        var iidDxgiDevice = ints(arena, 0x54ec77fa, 0x44e61377, 0xfd88328c, 0x4cc8445f);
        if (!QueryInterface.accepted(QueryInterface.result(device, iidDxgiDevice, out))) return null;
        try (var dxgiDevice = new COM(out.get(ADDRESS, 0))) {
            var iidDcomp = ints(arena, 0xC37EA93A, 0x450DE7AA, 0x46976FB1, 0xF30704CB);
            out.set(ADDRESS, 0, NULL);
            if (!DCompositionCreateDevice.accepted(DCompositionCreateDevice.result(dxgiDevice.ptr(), iidDcomp, out))) {
                return null;
            }
            var compDevice = new COM(out.get(ADDRESS, 0));
            @Nullable COM target = null;
            @Nullable COM visual = null;
            @Nullable COM swapChain = null;
            boolean transferred = false;
            try {
                out.set(ADDRESS, 0, NULL);
                if (!CreateDXGIFactory1.accepted(CreateDXGIFactory1.result(FLIP_DISCARD.factoryId(arena), out))) {
                    return null;
                }
                @Nullable D3D11SwapchainDesc selectedMode = null;
                int selectedFlags = 0;
                try (var factory = new COM(out.get(ADDRESS, 0))) {
                    outer:
                    for (var candidateMode : java.util.List.of(FLIP_DISCARD, FLIP_SEQUENTIAL)) {
                        for (int flags : new int[]{DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT, 0}) {
                            for (int alpha : new int[]{DXGI_ALPHA_MODE_PREMULTIPLIED, DXGI_ALPHA_MODE_IGNORE}) {
                                for (int attempt = 0; attempt < 2; attempt++) {
                                    var desc = candidateMode.build(arena, width, height, 0L, attempt != 0, alpha, flags);
                                    out.set(ADDRESS, 0, NULL);
                                    int hr = CreateSwapChainForComposition.result(factory.ptr(), device, desc, NULL, out);
                                    if (CreateSwapChainForComposition.accepted(hr)) {
                                        swapChain = new COM(out.get(ADDRESS, 0));
                                        selectedMode = candidateMode;
                                        selectedFlags = flags;
                                        break outer;
                                    }
                                }
                            }
                        }
                    }
                }
                if (swapChain == null || selectedMode == null) return null;
                out.set(ADDRESS, 0, NULL);
                // Keep topmost=FALSE so native child HWNDs (such as WebView2 slots) remain above rendered content.
                if (!CreateTargetForHwnd.accepted(
                        CreateTargetForHwnd.result(compDevice.ptr(), MemorySegment.ofAddress(hwnd), 0, out))) {
                    return null;
                }
                target = new COM(out.get(ADDRESS, 0));
                out.set(ADDRESS, 0, NULL);
                if (!CreateVisual.accepted(CreateVisual.result(compDevice.ptr(), out))) return null;
                visual = new COM(out.get(ADDRESS, 0));
                if (!SetContent.accepted(SetContent.result(visual.ptr(), swapChain.ptr()))) return null;
                if (!SetRoot.accepted(SetRoot.result(target.ptr(), visual.ptr()))) return null;
                if (!Commit.accepted(Commit.result(compDevice.ptr()))) return null;
                transferred = true;
                return new Flip(swapChain, selectedMode, selectedFlags, compDevice, target, visual);
            } finally {
                if (!transferred) {
                    if (visual != null) visual.close();
                    if (target != null) target.close();
                    if (swapChain != null) swapChain.close();
                    compDevice.close();
                }
            }
        }
    }

    /// Tries waitable-object flip chains (Win8.1+) before standard flip chains (Win8), preferring native sizing.
    private static @Nullable Flip createFlip(Arena arena, MemorySegment device, long hwnd, int width, int height) {
        var out = arena.allocate(ADDRESS);
        if (!CreateDXGIFactory1.accepted(CreateDXGIFactory1.result(FLIP_DISCARD.factoryId(arena), out))) return null;
        try (var factory = new COM(out.get(ADDRESS, 0))) {
            var window = MemorySegment.ofAddress(hwnd);
            for (var mode : java.util.List.of(FLIP_DISCARD, FLIP_SEQUENTIAL)) {
                for (int flags : new int[]{DXGI_SWAP_CHAIN_FLAG_FRAME_LATENCY_WAITABLE_OBJECT, 0}) {
                    for (int attempt = 0; attempt < 2; attempt++) {
                        var desc = mode.build(arena, width, height, hwnd, attempt != 0, DXGI_ALPHA_MODE_IGNORE, flags);
                        out.set(ADDRESS, 0, NULL);
                        int hr = CreateSwapChainForHwnd.result(factory.ptr(), device, window, desc, NULL, NULL, out);
                        if (CreateSwapChainForHwnd.accepted(hr)) {
                            return new Flip(new COM(out.get(ADDRESS, 0)), mode, flags, null, null, null);
                        }
                    }
                }
            }
        }
        return null;
    }

    /// Returns the presentation path chosen for this swapchain.
    SwapchainPath swapchainPath() { return path; }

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
            int hr = ResizeBuffers.result(chain.ptr(), mode.bufferCount, w, h, nextDxgiFormat, swapchainFlags);
            if (ResizeBuffers.accepted(hr)) {
                int csHr = SetColorSpace1.result(chain3.ptr(), nextColorSpace);
                if (SetColorSpace1.accepted(csHr)) {
                    activeFormat = nextFormat;
                    colorMode = targetMode;
                    buffer(w, h);
                    if (dcompDevice != null) Commit.result(dcompDevice.ptr());
                    return true;
                }
            }
            // Restore the previous valid format and color space after a non-fatal rejection.
            ResizeBuffers.check(chain.ptr(), mode.bufferCount, w, h, prevDxgiFormat, swapchainFlags);
            SetColorSpace1.result(chain3.ptr(), prevColorSpace);
            activeFormat = prevFormat;
            colorMode = prevMode;
            buffer(w, h);
            if (dcompDevice != null) Commit.result(dcompDevice.ptr());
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
            ResizeBuffers.check(chain.ptr(), mode.bufferCount, width, height, dxgiFormat, swapchainFlags);
            if (activeFormat == GPUTextureFormat.RGBA16_FLOAT && chain3 != null) {
                SetColorSpace1.result(chain3.ptr(), DXGI_COLOR_SPACE_SCRGB);
            }
            buffer(width, height);
            if (dcompDevice != null) Commit.result(dcompDevice.ptr());
        } catch (GPUDeviceLostException lost) {
            device.removed();
            throw lost;
        }
    }

    /// Borrows buffer zero until presentation, pacing via the DXGI waitable object when active.
    @Override public @Nullable GPUTexture acquireNextBackbuffer() {
        if (acquired) throw new IllegalStateException("Backbuffer already acquired");
        if (waitableHandle != null && interval != 0) {
            WaitForSingleObjectEx.result(waitableHandle, 100, 0);
        }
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
            if (dcompDevice != null) Commit.result(dcompDevice.ptr());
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

    /// Releases DirectComposition, waitable handle, and DXGI interfaces in reverse ownership order.
    private void closeResources() {
        if (dcompVisual != null) dcompVisual.close();
        if (dcompTarget != null) dcompTarget.close();
        if (dcompDevice != null) dcompDevice.close();
        if (waitableHandle != null) {
            CloseHandle.result(waitableHandle);
            waitableHandle = null;
        }
        if (chain2 != null) chain2.close();
        if (chain3 != null) chain3.close();
        chain.close();
    }

    /// Closes the queue without destroying the HWND.
    @Override public void close() {
        detach();
        closeResources();
        device.live.remove(this);
    }
}
