package org.glavo.oruto.platform.xdg.internal.wayland;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.xdg.internal.*;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.*;
import java.util.*;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;

/// One mmap-backed XRGB8888 slot. The compositor retains its own file reference.
@SuppressWarnings("restricted")
@NotNullByDefault
final class WaylandShmBuffer implements AutoCloseable {
    /// Display owner.
    private final WaylandHost host;
    /// Native buffer handle.
    private final MemorySegment buffer;
    /// Shared file mapping.
    private final MemorySegment mapping;
    /// Physical dimensions.
    final int width, height;
    /// True until the compositor releases the slot.
    boolean busy;
    /// Changes since this particular mapping was last attached.
    IntDamageRegion pending;

    /// Creates a one-buffer pool and releases the pool after buffer construction.
    WaylandShmBuffer(WaylandHost host, int width, int height, Runnable released) {
        this.host = host;
        this.width = width;
        this.height = height;
        pending = IntDamageRegion.of(new IntRect(0, 0, width, height));
        int bytes = Math.multiplyExact(Math.multiplyExact(width, height), 4);
        int fd = open(host.libc);
        try {
            if (host.libc.i("ftruncate", fd, (long) bytes) != 0) throw new IllegalStateException("Cannot size shm");
            var address = host.libc.p("mmap", NULL, (long) bytes, 3, 1, fd, 0L);
            if (address.address() == -1) throw new IllegalStateException("Cannot map shm");
            mapping = address.reinterpret(bytes);
            try {
                var pool = host.create(host.global("wl_shm"), 0, "wl_shm_pool", fd, bytes);
                try {
                    buffer = host.create(pool, 0, "wl_buffer", 0, width, height, width * 4, 1);
                } finally {
                    host.destroy(pool, 1);
                }
                host.listen(buffer, (op, args) -> {
                    busy = false;
                    released.run();
                });
            } catch (Throwable error) {
                host.libc.i("munmap", mapping, mapping.byteSize());
                throw error;
            }
        } finally {
            host.libc.i("close", fd);
        }
    }

    /// Falls back to a private, immediately unlinked POSIX shared object.
    private static int open(XdgCall libc) {
        try (var scratch = Arena.ofConfined()) {
            if (libc.find("memfd_create") != null) {
                int fd = libc.i("memfd_create", scratch.allocateFrom("oruto"), 1);
                if (fd >= 0) return fd;
            }
            var name = scratch.allocateFrom("/oruto-" + UUID.randomUUID());
            int fd = libc.i("shm_open", name, XdgCall.shmFlags(System.getProperty("os.name")), 0600);
            if (fd < 0) throw new IllegalStateException("Cannot allocate shm");
            if (libc.i("shm_unlink", name) != 0) {
                libc.i("close", fd);
                throw new IllegalStateException("Cannot unlink shared memory");
            }
            return fd;
        }
    }

    /// Refreshes only the pixels missing from this free slot.
    long attach(MemorySegment surface, MemorySegment pixels) {
        long bytes = XdgSurface.copyPixels(pixels, mapping, width, pending);
        host.request(surface, 1, buffer, 0, 0);
        busy = true;
        pending = IntDamageRegion.EMPTY;
        return bytes;
    }

    /// Releases the client's memory independently of compositor ownership.
    @Override public void close() {
        host.destroy(buffer, 0);
        host.libc.i("munmap", mapping, mapping.byteSize());
    }
}
