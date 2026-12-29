package org.glavo.oruto.gpu.d3d11.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.Com.*;

/// Copies the typeless render image into a shareable typed texture without conversion.
@NotNullByDefault
final class D3D11SharedRenderTarget implements SharedRenderTarget {
    /// Immediate context owner.
    private final D3D11Device device;
    /// Private sRGB render target.
    private final D3D11Texture render;
    /// Owner of the borrowed DXGI handle.
    private final Com shared;
    /// Reusable completion query for the copy protected by the sender mutex.
    private final Com completion;
    /// Stable receiver metadata.
    private final SharedTextureDescriptor descriptor;
    /// Lifetime guard.
    private boolean closed;

    /// Typed export format.
    static int format(GpuTextureFormat format) {
        return switch (format) {
            case BGRA8_UNORM -> 87;
            case RGBA8_UNORM -> 28;
            case RGBA16_FLOAT -> 10;
            case RGB10A2_UNORM -> 24;
            default -> throw new UnsupportedOperationException(format.name());
        };
    }

    /// Queries IDXGIResource while retaining the texture for the entire sharing lifetime.
    D3D11SharedRenderTarget(D3D11Device device, GpuTextureDescriptor desc) {
        this.device = device;
        int w = desc.width(), h = desc.height(), code = format(desc.format());
        render = (D3D11Texture) device.createTexture(desc);
        try (var arena = Arena.ofConfined()) {
            shared = create(CreateTexture2D, device.ptr(), ints(arena, w, h, 1, 1, code, 1, 0, 0, 0x28, 0, 2), MemorySegment.NULL);
            try (var resource = create(QueryInterface, shared.ptr(), ints(arena, 0x035f3ab4, 0x4e50482e, 0x7f8a1fb4, 0x0b96d88b))) {
                var handle = arena.allocate(ValueLayout.ADDRESS);
                GetSharedHandle.check(resource.ptr(), handle);
                descriptor = new SharedTextureDescriptor(device.handleKind(), handle.get(ValueLayout.ADDRESS, 0).address(),
                        w, h, desc.format(), code, 0);
                completion = create(CreateQuery, device.ptr(), ints(arena, 0, 0));
                device.live.add(this);
            } catch (Throwable failure) {
                shared.close();
                throw failure;
            }
        } catch (Throwable failure) {
            render.close();
            throw failure;
        }
    }

    /// Private image.
    @Override public GpuTexture texture() { return render; }
    /// Borrowed legacy handle.
    @Override public SharedTextureDescriptor descriptor() { return descriptor; }
    /// Submit the bit-exact copy to the immediate context.
    @Override public void flushForExport() {
        if (closed || device.isLost()) throw new IllegalStateException("Shared target unavailable");
        CopyResource.run(device.context(), shared.ptr(), render.handle.ptr());
        End.run(device.context(), completion.ptr());
        Flush.run(device.context());
        // Flush submits work. A receiver on another immediate context can race the copy.
        long start = System.nanoTime();
        while (GetData.check(device.context(), completion.ptr(), MemorySegment.NULL, 0, 1) != 0) {
            if (System.nanoTime() - start > 5_000_000_000L) throw new IllegalStateException("Shared copy timed out");
            if (System.nanoTime() - start < 100_000) Thread.onSpinWait();
            else java.util.concurrent.locks.LockSupport.parkNanos(50_000);
        }
    }
    /// The DXGI handle expires with the shared resource.
    @Override public void close() {
        if (closed) return;
        closed = true;
        completion.close();
        shared.close();
        render.close();
        device.live.remove(this);
    }
}
