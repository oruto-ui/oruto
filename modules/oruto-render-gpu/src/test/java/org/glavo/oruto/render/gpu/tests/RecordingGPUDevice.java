package org.glavo.oruto.render.gpu.tests;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// In-memory HAL with a reusable encoder and explicit completion control.
@NotNullByDefault
final class RecordingGPUDevice implements GPUDevice {
    /// Primary queue identity.
    private final QueueKey queue = new QueueKey(1, 0);
    /// Adapter limits.
    private final GPUCapabilities caps;

    /// Creates a recording device with the default 8192-texel dimension limit.
    RecordingGPUDevice() {
        this(8192);
    }

    /// Creates a recording device with an explicit maximum texture dimension.
    RecordingGPUDevice(int maxTextureDimension) {
        this.caps = new GPUCapabilities(GPUBackendKind.MOCK, maxTextureDimension, false, true, "Recording", false);
    }
    /// Reusable encoder.
    final Encoder encoder = new Encoder();
    /// Counts live private allocations.
    int textures, buffers;
    /// Number of pixels transferred to standalone external textures.
    int externalPixels;
    /// Peak size of an isolated target.
    int maxWidth, maxHeight;
    /// Queue cursors.
    long submitted, completed;
    /// Automatic progress and fault injection.
    boolean autoComplete = true, failSubmit, lost;
    /// Last uploaded instance bytes.
    MemorySegment instances = MemorySegment.NULL;
    /// Last coverage and ramp uploads.
    MemorySegment coverage = MemorySegment.NULL, ramps = MemorySegment.NULL;

    /// Returns one float lane of a recorded instance.
    float lane(int instance, int slot) {
        return instances.get(ValueLayout.JAVA_FLOAT_UNALIGNED, instance * 64L + slot * 4L);
    }

    /// Caller-owned destination excluded from private allocation counts.
    Texture target(int w, int h) {
        return new Texture(new GPUTextureDescriptor(w, h, GPUTextureFormat.RGBA8_UNORM,
                GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.SAMPLED.mask(), "External"), false);
    }

