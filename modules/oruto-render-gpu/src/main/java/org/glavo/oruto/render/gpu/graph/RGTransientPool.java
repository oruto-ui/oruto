package org.glavo.oruto.render.gpu.graph;

import java.util.ArrayList;
import java.util.Objects;
import org.glavo.oruto.spi.gpu.GPUBuffer;
import org.glavo.oruto.spi.gpu.GPUBufferDescriptor;
import org.glavo.oruto.spi.gpu.GPUDevice;
import org.glavo.oruto.spi.gpu.GPUTexture;
import org.glavo.oruto.spi.gpu.GPUTextureDescriptor;
import org.glavo.oruto.spi.gpu.GPUTextureFormat;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pools physical GPU textures and buffers for intra-frame transient aliasing and direct offscreen leases.
/// Unused allocations are swept after {@code idleGraceFrames} frames and immediately released on {@link #hibernate()}.
@NotNullByDefault
public final class RGTransientPool implements AutoCloseable {
    /// Default number of unused frames before a pooled resource is reclaimed.
    public static final long DEFAULT_IDLE_GRACE_FRAMES = 16;

    /// Pooled physical texture entry.
    @NotNullByDefault
    private static final class TextureEntry {
        /// Physical GPU texture allocation.
        final GPUTexture texture;
        /// Texture width in pixels.
        final int width;
        /// Texture height in pixels.
        final int height;
        /// Texture pixel format.
        final GPUTextureFormat format;
        /// Supported usage flags bitmask.
        final int usageMask;
        /// Estimated byte footprint of this texture.
        final long byteSize;
        /// True while held by a direct lease from {@link #acquireDirect}.
        boolean busy;
        /// True when used by a direct lease in the current frame.
        boolean usedDirectThisFrame;
        /// True when assigned to at least one live transient handle in the current graph compilation.
        boolean usedInCurrentGraph;
        /// Last live pass index assigned to this texture in the current graph compilation, or {@code -1}.
        int lastAliasedPass = -1;
        /// Frame index in which this entry was most recently used.
        long lastFrame;

        /// Wraps a newly allocated texture.
        TextureEntry(GPUTexture texture, int width, int height, GPUTextureFormat format,
                     int usageMask, long frame) {
            this.texture = texture;
            this.width = width;
            this.height = height;
            this.format = format;
            this.usageMask = usageMask;
            this.byteSize = (long) width * height * format.bytesPerPixel();
            this.lastFrame = frame;
        }
    }

    /// Pooled physical buffer entry.
    @NotNullByDefault
    private static final class BufferEntry {
        /// Physical GPU buffer allocation.
        final GPUBuffer buffer;
        /// Buffer size in bytes.
        final long byteSize;
        /// Supported usage flags bitmask.
        final int usageMask;
        /// Whether host writes are permitted.
        final boolean hostWritable;
        /// True when assigned to at least one live transient handle in the current graph compilation.
        boolean usedInCurrentGraph;
        /// Last live pass index assigned to this buffer in the current graph compilation, or {@code -1}.
        int lastAliasedPass = -1;
        /// Frame index in which this entry was most recently used.
        long lastFrame;

        /// Wraps a newly allocated buffer.
        BufferEntry(GPUBuffer buffer, long byteSize, int usageMask, boolean hostWritable, long frame) {
            this.buffer = buffer;
            this.byteSize = byteSize;
            this.usageMask = usageMask;
            this.hostWritable = hostWritable;
            this.lastFrame = frame;
        }
    }

    /// Owning GPU device.
    private final GPUDevice device;
    /// Optional deferred reclamation tracker behind queue fences.
    private final @Nullable ResourceLifecycleTracker tracker;
    /// Idle grace period in frames before sweeping unused allocations.
    private final long idleGraceFrames;
    /// Live pooled texture allocations.
    private final ArrayList<TextureEntry> textureEntries = new ArrayList<>();
    /// Live pooled buffer allocations.
    private final ArrayList<BufferEntry> bufferEntries = new ArrayList<>();
    /// Monotonic frame index advanced by {@link #endFrame} and {@link #hibernate}.
    private long frame;
    /// Highest submitted queue fence observed.
    private long fence;
    /// Total direct texture lease requests made in the current frame.
    private int directTextureRequests;
    /// Sum of estimated byte sizes for direct texture leases made in the current frame.
    private long directRequestedBytes;

    /// Creates a transient pool with immediate reclamation on sweep/hibernate and default idle grace period.
    public RGTransientPool(GPUDevice device) {
        this(device, null, DEFAULT_IDLE_GRACE_FRAMES);
    }

    /// Creates a transient pool with optional fence-tracked reclamation and default idle grace period.
    public RGTransientPool(GPUDevice device, @Nullable ResourceLifecycleTracker tracker) {
        this(device, tracker, DEFAULT_IDLE_GRACE_FRAMES);
    }

