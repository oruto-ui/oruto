package org.glavo.oruto.webview.system.internal;

import org.glavo.oruto.spi.external.ExternalPixelFrame;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.output.SharedTextureDescriptor;
import org.glavo.oruto.spi.output.SharedTextureHandleKind;
import org.glavo.oruto.win32.abi.Win32COM;
import org.glavo.oruto.win32.abi.Win32COM.D3D11Slots;
import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.webview.system.internal.WebView2Engine.*;

/// Size-specific WebView2 export pool. A texture remains immutable through the last GPU fence.
@NotNullByDefault
@SuppressWarnings("restricted")
final class WebView2Textures implements AutoCloseable {
    /// Bound video memory even if a presenter stalls with multiple frames in flight.
    private static final int LIMIT = 4;
    /// Typed DXGI_FORMAT_B8G8R8A8_UNORM matching Windows Graphics Capture.
    private static final int BGRA = 87;
    /// IDXGIResource exposes a borrowed legacy handle with the lifetime of the texture.
    private static final MemorySegment RESOURCE = WebView2COM.guid("035f3ab4-482e-4e50-b41f-8a7f8bd8960b");
    /// Independent COM references for leases that outlive capture shutdown or resize.
    private final MemorySegment device, context;
    /// Physical extent of every texture in this pool.
    private final int width, height;
    /// Free targets whose prior consumers have retired.
    private final ArrayDeque<Target> idle = new ArrayDeque<>();
    /// Targets held by the mailbox or readers.
    private int outstanding;
    /// Whether cross-device transfer is available.
    private boolean sharing;
    /// Retired pools accept only lease returns and outstanding reads.
    private boolean closed;
    /// Readback allocation used only on the software path.
    private MemorySegment staging = NULL;

    /// Serializes immediate-context calls across the capture and rendering threads.
    WebView2Textures(MemorySegment device, MemorySegment context, int width, int height) {
        this.device = device;
        this.context = context;
        this.width = width;
        this.height = height;
        var protection = query(context, "9b7e4e00-342c-4106-a19f-4f2704f689f0");
        if (protection.address() != 0) {
            try {
                com("ipi", protection, D3D11Slots.MULTITHREAD_SET_PROTECTED, 1);
                sharing = com("ip", protection, D3D11Slots.MULTITHREAD_GET_PROTECTED) != 0;
            } finally { release(protection); }
        }
        com("ip", device, Win32COM.SLOT_ADD_REF);
        com("ip", context, Win32COM.SLOT_ADD_REF);
    }

    /// Allocates either a shared shader resource or a CPU-readable staging image.
    private MemorySegment texture(Arena arena, boolean shared) {
        var desc = arena.allocateFrom(JAVA_INT, width, height, 1, 1, BGRA, 1, 0,
                shared ? 0 : 3, shared ? 0x28 : 0, shared ? 0 : 0x20000, shared ? 2 : 0);
        var out = arena.allocate(ADDRESS);
        check(com("ipppp", device, D3D11Slots.DEVICE_CREATE_TEXTURE_2D, desc, NULL, out));
        return out.get(ADDRESS, 0);
    }

    /// Owns a shareable image and an event query for its most recent producer copy.
    @NotNullByDefault
    private final class Target implements AutoCloseable {
        /// Shared image and completion query.
        private final MemorySegment image, completion;
        /// Stable descriptor across reuse.
        private final SharedTextureDescriptor descriptor;
        /// Set after the first successful cross-device wait for this publication.
        private boolean ready;

        /// Obtains a legacy DXGI handle without transferring ownership to the receiver.
        Target() {
            try (var arena = Arena.ofConfined()) {
                image = texture(arena, true);
                try {
                    var resource = query(image, RESOURCE);
                    var out = arena.allocate(ADDRESS);
                    try { check(com("ipp", resource, D3D11Slots.DXGI_RESOURCE_GET_SHARED_HANDLE, out)); }
                    finally { release(resource); }
                    long handle = out.get(ADDRESS, 0).address();
                    if (handle == 0) throw new IllegalStateException("Missing WebView2 shared handle");
                    descriptor = new SharedTextureDescriptor(SharedTextureHandleKind.DXGI_SHARED_HANDLE,
                            handle, width, height, GPUTextureFormat.BGRA8_UNORM, BGRA, 0);
                    check(com("ippp", device, D3D11Slots.DEVICE_CREATE_QUERY, arena.allocateFrom(JAVA_INT, 0, 0), out));
                    completion = out.get(ADDRESS, 0);
                } catch (RuntimeException | Error failure) {
                    release(image);
                    throw failure;
                }
            }
        }

