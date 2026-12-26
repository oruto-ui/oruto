package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Persistent atlas, offscreen attachment or borrowed canvas.
@NotNullByDefault
final class WebGpuTexture implements GpuTexture {
    /// Owner generation.
    final WebGpuDevice device;
    /// Zero denotes the borrowed canvas.
    final int id;
    /// Immutable extent and format.
    private final GpuTextureDescriptor descriptor;
    /// Previous tightly packed strip rows for exact incremental coverage uploads.
    private @Nullable MemorySegment coverage;
    /// Rejects use after destruction.
    private boolean closed;

    /// Browser canvas dimensions are carried in the presentation command.
    WebGpuTexture(WebGpuDevice device, int id, GpuTextureDescriptor descriptor) {
        this.device = device;
        this.id = id;
        this.descriptor = descriptor;
        if (Math.max(width(), height()) > device.capabilities().maxTextureDimension()) {
            device.markLost();
            device.transport.unsupported(device);
            throw new GpuDeviceLostException("Browser texture limit exceeded");
        }
        if (id != 0) device.commands.op(4).word(id).word(width()).word(height()).octet(format().ordinal()).word(usageMask());
    }

    /// Physical width.
    @Override public int width() { return descriptor.width(); }
    /// Physical height.
    @Override public int height() { return descriptor.height(); }
    /// Storage format.
    @Override public GpuTextureFormat format() { return descriptor.format(); }
    /// Allowed GPU operations.
    @Override public int usageMask() { return descriptor.usageMask(); }

    /// Checks ownership before encoding a reference.
    int handle(WebGpuDevice owner) {
        if (closed || device != owner) throw new IllegalArgumentException("Invalid texture");
        return id;
    }

    /// Strips row padding without allocating an intermediate array.
    @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment pixels, int stride) {
        device.check();
        if (closed || id == 0) throw new IllegalStateException("Texture not writable");
        Objects.checkFromIndexSize(x, w, width());
        Objects.checkFromIndexSize(y, h, height());
        int row = w * format().bytesPerPixel();
        if (w == 0 || h == 0) return;
        if (stride < row || pixels.byteSize() < (long) (h - 1) * stride + row) {
            throw new IllegalArgumentException("Invalid source rows");
        }
        if (device.transport.incrementalUploads() && format() == GpuTextureFormat.R8_UNORM
                && w == width() && y == 0 && stride == row
                && (usageMask() & GpuTextureUsage.RENDER_TARGET.mask()) == 0) {
            int size = row * h;
            int first = 0;
            if (coverage != null && coverage.byteSize() == size) {
                long mismatch = MemorySegment.mismatch(pixels, 0, size, coverage, 0, size);
                if (mismatch < 0) return;
                first = (int) mismatch / row;
                while (h > first + 1 && MemorySegment.mismatch(pixels, (h - 1) * row, h * row,
                        coverage, (h - 1) * row, h * row) < 0) h--;
            } else {
                coverage = MemorySegment.ofArray(new byte[size]);
            }
            y = first;
            h -= first;
            MemorySegment.copy(pixels, first * row, coverage, first * row, h * row);
            pixels = coverage.asSlice(first * row, h * row);
        } else {
            coverage = null;
        }
        int bytes = Math.multiplyExact(row, h);
        var packet = device.commands.op(5).word(id).word(x).word(y).word(w).word(h).word(bytes);
        if (stride == row) packet.bytes(pixels, 0, bytes);
        else for (int i = 0; i < h; i++) packet.bytes(pixels, (long) i * stride, row);
    }

    /// The canvas belongs to the browser.
    @Override public void close() {
        if (!closed && id != 0 && !device.isLost()) device.commands.op(6).word(id);
        coverage = null;
        closed = true;
    }
}