    /// Adapter generation.
    @Override public long deviceGeneration() { return queue.deviceGeneration(); }
    /// Stable queue.
    @Override public QueueKey primaryQueue() { return queue; }
    /// Stable limits.
    @Override public GPUCapabilities capabilities() { return caps; }
    /// Allocates a fresh staging buffer.
    @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
        buffers++;
        return new Buffer(descriptor);
    }
    /// Tracks private storage.
    @Override public Texture createTexture(GPUTextureDescriptor descriptor) {
        textures++;
        if ((descriptor.usageMask() & GPUTextureUsage.RENDER_TARGET.mask()) != 0) {
            maxWidth = Math.max(maxWidth, descriptor.width());
            maxHeight = Math.max(maxHeight, descriptor.height());
        }
        return new Texture(descriptor, true);
    }
    /// Returns a single retained backbuffer.
    @Override public GPUSwapchain createSwapchain(Surface surface, int w, int h, FramePacingConfig pacing) {
        return new Swapchain(target(w, h));
    }
    /// Starts recording.
    @Override public GPUCommandEncoder beginFrame() {
        encoder.count = encoder.passes = 0;
        return encoder;
    }
    /// Signals immediately unless a test deliberately stalls the queue.
    @Override public long submit(GPUCommandEncoder commands) {
        if (failSubmit) {
            lost = true;
            throw new GPUDeviceLostException("Simulated loss");
        }
        submitted++;
        if (autoComplete) completed = submitted;
        return submitted;
    }
    /// Current completion cursor.
    @Override public long completedFence() { return completed; }
    /// Simulated device status.
    @Override public boolean isLost() { return lost; }
    /// Detects leaked driver objects.
    @Override public void close() {
        if (textures != 0 || buffers != 0) throw new AssertionError("Leaked GPU storage");
    }

    /// Recorded draw state.
    @NotNullByDefault
    static final class Encoder implements GPUCommandEncoder {
        /// Reusable command columns.
        final @Nullable GPUPipelineKind[] kinds = new GPUPipelineKind[1024];
        /// State captured per call.
        final @Nullable GPUBlendState[] blends = new GPUBlendState[1024];
        /// Sampled textures.
        final @Nullable GPUTexture[] images = new GPUTexture[1024], masks = new GPUTexture[1024];
        /// Draw spans.
        final int[] first = new int[1024], sizes = new int[1024];
        /// Current pass extent and counters.
        int width, height, count, passes;
        /// Last scissor.
        int x, y, w, h;
        /// Checks the attachment.
        @Override public void beginRenderPass(GPUTexture target, GPULoadOp load, GPUViewport viewport) {
            width = target.width();
            height = target.height();
            passes++;
        }
        /// Rejects out-of-attachment scissors.
        @Override public void setScissor(int x, int y, int w, int h) {
            if (x < 0 || y < 0 || x + w > width || y + h > height) throw new AssertionError("Invalid scissor");
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }
        /// Captures a contiguous instance span.
        @Override public void drawInstanced(GPUPipelineKind kind, GPUBlendState mode, GPUBuffer buffer,
                int offset, int n, int stride, @Nullable GPUTexture image, GPUFilterMode f0,
                @Nullable GPUTexture mask, GPUFilterMode f1, float u0, float u1, float u2, float u3) {
            if (stride != 64 || offset % 64 != 0 || offset + n * stride > buffer.byteSize() || n <= 0) {
                throw new AssertionError("Invalid draw span");
            }
            kinds[count] = kind;
            blends[count] = mode;
            images[count] = image;
            masks[count] = mask;
            first[count] = offset / 64;
            sizes[count++] = n;
        }
        /// Ends the pass.
        @Override public void endRenderPass() {}
        /// Returns the encoder to the device.
        @Override public void close() {}
    }

    /// CPU copy of uploaded texture data.
    @NotNullByDefault
    final class Texture implements GPUTexture {
        /// Allocation request.
        final GPUTextureDescriptor desc;
        /// Allocated on first upload.
        MemorySegment bytes = MemorySegment.NULL;
        /// Ownership and retirement.
        boolean tracked, closed;
        /// Records the descriptor.
        Texture(GPUTextureDescriptor desc, boolean tracked) {
            this.desc = desc;
            this.tracked = tracked;
        }
        /// Pixel width.
        @Override public int width() { return desc.width(); }
        /// Pixel height.
        @Override public int height() { return desc.height(); }
        /// Storage format.
        @Override public GPUTextureFormat format() { return desc.format(); }
        /// Permitted uses.
        @Override public int usageMask() { return desc.usageMask(); }
        /// Copies rows without making segment slices.
        @Override public void uploadRegion(int x, int y, int w, int h, MemorySegment src, int stride) {
            if (closed) throw new AssertionError("Upload after retirement");
            if (desc.label().equals("External surface")) externalPixels += w * h;
            int bpp = format().bytesPerPixel();
            if (bytes == MemorySegment.NULL) bytes = MemorySegment.ofArray(new byte[width() * height() * bpp]);
            for (int i = 0; i < h; i++) {
                MemorySegment.copy(src, (long) i * stride, bytes, ((long) (y + i) * width() + x) * bpp, w * bpp);
            }
            if (desc.label().equals("Strip coverage")) coverage = bytes;
            if (desc.label().equals("Gradient LUT")) ramps = bytes;
        }
        /// Detects duplicate cleanup.
        @Override public void close() {
            if (closed) throw new AssertionError("Double texture release");
            closed = true;
            if (tracked) textures--;
        }
    }

    /// Upload storage.
    @NotNullByDefault
    final class Buffer implements GPUBuffer {
        /// Buffer description.
        final GPUBufferDescriptor desc;
        /// Storage.
        final MemorySegment data;
        /// Lifetime.
        boolean closed;
        /// Allocates enough storage for every upload.
        Buffer(GPUBufferDescriptor desc) {
            this.desc = desc;
            data = MemorySegment.ofArray(new byte[Math.toIntExact(desc.byteSize())]);
        }
        /// Length.
        @Override public long byteSize() { return desc.byteSize(); }
        /// Valid bindings.
        @Override public int usageMask() { return desc.usageMask(); }
        /// Records bytes for assertions.
        @Override public void upload(MemorySegment src, long from, long to, long length) {
            if (closed) throw new AssertionError("Upload after retirement");
            MemorySegment.copy(src, from, data, to, length);
            instances = data;
        }
        /// Detects duplicate cleanup.
        @Override public void close() {
            if (closed) throw new AssertionError("Double buffer release");
            closed = true;
            buffers--;
        }
    }

    /// Fixed-size test swapchain.
    @NotNullByDefault
    record Swapchain(GPUTexture target) implements GPUSwapchain {
        /// Pixel width.
        @Override public int width() { return target.width(); }
        /// Pixel height.
        @Override public int height() { return target.height(); }
        /// Storage format.
        @Override public GPUTextureFormat format() { return target.format(); }
        /// Fixed extent.
        @Override public void resize(int w, int h) { throw new UnsupportedOperationException(); }
        /// Reuses one surface.
        @Override public GPUTexture acquireNextBackbuffer() { return target; }
        /// Echoes the commit.
        @Override public PresentationFeedback present(long commit) {
            return new PresentationFeedback(1, commit, 1, 1, 0);
        }
        /// Closes the borrowed fixture.
        @Override public void close() { target.close(); }
    }
}
