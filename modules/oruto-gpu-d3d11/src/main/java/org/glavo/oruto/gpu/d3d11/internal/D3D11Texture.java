package org.glavo.oruto.gpu.d3d11.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static org.glavo.oruto.gpu.d3d11.internal.Call.*;
import static org.glavo.oruto.gpu.d3d11.internal.Com.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// Single-mip texture with explicit linear data or sRGB color attachment views.
@NotNullByDefault
final class D3D11Texture implements GPUTexture {
    /// Device owning this resource.
    final D3D11Device device;
    /// Allocation attributes.
    final GPUTextureDescriptor desc;
    /// Native texture.
    final Com handle;
    /// Attachment, depth-stencil, and sampled views.
    private @Nullable Com rtv, dsv, srv;
    /// Underlying resource format, also used for staging.
    private final int storage;

    /// Takes ownership of an optional DXGI backbuffer.
    D3D11Texture(D3D11Device device, GPUTextureDescriptor desc, @Nullable Com backbuffer) {
        this.device = device;
        this.desc = desc;
        if (desc.width() > 16384 || desc.height() > 16384) throw new IllegalArgumentException("Texture too large");
        boolean depth = desc.format() == GPUTextureFormat.DEPTH32_FLOAT;
        boolean target = !depth && has(GPUTextureUsage.RENDER_TARGET);
        boolean depthTarget = depth && has(GPUTextureUsage.DEPTH_ATTACHMENT);
        boolean sampled = has(GPUTextureUsage.SAMPLED);
        int view = switch (desc.format()) {
            case RGBA8_UNORM -> target ? 29 : 28;
            case BGRA8_UNORM -> target ? 91 : 87;
            case R8_UNORM -> 61;
            case RGBA16_FLOAT -> 10;
            case RGB10A2_UNORM -> 24;
            case DEPTH32_FLOAT -> 40;
        };
        if (depth) {
            storage = sampled ? 39 : 40; // R32_TYPELESS when both depth and SRV are needed, else D32_FLOAT.
        } else {
            storage = backbuffer != null ? D3D11SharedRenderTarget.format(desc.format())
                    : view == 29 ? 27 : view == 91 ? 90 : view;
        }
        int bindFlags = (target ? 32 : 0) | (depthTarget ? 64 : 0) | (sampled ? 8 : 0);
        try (var arena = Arena.ofConfined()) {
            handle = backbuffer != null ? backbuffer : allocate(arena, false, bindFlags);
            try {
                if (target) rtv = create(CreateRenderTargetView, device.ptr(), handle.ptr(),
                        ints(arena, view, 4, 0, 0, 0));
                if (depthTarget) dsv = create(CreateDepthStencilView, device.ptr(), handle.ptr(),
                        ints(arena, 40, 3, 0, 0, 0, 0));
                if (sampled) srv = create(CreateShaderResourceView, device.ptr(), handle.ptr(),
                        ints(arena, depth ? 41 : view, 4, 0, 1, 0, 0));
                device.live.add(this);
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }
    }

    /// Tests a declared usage bit.
    private boolean has(GPUTextureUsage usage) {
        return (desc.usageMask() & usage.mask()) != 0;
    }

    /// Creates storage compatible with CopyResource.
    private Com allocate(Arena arena, boolean staging, int flags) {
        var spec = ints(arena, width(), height(), 1, 1, storage, 1, 0, staging ? 3 : 0, flags, staging ? 0x20000 : 0, 0);
        return create(CreateTexture2D, device.ptr(), spec, NULL);
    }

    /// Borrowed render target view.
    MemorySegment attachment() {
        if (rtv == null) throw new IllegalStateException("Texture is not renderable");
        return rtv.ptr();
    }

    /// Borrowed depth-stencil view.
    MemorySegment depthAttachment() {
        if (dsv == null) throw new IllegalStateException("Texture is not a depth attachment");
        return dsv.ptr();
    }

    /// Borrowed sampled view.
    MemorySegment sampled() {
        if (srv == null) throw new IllegalStateException("Texture is not sampleable");
        return srv.ptr();
    }

    /// Physical width.
    @Override public int width() { return desc.width(); }
    /// Physical height.
    @Override public int height() { return desc.height(); }
    /// Logical texel format.
    @Override public GPUTextureFormat format() { return desc.format(); }
    /// Permitted binding flags.
    @Override public int usageMask() { return desc.usageMask(); }

    /// Validates a complete transfer before exposing native storage.
    private static long checkRows(MemorySegment data, int stride, int row, int height) {
        long size = (long) (height - 1) * stride + row;
        if (stride < row || data.byteSize() < size) throw new IllegalArgumentException("Invalid transfer stride or size");
        return size;
    }

    /// Updates a bounded subrectangle. Heap storage is staged for the system call.
    @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment pixels, int stride) {
        if (!has(GPUTextureUsage.COPY_DST) || x < 0 || y < 0 || w <= 0 || h <= 0
                || x > width() - w || y > height() - h) throw new IllegalArgumentException("Invalid upload");
        long length = checkRows(pixels, stride, w * format().bytesPerPixel(), h);
        {
            var box = device.scratch;
            box.set(JAVA_INT, 0, x);
            box.set(JAVA_INT, 4, y);
            box.set(JAVA_INT, 8, 0);
            box.set(JAVA_INT, 12, x + w);
            box.set(JAVA_INT, 16, y + h);
            box.set(JAVA_INT, 20, 1);
            var source = pixels;
            if (!pixels.isNative()) {
                source = device.stage(length);
                MemorySegment.copy(pixels, 0, source, 0, length);
            }
            UpdateSubresource.run(device.context(), handle.ptr(), 0, box, source, stride, 0);
        }
    }

    /// Reads driver-padded staging rows into caller storage.
    void read(MemorySegment destination, int stride) {
        int row = width() * format().bytesPerPixel();
        checkRows(destination, stride, row, height());
        try (var arena = Arena.ofConfined(); var staging = allocate(arena, true, 0)) {
            var mapping = arena.allocate(16, 8);
            CopyResource.run(device.context(), staging.ptr(), handle.ptr());
            Map.check(device.context(), staging.ptr(), 0, 1, 0, mapping);
            try {
                int pitch = mapping.get(JAVA_INT, 8);
                var data = mapped(mapping, (long) pitch * height());
                for (int y = 0; y < height(); y++) {
                    MemorySegment.copy(data, (long) pitch * y, destination, (long) stride * y, row);
                }
            } finally {
                Unmap.run(device.context(), staging.ptr(), 0);
            }
        }
    }

    /// Releases views before storage.
    @Override public void close() {
        if (srv != null) srv.close();
        if (dsv != null) dsv.close();
        if (rtv != null) rtv.close();
        handle.close();
        device.live.remove(this);
    }
}