    /// Creates a transient pool with explicit reclamation tracker and idle grace period.
    public RGTransientPool(GPUDevice device, @Nullable ResourceLifecycleTracker tracker, long idleGraceFrames) {
        this.device = Objects.requireNonNull(device, "device");
        this.tracker = tracker;
        if (idleGraceFrames < 1) {
            throw new IllegalArgumentException("idleGraceFrames must be >= 1: " + idleGraceFrames);
        }
        this.idleGraceFrames = idleGraceFrames;
    }

    /// Owning GPU device.
    public GPUDevice device() {
        return device;
    }

    /// Number of live physical textures currently retained in this pool.
    public int liveTextureCount() {
        return textureEntries.size();
    }

    /// Number of live physical buffers currently retained in this pool.
    public int liveBufferCount() {
        return bufferEntries.size();
    }

    /// Estimated total GPU memory in bytes retained across all live pooled textures and buffers.
    public long allocatedBytes() {
        long total = 0L;
        for (int i = 0; i < textureEntries.size(); i++) {
            total += textureEntries.get(i).byteSize;
        }
        for (int i = 0; i < bufferEntries.size(); i++) {
            total += bufferEntries.get(i).byteSize;
        }
        return total;
    }

    /// Total direct texture leases requested in the current frame before {@link #endFrame}.
    public int directTextureRequestsThisFrame() {
        return directTextureRequests;
    }

    /// Number of distinct physical textures used by direct leases in the current frame.
    public int directPhysicalTexturesThisFrame() {
        int count = 0;
        for (int i = 0; i < textureEntries.size(); i++) {
            if (textureEntries.get(i).usedDirectThisFrame) {
                count++;
            }
        }
        return count;
    }

    /// Estimated VRAM bytes saved in the current frame through direct texture lease reuse.
    public long directVramSavedBytesThisFrame() {
        long physicalBytes = 0L;
        for (int i = 0; i < textureEntries.size(); i++) {
            TextureEntry entry = textureEntries.get(i);
            if (entry.usedDirectThisFrame) {
                physicalBytes += entry.byteSize;
            }
        }
        return Math.max(0L, directRequestedBytes - physicalBytes);
    }

    /// Leases a physical texture directly (for example from {@code OffscreenLayerPool}) until
    /// {@link #releaseDirect} or {@link #endFrame}.
    public GPUTexture acquireDirect(int width, int height, GPUTextureFormat format, int usageMask, String label) {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(label, "label");
        directTextureRequests++;
        directRequestedBytes += (long) width * height * format.bytesPerPixel();
        for (int i = 0; i < textureEntries.size(); i++) {
            TextureEntry entry = textureEntries.get(i);
            if (!entry.busy && !entry.usedInCurrentGraph
                    && entry.width == width && entry.height == height
                    && entry.format == format && (entry.usageMask & usageMask) == usageMask) {
                entry.busy = true;
                entry.usedDirectThisFrame = true;
                entry.lastFrame = frame;
                return entry.texture;
            }
        }
        GPUTexture texture = device.createTexture(new GPUTextureDescriptor(width, height, format, usageMask, label));
        TextureEntry entry = new TextureEntry(texture, width, height, format, usageMask, frame);
        entry.busy = true;
        entry.usedDirectThisFrame = true;
        textureEntries.add(entry);
        return texture;
    }

    /// Returns a directly leased texture for immediate reuse later in the same frame.
    public void releaseDirect(GPUTexture texture) {
        for (int i = 0; i < textureEntries.size(); i++) {
            TextureEntry entry = textureEntries.get(i);
            if (entry.texture == texture) {
                entry.busy = false;
                return;
            }
        }
    }

    /// Resets per-graph aliasing state prior to assigning transient resources for a single frame graph.
    void beginGraphCompilation() {
        for (int i = 0; i < textureEntries.size(); i++) {
            TextureEntry entry = textureEntries.get(i);
            entry.usedInCurrentGraph = false;
            entry.lastAliasedPass = -1;
        }
        for (int i = 0; i < bufferEntries.size(); i++) {
            BufferEntry entry = bufferEntries.get(i);
            entry.usedInCurrentGraph = false;
            entry.lastAliasedPass = -1;
        }
    }

    /// Acquires a physical texture compatible with the given descriptor and non-overlapping with
    /// {@code [firstPass, lastPass]} against previous assignments in the current graph compilation.
    GPUTexture acquireAliasedTexture(int width, int height, GPUTextureFormat format, int usageMask,
                                     String label, int firstPass, int lastPass) {
        for (int i = 0; i < textureEntries.size(); i++) {
            TextureEntry entry = textureEntries.get(i);
            if (!entry.busy
                    && entry.width == width
                    && entry.height == height
                    && entry.format == format
                    && (entry.usageMask & usageMask) == usageMask
                    && entry.lastAliasedPass < firstPass) {
                entry.usedInCurrentGraph = true;
                entry.lastAliasedPass = lastPass;
                entry.lastFrame = frame;
                return entry.texture;
            }
        }
        GPUTexture texture = device.createTexture(new GPUTextureDescriptor(width, height, format, usageMask, label));
        TextureEntry entry = new TextureEntry(texture, width, height, format, usageMask, frame);
        entry.usedInCurrentGraph = true;
        entry.lastAliasedPass = lastPass;
        textureEntries.add(entry);
        return texture;
    }

