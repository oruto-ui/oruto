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

/// Adaptive DXGI swapchain for a borrowed HWND.
@SuppressWarnings("exports")
@NotNullByDefault
final class D3D11Swapchain implements GpuSwapchain {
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
        try (var arena = Arena.ofConfined()) {
            @Nullable var flip = createFlip(arena, device.ptr(), hwnd, width, height);
            if (flip != null) {
                chain = flip.chain();
                mode = flip.mode();
            } else {
                mode = DISCARD;
                try (var factory = create(CreateDXGIFactory1, mode.factoryId(arena))) {
                    chain = create(CreateSwapChain, factory.ptr(), device.ptr(),
                            mode.build(arena, width, height, hwnd, false));
                }
            }
        }
        try {
            buffer(width, height);
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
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
            var desc = new GpuTextureDescriptor(w, h, format(), GpuTextureUsage.COPY_SRC.mask()
                    | GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.SAMPLED.mask(), "Backbuffer");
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

    /// Physical width.
    @Override public int width() { return Objects.requireNonNull(back).width(); }
    /// Physical height.
    @Override public int height() { return Objects.requireNonNull(back).height(); }
    /// BGRA8 storage with an sRGB attachment.
    @Override public GpuTextureFormat format() { return GpuTextureFormat.BGRA8_UNORM; }

    /// Unbinds all direct and indirect references before ResizeBuffers.
    @Override public void resize(int width, int height) {
        validate(width, height);
        if (acquired) throw new IllegalStateException("Backbuffer in use");
        if (back != null && width == width() && height == height()) return;
        detach();
        try {
            ResizeBuffers.check(chain.ptr(), mode.bufferCount, width, height, 87, 0);
            buffer(width, height);
        } catch (GpuDeviceLostException lost) {
            device.removed();
            throw lost;
        }
    }

    /// Borrows buffer zero until presentation.
    @Override public @Nullable GpuTexture acquireNextBackbuffer() {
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
        } catch (GpuDeviceLostException lost) {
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
        chain.close();
        device.live.remove(this);
    }
}
