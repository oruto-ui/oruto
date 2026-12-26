package org.glavo.oruto.gpu.vulkan.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.output.*;
import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VkUtil.*;

/// One linear, dedicated DMA-BUF allocation with external queue-family handoff.
@NotNullByDefault
final class VulkanSharedRenderTarget implements SharedRenderTarget {
    /// Queue owner.
    private final VulkanDevice d;
    /// Private render image and linear receiver image.
    private final VulkanTexture render, shared;
    /// Borrowed fd and actual row pitch.
    private final SharedTextureDescriptor descriptor;
    /// Owned file descriptor.
    private int fd = -1;

    /// Checks external image properties for this exact tiling, usage, and required feature bit.
    static boolean supports(VulkanDevice d, int code, int featureBit) {
        try (var a = Arena.ofConfined()) {
            var input = struct(a, 40, 1000059004);
            var external = struct(a, 24, 1000071000);
            ptr(input, 8, external);
            i(external, 16, 0x200);
            i(input, 16, code);
            i(input, 20, 1);
            i(input, 24, 1);
            i(input, 28, 6);
            var result = struct(a, 48, 1000059003);
            var props = struct(a, 32, 1000071001);
            ptr(result, 8, props);
            return d.vk.call(IMAGE_FORMAT_PROPERTIES, d.physical, input, result) == 0
                    && (props.get(JAVA_INT, 16) & featureBit) != 0;
        }
    }

    /// Exports only layouts representable by the single-plane descriptor.
    VulkanSharedRenderTarget(VulkanDevice device, GpuTextureDescriptor desc) {
        d = device;
        int code = switch (desc.format()) {
            case BGRA8_UNORM -> 44;
            case RGBA8_UNORM -> 37;
            case RGBA16_FLOAT -> 97;
            default -> throw new UnsupportedOperationException(desc.format().name());
        };
        if (!supports(d, code, 2)) throw new UnsupportedOperationException("Unsupported DMA-BUF format");
        int drm = code == 44 ? 0x34325241 : code == 37 ? 0x34324241 : 0x48344241;
        render = (VulkanTexture) d.createTexture(desc);
        try (var a = Arena.ofConfined()) {
            shared = new VulkanTexture(d, desc, 0, code, true);
            try {
                var sub = a.allocate(12, 4);
                i(sub, 0, 1);
                var layout = a.allocate(40, 8);
                d.vk.call(GET_IMAGE_SUBRESOURCE_LAYOUT, d.handle, shared.image, sub, layout);
                if (layout.get(JAVA_LONG, 0) != 0) throw new UnsupportedOperationException("Nonzero plane offset");
                int stride = Math.toIntExact(layout.get(JAVA_LONG, 16));
                var info = struct(a, 32, 1000074002);
                put(info, 16, shared.memory);
                i(info, 24, 0x200);
                var out = a.allocate(JAVA_INT);
                d.check(d.vk.call(GET_MEMORY_FD, d.handle, info, out));
                fd = out.get(JAVA_INT, 0);
                descriptor = new SharedTextureDescriptor(d.handleKind(), fd, desc.width(), desc.height(), desc.format(), drm, stride);
                d.live.add(this);
            } catch (Throwable failure) {
                if (fd >= 0) closeFd(fd);
                shared.close();
                throw failure;
            }
        } catch (Throwable failure) {
            render.close();
            throw failure;
        }
    }
    /// Renderable image.
    @Override public GpuTexture texture() { return render; }
    /// Borrowed DMA-BUF.
    @Override public SharedTextureDescriptor descriptor() { return descriptor; }
    /// Submit a synchronous copy with a release to external readers.
    @Override public void flushForExport() {
        if (fd < 0 || render.layout == 0 || render.closed) throw new IllegalStateException("Undefined export image");
        d.requireTransferable(render);
        try (var a = Arena.ofConfined()) {
            var region = a.allocate(68, 4);
            for (int field : new int[]{0, 12, 28, 40, 64}) i(region, field, 1);
            i(region, 56, render.width());
            i(region, 60, render.height());
            int old = render.layout;
            d.transfer(cmd -> {
                render.transition(cmd, 6);
                shared.transition(cmd, 7);
                d.vk.cmdCopyImage(cmd, render.image, 6, shared.image, 7, 1, region);
                shared.transition(cmd, 1);
                render.transition(cmd, old);
            });
        }
    }
    /// POSIX symbols are resolved only on an exporting device.
    @SuppressWarnings("restricted")
    static int fdOperation(String operation, int fd) {
        try {
            return (int) OPERATIONS.computeIfAbsent(operation, VulkanSharedRenderTarget::link).invokeExact(fd);
        } catch (Throwable error) {
            throw new IllegalStateException("DMA-BUF descriptor operation failed", error);
        }
    }
    /// Retires both images and their external reference.
    @Override public void close() {
        if (fd < 0) return;
        try {
            closeFd(fd);
        } finally {
            fd = -1;
            shared.close();
            render.close();
            d.releaseResource(this);
        }
    }

    /// Closes a locally owned descriptor.
    static void closeFd(int fd) { fdOperation("close", fd); }

    /// Lazily loaded POSIX descriptor operations.
    private static final java.util.Map<String, java.lang.invoke.MethodHandle> OPERATIONS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /// Resolves one descriptor operation.
    @SuppressWarnings("restricted")
    private static java.lang.invoke.MethodHandle link(String operation) {
        var linker = Linker.nativeLinker();
        return linker.downcallHandle(linker.defaultLookup().find(operation).orElseThrow(), POSIX_CLOSE.signature);
    }
}