    /// Acquires a physical buffer compatible with the given descriptor and non-overlapping with
    /// {@code [firstPass, lastPass]} against previous assignments in the current graph compilation.
    GPUBuffer acquireAliasedBuffer(long byteSize, int usageMask, boolean hostWritable,
                                   String label, int firstPass, int lastPass) {
        for (int i = 0; i < bufferEntries.size(); i++) {
            BufferEntry entry = bufferEntries.get(i);
            if (entry.byteSize == byteSize
                    && entry.hostWritable == hostWritable
                    && (entry.usageMask & usageMask) == usageMask
                    && entry.lastAliasedPass < firstPass) {
                entry.usedInCurrentGraph = true;
                entry.lastAliasedPass = lastPass;
                entry.lastFrame = frame;
                return entry.buffer;
            }
        }
        GPUBuffer buffer = device.createBuffer(new GPUBufferDescriptor(byteSize, usageMask, hostWritable, label));
        BufferEntry entry = new BufferEntry(buffer, byteSize, usageMask, hostWritable, frame);
        entry.usedInCurrentGraph = true;
        entry.lastAliasedPass = lastPass;
        bufferEntries.add(entry);
        return buffer;
    }

    /// Counts distinct physical textures assigned during the current graph compilation.
    int graphPhysicalTextureCount() {
        int count = 0;
        for (int i = 0; i < textureEntries.size(); i++) {
            if (textureEntries.get(i).usedInCurrentGraph) {
                count++;
            }
        }
        return count;
    }

    /// Sums byte sizes of distinct physical textures assigned during the current graph compilation.
    long graphPhysicalTextureBytes() {
        long bytes = 0L;
        for (int i = 0; i < textureEntries.size(); i++) {
            TextureEntry entry = textureEntries.get(i);
            if (entry.usedInCurrentGraph) {
                bytes += entry.byteSize;
            }
        }
        return bytes;
    }

    /// Ends frame reservations and sweeps pooled resources unused for at least {@code idleGraceFrames}.
    public void endFrame(long submittedFence) {
        fence = Math.max(fence, submittedFence);
        for (int i = textureEntries.size() - 1; i >= 0; i--) {
            TextureEntry entry = textureEntries.get(i);
            entry.busy = false;
            entry.usedDirectThisFrame = false;
            entry.usedInCurrentGraph = false;
            entry.lastAliasedPass = -1;
            if (frame - entry.lastFrame >= idleGraceFrames) {
                textureEntries.remove(i);
                retireTexture(entry.texture);
            }
        }
        for (int i = bufferEntries.size() - 1; i >= 0; i--) {
            BufferEntry entry = bufferEntries.get(i);
            entry.usedInCurrentGraph = false;
            entry.lastAliasedPass = -1;
            if (frame - entry.lastFrame >= idleGraceFrames) {
                bufferEntries.remove(i);
                retireBuffer(entry.buffer);
            }
        }
        directTextureRequests = 0;
        directRequestedBytes = 0L;
        frame++;
    }

    /// Immediately releases all pooled physical textures and buffers so retained pool VRAM drops to {@code 0 B}.
    /// When a {@link ResourceLifecycleTracker} is configured, GPU destruction is deferred behind the queue fence.
    public void hibernate() {
        for (int i = textureEntries.size() - 1; i >= 0; i--) {
            retireTexture(textureEntries.get(i).texture);
        }
        textureEntries.clear();
        for (int i = bufferEntries.size() - 1; i >= 0; i--) {
            retireBuffer(bufferEntries.get(i).buffer);
        }
        bufferEntries.clear();
        directTextureRequests = 0;
        directRequestedBytes = 0L;
        frame++;
    }

    /// Releases all pooled resources and collects immediately reclaimable entries when tracked.
    @Override
    public void close() {
        hibernate();
        if (tracker != null) {
            tracker.collectReclaimable();
        }
    }

    /// Retires a texture immediately or via the configured lifecycle tracker.
    private void retireTexture(GPUTexture texture) {
        if (tracker != null) {
            tracker.retireOwned(device.primaryQueue(), fence, texture::close);
        } else {
            texture.close();
        }
    }

    /// Retires a buffer immediately or via the configured lifecycle tracker.
    private void retireBuffer(GPUBuffer buffer) {
        if (tracker != null) {
            tracker.retireOwned(device.primaryQueue(), fence, buffer::close);
        } else {
            buffer.close();
        }
    }
}
