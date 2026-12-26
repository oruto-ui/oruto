package org.glavo.oruto.platform.web;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer command stream. Only loss and completion cross the presentation boundary.
@NotNullByDefault
final class WebGpuDevice implements GpuDevice {
    /// Independent queue namespace.
    private static final AtomicLong NEXT = new AtomicLong(1L << 50);
    /// Ordered transport shared with the platform thread.
    final WebGpuSession session;
    /// Canvas format negotiated for this generation.
    final GpuTextureFormat format;
    /// Device limits.
    private final GpuCapabilities caps;
    /// Retirement key.
    private final QueueKey queue = new QueueKey(NEXT.incrementAndGet(), 0);
    /// Reusable packet builder.
    final Commands commands = new Commands();
    /// Last allocated resource ID. Zero denotes the canvas or an unbound sample.
    private int serial;
    /// Last submission sequence.
    private long fence;
    /// Last fence acknowledged by every consumer.
    volatile long completed;
    /// Sticky disconnection or explicit shutdown.
    volatile boolean lost;
    /// One command encoder per frame.
    private @Nullable WebGpuCommandEncoder recording;
    /// Outstanding canvas lease.
    private @Nullable WebGpuSwapchain acquired;
    /// A canvas submission awaits the matching present command.
    private boolean submitted;

    /// Starts a clean generation at the surface's fence watermark.
    WebGpuDevice(WebGpuSession session, int limit, GpuTextureFormat format, long initial) {
        this(session, limit, format, initial, GpuBackendKind.WEBGPU, "Browser WebGPU");
    }

    /// Starts a clean generation reporting the negotiated remote API backend kind and label.
    WebGpuDevice(WebGpuSession session, int limit, GpuTextureFormat format, long initial,
                 GpuBackendKind backendKind, String adapterName) {
        this.session = session;
        this.format = format;
        caps = new GpuCapabilities(backendKind, limit, false, true, adapterName, true);
        fence = completed = initial;
    }

    /// Detects disconnects before mutating the command stream.
    void check() {
        if (lost) throw new GpuDeviceLostException("Browser GPU generation retired");
    }

    /// Stable queue identity.
    @Override public long deviceGeneration() { return queue.deviceGeneration(); }
    /// One ordered remote queue.
    @Override public QueueKey primaryQueue() { return queue; }
    /// Negotiated limits.
    @Override public GpuCapabilities capabilities() { return caps; }
    /// Non-blocking client completion.
    @Override public long completedFence() { return completed; }
    /// Permanent generation status.
    @Override public boolean isLost() { return lost; }

    /// Allocates a remote buffer without initial data.
    @Override public GpuBuffer createBuffer(GpuBufferDescriptor descriptor) {
        check();
        return new WebGpuBuffer(this, ++serial, descriptor);
    }

    /// Allocates a persistent browser texture.
    @Override public GpuTexture createTexture(GpuTextureDescriptor descriptor) {
        check();
        return new WebGpuTexture(this, ++serial, descriptor);
    }

    /// Restricts the canvas to this device's negotiated surface.
    @Override public GpuSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
        check();
        if (surface != session.surface) throw new IllegalArgumentException("Foreign surface");
        return new WebGpuSwapchain(this, width, height);
    }

    /// Reserves the canvas unless two submissions remain in flight.
    boolean acquire(WebGpuSwapchain chain) {
        if (acquired != null) throw new IllegalStateException("Backbuffer already acquired");
        if (!session.acquire(this)) return false;
        acquired = chain;
        return true;
    }

    /// Starts an ordered sequence of passes after any resource updates.
    @Override public GpuCommandEncoder beginFrame() {
        check();
        if (recording != null || submitted) throw new IllegalStateException("Unfinished frame");
        recording = new WebGpuCommandEncoder(this);
        return recording;
    }

    /// Offscreen batches flush immediately. Canvas batches include their final presentation command.
    @Override public long submit(GpuCommandEncoder encoder) {
        check();
        if (recording == null || recording != encoder || recording.inPass) {
            throw new IllegalStateException("Invalid encoder submission");
        }
        recording.ended = true;
        recording = null;
        fence++;
        if (acquired == null) flush();
        else submitted = true;
        return fence;
    }

    /// Cancelling an unfinished pass invalidates the partial stream.
    void cancel(WebGpuCommandEncoder encoder) {
        if (recording == encoder) close();
    }

    /// Queues the completed canvas image for display.
    PresentationFeedback present(WebGpuSwapchain chain, long version) {
        check();
        if (acquired != chain || !submitted) throw new IllegalStateException("No submitted frame");
        commands.op(11).wide(version).word(chain.width()).word(chain.height());
        flush();
        submitted = false;
        acquired = null;
        return new PresentationFeedback(session.surface.surfaceGeneration(), version, System.nanoTime(), 0, 0);
    }

    /// Publishes an immutable copy and retains the writer's capacity.
    private void flush() {
        commands.send(this, fence);
    }

    /// Invalidates browser resources even when a frame was abandoned.
    @Override public void close() {
        session.release(this);
        commands.release();
        recording = null;
        acquired = null;
    }

    /// Big-endian control fields with opaque, tightly packed upload payloads.
    @NotNullByDefault
    static final class Commands extends ByteArrayOutputStream {
        /// Number of complete commands following the reserved header.
        private int operations;

        /// Leaves space for the opcode, surface, fence and count.
        Commands() {
            super(16384);
            count = 21;
        }

        /// Appends a command discriminator.
        Commands op(int opcode) {
            operations++;
            return octet(opcode);
        }

        /// Appends an enum ordinal or opcode.
        Commands octet(int value) {
            write(value);
            return this;
        }

        /// Appends a signed or unsigned word.
        Commands word(int value) {
            write(value >>> 24);
            write(value >>> 16);
            write(value >>> 8);
            write(value);
            return this;
        }

        /// Appends a version.
        Commands wide(long value) { return word((int) (value >>> 32)).word((int) value); }

        /// Preserves signed zero and all exponent bits.
        Commands scalar(float value) { return word(Float.floatToRawIntBits(value)); }

        /// Appends opaque bytes from heap or native storage.
        void bytes(MemorySegment data, long offset, int length) {
            int end = Math.addExact(count, length);
            if (end > buf.length) buf = java.util.Arrays.copyOf(buf, Math.max(end, buf.length * 2));
            MemorySegment.copy(data, offset, MemorySegment.ofArray(buf), count, length);
            count = end;
        }

        /// Seals one GPU_BATCH packet.
        void send(WebGpuDevice device, long fence) {
            ByteBuffer.wrap(buf).put((byte) 2).putLong(device.session.surface.id).putLong(fence).putInt(operations);
            device.session.send(device, fence, toByteArray());
            count = 21;
            operations = 0;
        }

        /// Returns staging memory after retirement.
        void release() {
            count = 0;
            buf = new byte[0];
        }
    }
}
