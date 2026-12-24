package cloud.oruto.gpu.d3d11.internal;

import cloud.oruto.spi.gpu.*;
import cloud.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static cloud.oruto.gpu.d3d11.internal.Call.*;
import static cloud.oruto.gpu.d3d11.internal.Com.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Two-buffer flip-discard swapchain for a borrowed HWND.
@SuppressWarnings("exports")
@NotNullByDefault
final class D3D11Swapchain implements GpuSwapchain {
    /// Borrowed device.
    private final D3D11Device device;
    /// Surface used for feedback.
    private final Surface surface;
    /// DXGI queue.
    private final Com chain;
    /// VSync interval.
    private final int interval;
    /// Backbuffer view between resizes.
    private @Nullable D3D11Texture back;
    /// Flip buffer when the driver requires a separate sampleable sRGB attachment.
    private @Nullable Com output;
    /// Acquisition state.
    private boolean acquired;

    /// Creates the swapchain without acquiring any platform-module reference.
    D3D11Swapchain(D3D11Device device, Surface surface, int width, int height, FramePacingConfig pacing) {
        this.device = device;
        this.surface = surface;
        interval = pacing.mode() == FramePacingMode.UNCAPPED ? 0 : 1;
        @Nullable NativeHandleCapability handle = surface.queryCapability(NativeHandleCapability.class);
        if (handle == null || handle.nativeHandle() == 0) throw new IllegalArgumentException("Missing HWND");
        validate(width, height);
        try (var arena = Arena.ofConfined();
             var factory = create(CreateDXGIFactory1, ints(arena, 0x50c83a1c, 0x4c48e072, 0x3036b087, 0xd0a636fa))) {
            // DXGI_USAGE_SHADER_INPUT | DXGI_USAGE_RENDER_TARGET_OUTPUT permits direct backdrop reads.
            // Prefer DXGI_SCALING_NONE (1) to avoid stretching old frames during resize.
            var desc = ints(arena, width, height, 87, 0, 1, 0, 0x30, 2, 1, 4, 3, 0);
            Com created;
            try {
                created = create(CreateSwapChainForHwnd, factory.ptr(), device.ptr(),
                        MemorySegment.ofAddress(handle.nativeHandle()), desc, NULL, NULL);
            } catch (RuntimeException unavailable) {
                desc.set(JAVA_INT, 8 * 4, 0);
                created = create(CreateSwapChainForHwnd, factory.ptr(), device.ptr(),
                        MemorySegment.ofAddress(handle.nativeHandle()), desc, NULL, NULL);
            }
            chain = created;
        }
        try {
            buffer(width, height);
            device.live.add(this);
        } catch (RuntimeException | Error failure) {
            chain.close();
            throw failure;
        }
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
                // A null output validates the sRGB view without retaining it. Typed DXGI
                // buffers can reject it, so use one typeless attachment for all clip passes.
                var view = ints(arena, 91, 4, 0, 1, 0, 0);
                if (CreateShaderResourceView.result(device.ptr(), flip.ptr(), view, NULL) == 0x80070057) {
                    back = new D3D11Texture(device, desc, null);
                    output = flip;
                } else {
                    back = new D3D11Texture(device, desc, flip);
                }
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
            ResizeBuffers.check(chain.ptr(), 2, width, height, 87, 0);
            buffer(width, height);
        } catch (GpuDeviceLostException lost) {
            device.removed();
            throw lost;
        }
    }

    /// Borrows buffer zero until Present1.
    @Override public @Nullable GpuTexture acquireNextBackbuffer() {
        if (acquired) throw new IllegalStateException("Backbuffer already acquired");
        acquired = back != null;
        return back;
    }

    /// Reports submission time when hardware presentation telemetry is unavailable.
    @Override public PresentationFeedback present(long commitVersion) {
        if (!acquired) throw new IllegalStateException("No acquired backbuffer");
        acquired = false;
        try (var arena = Arena.ofConfined()) {
            if (output != null) CopyResource.run(device.context(), output.ptr(), Objects.requireNonNull(back).handle.ptr());
            Present1.check(chain.ptr(), interval, 0, arena.allocate(32, 8));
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
