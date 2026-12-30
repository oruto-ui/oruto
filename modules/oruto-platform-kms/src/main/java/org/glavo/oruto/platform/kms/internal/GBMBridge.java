package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.kms.internal.KMSCall.*;
import static java.lang.foreign.ValueLayout.*;

/// Owns the GBM window and caches framebuffer registrations for locked buffers.
@NotNullByDefault
final class GBMBridge implements AutoCloseable {
    /// DRM file owning the registrations.
    private final int fd;
    /// Display borrowed by EGL.
    final MemorySegment device;
    /// Window borrowed by EGL.
    final MemorySegment surface;
    /// Framebuffers by GEM handle.
    private final Map<Integer, Integer> frames = new HashMap<>();

    /// Attempts hardware scanout without requiring GBM for CPU rendering.
    static @Nullable GBMBridge create(int fd, int width, int height) {
        if (!Library.GBM.available()) return null;
        var device = gbm_create_device.pointer(fd);
        if (device.address() == 0) return null;
        var surface = gbm_surface_create.pointer(device, width, height, 0x34325258, 1 | 4);
        if (surface.address() == 0) {
            gbm_device_destroy.run(device);
            return null;
        }
        return new GBMBridge(fd, device, surface);
    }

    /// Retains the successfully created pair.
    private GBMBridge(int fd, MemorySegment device, MemorySegment surface) {
        this.fd = fd;
        this.device = device;
        this.surface = surface;
    }

    /// Registers the BO only on its first presentation.
    int framebuffer(MemorySegment bo) {
        try (var local = Arena.ofConfined()) {
            int handle = gbm_bo_get_handle.handleValue(local, bo).get(JAVA_INT, 0);
            return frames.computeIfAbsent(handle, key -> KMSDumbBuffer.framebuffer(fd,
                    gbm_bo_get_width.result(bo), gbm_bo_get_height.result(bo), gbm_bo_get_stride.result(bo), key));
        }
    }

    /// Ends the registration lifetime before EGL can recycle the underlying BO handles.
    void retire() {
        for (int fb : frames.values()) drmModeRmFB.result(fd, fb);
        frames.clear();
    }

    /// Releases all registrations before destroying the native window.
    @Override public void close() {
        retire();
        gbm_surface_destroy.run(surface);
        gbm_device_destroy.run(device);
    }
}
