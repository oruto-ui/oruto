package org.glavo.oruto.gpu.vulkan.internal;

import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKCall.*;
import static org.glavo.oruto.gpu.vulkan.internal.VKUtil.*;

/// Optimal color image or borrowed swapchain image with a single subresource.
@NotNullByDefault
final class VulkanTexture implements GPUTexture {
    /// Dispatch owner.
    final VulkanDevice d;
    /// Physical size and permitted operations.
    private final GPUTextureDescriptor desc;
    /// Native pixel encoding.
    final int format;
    /// Image object.
    long image;
    /// Attachment or sampling view.
    long view;
    /// Exclusive allocation, zero for borrowed images.
    long memory;
    /// Compatible with all passes of this format.
    private long framebuffer;
    /// Last ordered image layout.
    int layout;
    /// Whether this image includes VK_IMAGE_USAGE_TRANSFER_SRC_BIT for staging readback.
    private final boolean transferSrc;
    /// Whether this image participates in external DMA-BUF queue-family ownership transfers.
    private final boolean external;
    /// Prevents future recordings.
    boolean closed;

    /// Maps color targets to hardware-encoded sRGB, retaining linear encoding for atlas and storage images.
    private static int encoding(GPUTextureDescriptor desc) {
        boolean target = (desc.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) != 0;
        boolean storage = (desc.usageMask() & GPUTextureUsage.STORAGE.mask()) != 0;
        return switch (desc.format()) {
            // sRGB formats do not support VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT in Vulkan.
            case RGBA8_UNORM -> (target && !storage) ? 43 : 37;
            case BGRA8_UNORM -> (target && !storage) ? 50 : 44;
            case R8_UNORM -> 9;
            case RGBA16_FLOAT -> 97;
            case RGB10A2_UNORM -> 64; // VK_FORMAT_A2B10G10R10_UNORM_PACK32
            case DEPTH32_FLOAT -> 126; // VK_FORMAT_D32_SFLOAT
        };
    }

    /// Allocates an owned texture.
    VulkanTexture(VulkanDevice d, GPUTextureDescriptor desc) {
        this(d, desc, 0, encoding(desc));
    }

    /// Wraps a presentation image with a borrowed allocation.
    VulkanTexture(VulkanDevice d, long image, int width, int height, GPUTextureFormat format, boolean sampled) {
        this(d, new GPUTextureDescriptor(width, height, format,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask()
                        | (sampled ? GPUTextureUsage.SAMPLED.mask() : 0), "Backbuffer"),
                image, switch (format) {
                    case BGRA8_UNORM -> 50;
                    case RGBA16_FLOAT -> 97;
                    case RGB10A2_UNORM -> 64;
                    default -> 43;
                });
    }

    /// Creates views only for sampleable or renderable images.
    VulkanTexture(VulkanDevice d, GPUTextureDescriptor desc, long borrowed, int format) {
        this(d, desc, borrowed, format, false);
    }

    /// Export images use linear tiling and dedicated external memory.
    VulkanTexture(VulkanDevice d, GPUTextureDescriptor desc, long borrowed, int format, boolean export) {
        this(d, desc, borrowed, format, export, -1, 0);
    }

