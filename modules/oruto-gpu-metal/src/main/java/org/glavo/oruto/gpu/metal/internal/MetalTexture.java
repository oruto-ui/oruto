package org.glavo.oruto.gpu.metal.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.gpu.metal.internal.MetalObjc.*;

/// Single-level texture. A drawable owns its image, all other images have a +1 retain.
@NotNullByDefault
@SuppressWarnings("try")
final class MetalTexture implements GpuTexture {
    /// Device owning this image.
    final MetalDevice device;
    /// Allocation attributes.
    private final GpuTextureDescriptor descriptor;
    /// Native texture identity.
    final MemorySegment handle;
    /// Whether this image belongs to a drawable.
    private final boolean borrowed;
    /// Prevents use after release.
    boolean closed;

    /// Creates CPU-accessible storage and tracks the handle.
    MetalTexture(MetalDevice device, GpuTextureDescriptor descriptor) {
        this(device, descriptor, MemorySegment.NULL, false);
    }

    /// Wraps an existing texture, either owned (`borrowed == false`) or owned by a drawable (`borrowed == true`).
    MetalTexture(MetalDevice device, GpuTextureDescriptor descriptor, MemorySegment image, boolean borrowed) {
        this.device = device;
        this.descriptor = descriptor;
        this.borrowed = borrowed;
        if (width() > 16384 || height() > 16384) throw new IllegalArgumentException("Texture too large");
        if (image.address() != 0) {
            handle = image;
            if (!borrowed) device.live.add(this);
        } else {
            try (var pool = pool()) {
                var spec = ptr(cls("MTLTextureDescriptor"), "new");
                try {
                    send(spec, "setTextureType:", 2L);
                    send(spec, "setWidth:", (long) width());
                    send(spec, "setHeight:", (long) height());
                    send(spec, "setPixelFormat:", (long) pixelFormat());
                    boolean depth = format() == GpuTextureFormat.DEPTH32_FLOAT;
                    send(spec, "setStorageMode:", depth ? 2L : (device.unified ? 0L : 1L));
                    long usage = (has(GpuTextureUsage.RENDER_TARGET) || has(GpuTextureUsage.DEPTH_ATTACHMENT)) ? 4L : 0L;
                    if (has(GpuTextureUsage.SAMPLED)) usage |= 1;
                    send(spec, "setUsage:", usage);
                    handle = ptr(device.device, "newTextureWithDescriptor:", spec);
                    if (handle.address() == 0) throw new IllegalStateException("Cannot allocate " + descriptor.label());
                } finally {
                    release(spec);
                }
            }
            device.live.add(this);
        }
    }

    /// Native format shared by image, attachment and render pipeline.
    int pixelFormat() { return MetalFormats.pixelFormat(format(), usageMask()); }
    /// Physical width.
    @Override public int width() { return descriptor.width(); }
    /// Physical height.
    @Override public int height() { return descriptor.height(); }
    /// Logical storage format.
    @Override public GpuTextureFormat format() { return descriptor.format(); }
    /// Declared access permissions.
    @Override public int usageMask() { return descriptor.usageMask(); }
    /// Whether a specific binding is allowed.
    boolean has(GpuTextureUsage usage) { return (usageMask() & usage.mask()) != 0; }

    /// Validates both native geometry and the last accessible byte of the caller's rows.
    private int check(int x, int y, int w, int h, MemorySegment bytes, int stride) {
        device.texture(this);
        long row = (long) w * format().bytesPerPixel();
        if (x < 0 || y < 0 || w <= 0 || h <= 0 || x > width() - w || y > height() - h
                || stride < row || bytes.byteSize() < (h - 1L) * stride + row) {
            throw new IllegalArgumentException("Invalid texture region or stride");
        }
        return (int) row;
    }

    /// Packs arbitrary heap or native rows before copying into Metal storage.
    @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment pixels, int stride) {
        if (!has(GpuTextureUsage.COPY_DST)) throw new IllegalArgumentException("Texture is not writable");
        int row = check(x, y, w, h, pixels, stride);
        try (var arena = Arena.ofConfined(); var pool = pool()) {
            var staging = arena.allocate((long) row * h, 8);
            for (long n = 0; n < h; n++) MemorySegment.copy(pixels, n * stride, staging, n * row, row);
            device.drain();
            send(handle, "replaceRegion:mipmapLevel:withBytes:bytesPerRow:",
                    words(MetalStructs.region(arena, x, y, w, h)), 0L, staging, (long) row);
        }
    }

    /// Copies the full level into a matching texture on the caller's blit encoder.
    void copyTo(MemorySegment blit, Arena arena, MetalTexture result) {
        copyTo(blit, arena, result.handle);
    }

    /// Copies into a compatible IOSurface or private image.
    void copyTo(MemorySegment blit, Arena arena, MemorySegment destination) {
        var origin = words(MetalStructs.origin(arena));
        var size = words(MetalStructs.size(arena, width(), height()));
        send(blit, "copyFromTexture:sourceSlice:sourceLevel:sourceOrigin:sourceSize:"
                + "toTexture:destinationSlice:destinationLevel:destinationOrigin:",
                handle, 0L, 0L, origin, size, destination, 0L, 0L, origin);
    }

    /// Drawable storage can be private even on unified-memory devices.
    void read(MemorySegment destination, int stride) {
        int row = check(0, 0, width(), height(), destination, stride);
        try (var arena = Arena.ofConfined(); var pool = pool();
             var snapshot = borrowed ? new MetalTexture(device, descriptor) : null) {
            device.drain();
            var readable = snapshot == null ? handle : snapshot.handle;
            if (borrowed || !device.unified) {
                var command = ptr(device.queue, "commandBuffer");
                var blit = ptr(command, "blitCommandEncoder");
                if (blit.address() == 0) throw device.markLost("Metal synchronization failed");
                if (snapshot != null) copyTo(blit, arena, snapshot);
                if (!device.unified) send(blit, "synchronizeResource:", readable);
                send(blit, "endEncoding");
                send(command, "commit");
                send(command, "waitUntilCompleted");
                if (number(command, "status") != 4) throw device.markLost("Metal readback failed");
            }
            var staging = arena.allocate((long) row * height(), 8);
            send(readable, "getBytes:bytesPerRow:fromRegion:mipmapLevel:", staging, (long) row,
                    words(MetalStructs.region(arena, 0, 0, width(), height())), 0L);
            for (long n = 0; n < height(); n++) MemorySegment.copy(staging, n * row, destination, n * stride, row);
        }
    }

    /// Encoded commands retain their resources independently.
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (!borrowed) {
            device.live.remove(this);
            release(handle);
        }
    }
}