        /// Enqueues one GPU copy before Windows reclaims the capture frame.
        void copy(MemorySegment source) {
            ready = false;
            com("vppp", context, D3D11Slots.CONTEXT_COPY_RESOURCE, image, source);
            com("vpp", context, D3D11Slots.CONTEXT_END, completion);
            com("vp", context, D3D11Slots.CONTEXT_FLUSH);
        }

        /// Waits only on demand. Flush alone cannot prevent a second device reading a partial copy.
        synchronized SharedTextureDescriptor descriptor() {
            if (!ready) {
                long start = System.nanoTime();
                for (;;) {
                    int status = com("ipppii", context, D3D11Slots.CONTEXT_GET_DATA, completion, NULL, 0, 1);
                    check(status);
                    if (status == 0) break;
                    if (System.nanoTime() - start > 5_000_000_000L)
                        throw new IllegalStateException("WebView2 shared copy timed out");
                    LockSupport.parkNanos(50_000);
                }
                ready = true;
            }
            return descriptor;
        }

        /// Releases the borrowed handle by dropping the underlying resource.
        @Override public void close() {
            release(completion);
            release(image);
        }
    }

    /// Prefers a reusable target. An unsupported adapter or a full pool uses software for this frame.
    private synchronized @Nullable Target acquire() {
        if (!sharing || outstanding == LIMIT) return null;
        @Nullable var target = idle.pollFirst();
        if (target == null) {
            try { target = new Target(); }
            catch (IllegalStateException unavailable) {
                sharing = false;
                return null;
            }
        }
        outstanding++;
        return target;
    }

    /// Returns a texture only after all consumers have finished with it.
    private synchronized void recycle(Target target) {
        outstanding--;
        if (closed) {
            target.close();
            if (outstanding == 0) dispose();
        } else idle.addLast(target);
    }

    /// Transfers a GPU lease or copies pixels when sharing is unavailable.
    void publish(ExternalSurfaceChannel channel, MemorySegment source) {
        @Nullable var target = acquire();
        if (target == null) {
            var frame = readback(source, 0);
            channel.submitPixels(width, height, frame.strideBytes(), frame.format(), true, frame.pixels(), List.of());
            return;
        }
        try { target.copy(source); }
        catch (RuntimeException | Error failure) {
            recycle(target);
            throw failure;
        }
        channel.submitSharedTexture(target::descriptor, true, () -> recycle(target),
                revision -> readback(target.image, revision));
    }

    /// Maps only for software consumers. Copying on the producer context orders the read after the write.
    private synchronized ExternalPixelFrame readback(MemorySegment source, long revision) {
        try (var arena = Arena.ofConfined()) {
            if (staging.address() == 0) staging = texture(arena, false);
            var mapped = arena.allocate(16, 8);
            com("vppp", context, D3D11Slots.CONTEXT_COPY_RESOURCE, staging, source);
            check(com("ippiiip", context, D3D11Slots.CONTEXT_MAP, staging, 0, 1, 0, mapped));
            try {
                int pitch = mapped.get(JAVA_INT, 8);
                var rows = mapped.get(ADDRESS, 0).reinterpret((long) pitch * height);
                int stride = width * 4;
                var pixels = Arena.ofAuto().allocate((long) stride * height, 8);
                if (pitch == stride) pixels.copyFrom(rows);
                else for (long row = 0; row < height; row++)
                    MemorySegment.copy(rows, row * pitch, pixels, row * stride, stride);
                return new ExternalPixelFrame(revision, width, height, stride,
                        GPUTextureFormat.BGRA8_UNORM, true, pixels, List.of());
            } finally { com("vppi", context, D3D11Slots.CONTEXT_UNMAP, staging, 0); }
        }
    }

    /// Releases device references once no reader can request a software snapshot.
    private void dispose() {
        release(staging);
        release(context);
        release(device);
    }

    /// Immediately drops unused targets. Outstanding descriptors remain valid until returned.
    @Override public synchronized void close() {
        if (closed) return;
        closed = true;
        while (!idle.isEmpty()) idle.removeFirst().close();
        if (outstanding == 0) dispose();
    }
}