    /// Imports a single-plane DMA-BUF, transferring only a duplicated fd to the driver.
    VulkanTexture(VulkanDevice d, GPUTextureDescriptor desc, long borrowed, int format, boolean export,
                  int sourceFd, int pitch) {
        this.d = d;
        this.desc = desc;
        this.format = format;
        this.transferSrc = !export && format != 126;
        this.external = export;
        image = borrowed;
        int usage;
        if (format == 126) {
            usage = 32; // VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT
            if ((usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0) usage |= 4; // VK_IMAGE_USAGE_SAMPLED_BIT
        } else {
            usage = 3;
            if ((usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0) usage |= 4;
            if ((usageMask() & GPUTextureUsage.STORAGE.mask()) != 0) usage |= 8; // VK_IMAGE_USAGE_STORAGE_BIT
            if ((usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) != 0) usage |= 16;
        }
        try (var a = Arena.ofConfined()) {
            var out = a.allocate(JAVA_LONG);
            if (borrowed == 0) {
                var info = struct(a, 88, 14);
                i(info, 20, 1);
                i(info, 24, format);
                i(info, 28, width());
                i(info, 32, height());
                for (int n = 36; n <= 48; n += 4) i(info, n, 1);
                if (export) {
                    var external = struct(a, 24, 1000072001);
                    i(external, 16, 0x200);
                    ptr(info, 8, external);
                    i(info, 52, 1);
                    usage = 6;
                }
                i(info, 56, usage);
                d.check(d.vk.call(CREATE_IMAGE, d.handle, info, 0L, out));
                image = out.get(JAVA_LONG, 0);
                var req = a.allocate(24, 8);
                d.vk.call(IMAGE_REQUIREMENTS, d.handle, image, req);
                var alloc = struct(a, 32, 5);
                int types = req.get(JAVA_INT, 16);
                int duplicate = -1;
                var importInfo = MemorySegment.NULL;
                if (export) {
                    var dedicated = struct(a, 32, 1000127001);
                    put(dedicated, 16, image);
                    var external = struct(a, 24, sourceFd < 0 ? 1000072002 : 1000074000);
                    importInfo = external;
                    if (sourceFd >= 0) {
                        var properties = struct(a, 24, 1000074001);
                        d.check(d.vk.call(MEMORY_FD_PROPERTIES, d.handle, 0x200, sourceFd, properties));
                        types &= properties.get(JAVA_INT, 16);
                        var sub = a.allocate(12, 4);
                        i(sub, 0, 1);
                        var row = a.allocate(40, 8);
                        d.vk.call(GET_IMAGE_SUBRESOURCE_LAYOUT, d.handle, image, sub, row);
                        if (row.get(JAVA_LONG, 0) != 0 || row.get(JAVA_LONG, 16) != pitch)
                            throw new UnsupportedOperationException("Incompatible DMA-BUF plane layout");
                    }
                    i(external, 16, 0x200);
                    ptr(external, 8, dedicated);
                    ptr(alloc, 8, external);
                }
                put(alloc, 16, req.get(JAVA_LONG, 0));
                i(alloc, 24, d.memoryType(types, 1));
                if (sourceFd >= 0) {
                    duplicate = VulkanSharedRenderTarget.fdOperation("dup", sourceFd);
                    if (duplicate < 0) throw new IllegalStateException("Cannot duplicate DMA-BUF");
                }
                try {
                    if (duplicate >= 0) i(importInfo, 20, duplicate);
                    d.check(d.vk.call(ALLOCATE_MEMORY, d.handle, alloc, 0L, out));
                    duplicate = -1;
                } finally {
                    if (duplicate >= 0) VulkanSharedRenderTarget.closeFd(duplicate);
                }
                memory = out.get(JAVA_LONG, 0);
                d.check(d.vk.call(BIND_IMAGE, d.handle, image, memory, 0L));
            }
            if (usage != 3) {
                var info = struct(a, 80, 15);
                put(info, 24, image);
                i(info, 32, 1);
                i(info, 36, format);
                range(info, 56, format == 126 ? 2 : 1);
                d.check(d.vk.call(CREATE_VIEW, d.handle, info, 0L, out));
                view = out.get(JAVA_LONG, 0);
            }
        } catch (RuntimeException | Error failure) {
            destroy(borrowed == 0);
            throw failure;
        }
    }

    /// Physical width.
    @Override public int width() { return desc.width(); }

    /// Physical height.
    @Override public int height() { return desc.height(); }

    /// Logical format before attachment encoding.
    @Override public GPUTextureFormat format() { return desc.format(); }

    /// Requested usage flags.
    @Override public int usageMask() { return desc.usageMask(); }

    /// Lazily creates the single color attachment.
    long framebuffer(long pass) {
        if (framebuffer != 0) return framebuffer;
        try (var a = Arena.ofConfined()) {
            var info = struct(a, 64, 37);
            put(info, 24, pass);
            i(info, 32, 1);
            ptr(info, 40, a.allocateFrom(JAVA_LONG, view));
            i(info, 48, width());
            i(info, 52, height());
            i(info, 56, 1);
            var out = a.allocate(JAVA_LONG);
            d.check(d.vk.call(CREATE_FRAMEBUFFER, d.handle, info, 0L, out));
            return framebuffer = out.get(JAVA_LONG, 0);
        }
    }

    /// Single aspect (color=1, depth=2), mip and layer.
    private static void range(MemorySegment data, int offset, int aspect) {
        i(data, offset, aspect);
        i(data, offset + 8, 1);
        i(data, offset + 16, 1);
    }

    /// Color/depth attachment, shader read and transfer access scopes.
    private static int access(int layout) {
        return switch (layout) {
            case 1 -> 0x18000;
            case 2 -> 0x180;
            case 3 -> 0x600; // DEPTH_STENCIL_ATTACHMENT_READ | WRITE
            case 4 -> 0x220; // DEPTH_STENCIL_ATTACHMENT_READ | SHADER_READ
            case 5 -> 0x20;
            case 6 -> 0x800;
            case 7 -> 0x1000;
            default -> 0;
        };
    }

    /// Orders preceding writes, including between successive load passes.
    void transition(long cmd, int next) {
        if (layout == next && (next == 5 || next == 4 || (next == 1 && !external))) return;
        try (var a = Arena.ofConfined()) {
            var barrier = struct(a, 72, 45);
            i(barrier, 16, access(layout));
            i(barrier, 20, access(next));
            i(barrier, 24, layout);
            i(barrier, 28, next);
            // Queue-family ownership transfer to/from VK_QUEUE_FAMILY_EXTERNAL (-2) applies only to DMA-BUF images.
            int srcQueue = (external && next == 1) ? d.family : (external && layout == 1) ? -2 : -1;
            int dstQueue = (external && next == 1) ? -2 : (external && layout == 1) ? d.family : -1;
            i(barrier, 32, srcQueue);
            i(barrier, 36, dstQueue);
            put(barrier, 40, image);
            range(barrier, 48, format == 126 ? 2 : 1);
            d.vk.cmdPipelineBarrier(cmd, 0x10000, 0x10000, 0, 0, 0L, 0, 0L, 1, barrier);
            layout = next;
        }
    }

    /// Captures a sampleable backdrop without aliasing the attachment or other operands of the same draw.
    VulkanTexture snapshot(VulkanFrameSlot slot, @Nullable VulkanTexture avoid0,
                           @Nullable VulkanTexture avoid1, @Nullable VulkanTexture avoid2) {
        if (layout == 0) throw new IllegalStateException("Undefined image");
        var copy = slot.acquireSnapshot(width(), height(), format, avoid0, avoid1, avoid2);
        try (var a = Arena.ofConfined()) {
            int old = layout;
            transition(slot.cmd, 6);
            copy.layout = 0;
            copy.transition(slot.cmd, 7);
            var region = a.allocate(68, 4);
            for (int field : new int[]{0, 12, 28, 40, 64}) i(region, field, 1);
            i(region, 56, width());
            i(region, 60, height());
            d.vk.cmdCopyImage(slot.cmd, image, 6, copy.image, 7, 1, region);
            copy.transition(slot.cmd, 5);
            transition(slot.cmd, old);
            return copy;
        }
    }

    /// Describes tightly packed staging rows.
    private static MemorySegment region(Arena a, int x, int y, int w, int h) {
        var r = a.allocate(56, 8);
        i(r, 16, 1);
        i(r, 28, 1);
        i(r, 32, x);
        i(r, 36, y);
        i(r, 44, w);
        i(r, 48, h);
        i(r, 52, 1);
        return r;
    }

    /// Completes a queue-ordered subrectangle upload.
    @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment bytes, int stride) {
        d.texture(this);
        int row = GPUCommandValidation.validateTextureRegion(this, x, y, w, h, bytes, stride);
        if (memory == 0) throw new IllegalArgumentException("Borrowed image");
        if ((usageMask() & GPUTextureUsage.COPY_DST.mask()) == 0) {
            throw new IllegalArgumentException("Texture lacks COPY_DST usage");
        }
        d.requireTransferable(this);
        try (var a = Arena.ofConfined(); var staging = new MappedBuffer(d, (long) row * h, 1)) {
            for (long n = 0; n < h; n++) MemorySegment.copy(bytes, n * stride, staging.pixels, n * row, row);
            d.transfer(cmd -> {
                transition(cmd, 7);
                d.vk.cmdCopyBufferToImage(cmd, staging.handle, image, 7, 1, region(a, x, y, w, h));
                if ((usageMask() & GPUTextureUsage.SAMPLED.mask()) != 0) transition(cmd, 5);
            });
        }
    }

    /// Restores the preceding layout after staging a full image.
    void read(MemorySegment bytes, int stride) {
        d.texture(this);
        int row = GPUCommandValidation.validateTextureRegion(this, 0, 0, width(), height(), bytes, stride);
        if (memory == 0) throw new IllegalArgumentException("Presentation images require WSI synchronization");
        if (!transferSrc) throw new IllegalArgumentException("DMA-BUF image lacks TRANSFER_SRC usage");
        d.requireTransferable(this);
        if (layout == 0) throw new IllegalStateException("Undefined image");
        try (var a = Arena.ofConfined(); var staging = new MappedBuffer(d, (long) row * height(), 2)) {
            int old = layout;
            d.transfer(cmd -> {
                transition(cmd, 6);
                d.vk.cmdCopyImageToBuffer(cmd, image, 6, staging.handle, 1, region(a, 0, 0, width(), height()));
                transition(cmd, old);
            });
            for (long n = 0; n < height(); n++) MemorySegment.copy(staging.pixels, n * row, bytes, n * stride, row);
        }
    }

    /// Defers destruction until prior recordings are retired.
    @Override public void close() {
        if (closed) return;
        closed = true;
        d.releaseResource(this);
        d.dispose(() -> destroy(memory != 0));
    }

    /// Releases dependents first and never frees a presentation image.
    void destroy(boolean owned) {
        if (framebuffer != 0) d.vk.call(DESTROY_FRAMEBUFFER, d.handle, framebuffer, 0L);
        if (view != 0) d.vk.call(DESTROY_VIEW, d.handle, view, 0L);
        if (owned && image != 0) d.vk.call(DESTROY_IMAGE, d.handle, image, 0L);
        if (memory != 0) d.vk.call(FREE_MEMORY, d.handle, memory, 0L);
    }
}
