package org.glavo.oruto.platform.kms.internal;

import org.glavo.oruto.base.geometry.IntDamageRegion;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static org.glavo.oruto.platform.kms.internal.KMSLayouts.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// A mapped XRGB8888 scanout buffer or ARGB8888 cursor image.
@NotNullByDefault
final class KMSDumbBuffer implements AutoCloseable {
    /// Changes displayed by the other framebuffer since this one was current.
    IntDamageRegion pending = IntDamageRegion.EMPTY;
    /// Mapping lifetime, shared with the renderer.
    private final Arena arena = Arena.ofShared();
    /// Owning DRM descriptor.
    private final int fd;
    /// Kernel allocation handle.
    final int handle;
    /// Row pitch including driver padding.
    final int pitch;
    /// Writable native storage.
    final MemorySegment pixels;
    /// Scanout framebuffer, or zero for a cursor.
    final int fb;

    /// Creates and maps a linear buffer, unwinding partial allocations on failure.
    KMSDumbBuffer(int fd, int width, int height, boolean cursor) {
        this.fd = fd;
        var os = Objects.requireNonNull(KMSOperatingSystem.current());
        var create = arena.allocate(CREATE);
        create.set(JAVA_INT, 0, height);
        create.set(JAVA_INT, 4, width);
        create.set(JAVA_INT, 8, 32);
        if (ioctl.result(fd, os.ioctl(0xb2, CREATE), create) != 0) {
            arena.close();
            throw new IllegalStateException("Cannot allocate DRM dumb buffer");
        }
        handle = create.get(JAVA_INT, 16);
        pitch = create.get(JAVA_INT, 20);
        try {
            long size = create.get(JAVA_LONG, 24);
            if (pitch < width * 4 || size < (long) pitch * height) throw new IllegalStateException("Invalid DRM pitch");
            var map = arena.allocate(MAP);
            map.set(JAVA_INT, 0, handle);
            if (ioctl.result(fd, os.ioctl(0xb3, MAP), map) != 0) throw new IllegalStateException("Cannot map DRM buffer");
            var address = mmap.pointer(NULL, size, 3, 1, fd, map.get(JAVA_LONG, 8));
            if (address.address() == -1) throw new IllegalStateException("DRM mmap failed");
            pixels = address.reinterpret(size, arena, p -> munmap.result(p, size));
            fb = cursor ? 0 : framebuffer(fd, width, height, pitch, handle);
        } catch (RuntimeException | Error failure) {
            destroy();
            throw failure;
        }
    }

    /// Registers either a dumb or GBM allocation with the legacy KMS API.
    static int framebuffer(int fd, int width, int height, int pitch, int handle) {
        try (var local = Arena.ofConfined()) {
            var out = local.allocate(JAVA_INT);
            if (drmModeAddFB.result(fd, width, height, (byte) 24, (byte) 32, pitch, handle, out) != 0)
                throw new IllegalStateException("Cannot register DRM framebuffer");
            return out.get(JAVA_INT, 0);
        }
    }

    /// Unmaps before relinquishing the GEM handle.
    private void destroy() {
        arena.close();
        try (var local = Arena.ofConfined()) {
            ioctl.result(fd, Objects.requireNonNull(KMSOperatingSystem.current()).ioctl(0xb4, DESTROY),
                    local.allocateFrom(JAVA_INT, handle));
        }
    }

    /// Retires the scanout registration and mapped storage.
    @Override public void close() {
        if (fb != 0) drmModeRmFB.result(fd, fb);
        destroy();
    }
}
