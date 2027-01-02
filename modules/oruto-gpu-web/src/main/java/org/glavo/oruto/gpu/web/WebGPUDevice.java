package org.glavo.oruto.gpu.web;

import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.QueueKey;
import org.glavo.oruto.spi.surface.*;
import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer command stream. Only loss and completion cross the presentation boundary.
///
/// ## Programmable GPU Wire Opcodes (`18..33`, big-endian)
/// - `18`: `createSampler(id, minFilter, magFilter, mipFilter, addrU, addrV, addrW, compareOpOrMinus1, maxAnisotropy)`
/// - `19`: `closeSampler(id)`
/// - `20`: `createBindGroupLayout(id, entryCount, [binding, stageMask, bindingType, utf8 name]...)`
/// - `21`: `closeBindGroupLayout(id)`
/// - `22`: `createBindGroup(id, layoutId, entryCount, [binding, kind(0=buf,1=tex,2=sampler), ...]...)`
/// - `23`: `closeBindGroup(id)`
/// - `24`: `createRenderPipeline(id, utf8 cacheKey, utf8 vsEntry, bytes vsPayload, hasFs, [utf8 fsEntry, bytes fsPayload], vertexLayouts..., bindGroupLayoutIds..., topology, cullMode, depthState..., colorFormats..., depthFormatOrMinus1, blendState)`
/// - `25`: `closeRenderPipeline(id)`
/// - `26`: `beginProgrammableRenderPass(colorCount, [texId, loadAction, storeOp, r, g, b, a]..., hasDepth, [depthTexId, loadAction, storeOp, clearDepth], vpX, vpY, vpW, vpH)`
/// - `27`: `setPipeline(pipelineId)`
/// - `28`: `setBindGroup(groupIndex, bindGroupId, dynamicOffsetCount, dynamicOffsets...)`
/// - `29`: `setVertexBuffer(slot, bufferId, long offsetBytes)`
/// - `30`: `setIndexBuffer(bufferId, long offsetBytes)`
/// - `31`: `draw(vertexCount, instanceCount, firstVertex, firstInstance)`
/// - `32`: `drawIndexed(indexCount, instanceCount, firstIndex, baseVertex, firstInstance)`
/// - `33`: `endProgrammableRenderPass()`
///
/// ## Compute GPU Wire Opcodes (`34..41`, big-endian)
/// - `34`: `createComputePipeline(id, utf8 cacheKey, utf8 entryPoint, bytes wgslPayload, layoutCount, bindGroupLayoutIds...)`
/// - `35`: `closeComputePipeline(id)`
/// - `36`: `beginComputePass(utf8 label)`
/// - `37`: `setComputePipeline(pipelineId)`
/// - `38`: `setComputeBindGroup(groupIndex, bindGroupId, dynamicOffsetCount, dynamicOffsets...)`
/// - `39`: `dispatchWorkgroups(x, y, z)`
/// - `40`: `endComputePass()`
/// - `41`: `memoryBarrier(byte scopeOrdinal)`
@NotNullByDefault
public final class WebGPUDevice implements GPUDevice, GPUProgrammableDevice {
    /// Ordered transport shared with the platform thread.
    final WebGPUTransport transport;
    /// Canvas format negotiated for this generation.
    final GPUTextureFormat format;
    /// Device limits.
    private final GPUCapabilities caps;
    /// Retirement key.
    private final QueueKey queue = new QueueKey(QueueKey.nextGeneration(), 0);
    /// Reusable packet builder.
    final Commands commands = new Commands();
    /// Last allocated resource ID. Zero denotes the canvas or an unbound sample.
    private int serial;
    /// Last submission sequence.
    private long fence;
    /// Last fence acknowledged by every consumer.
    private volatile long completed;
    /// Highest fence published to the transport.
    private volatile long sent;
    /// Sticky disconnection or explicit shutdown.
    private volatile boolean lost;
    /// Ensures the transport releases this generation once, even after asynchronous loss.
    private boolean closed;
    /// One command encoder per frame.
    private @Nullable WebGPUCommandEncoder recording;
    /// Outstanding canvas lease.
    private @Nullable WebGPUSwapchain acquired;
    /// A canvas submission awaits the matching present command.
    private boolean submitted;

    /// Starts a clean generation reporting the negotiated remote API backend kind and label.
    public WebGPUDevice(WebGPUTransport transport, int limit, GPUTextureFormat format, long initial,
                        GPUBackendKind backendKind, String adapterName) {
        this.transport = Objects.requireNonNull(transport);
        this.format = Objects.requireNonNull(format);
        caps = new GPUCapabilities(
                backendKind,
                limit,
                false,
                true,
                adapterName,
                true,
                true,
                backendKind == GPUBackendKind.WEBGPU,
                backendKind == GPUBackendKind.WEBGPU,
                256,
                4,
                4
        );
        fence = sent = completed = initial;
    }

    /// Acknowledges all sent work up to this fence. Stale, future and retired acknowledgements are ignored.
    public synchronized void complete(long fence) {
        if (!lost && fence > completed && fence <= sent) completed = fence;
    }

    /// Permanently invalidates this generation. Its owner must still close it.
    public synchronized void markLost() { lost = true; }

    /// Detects disconnects before mutating the command stream.
    void check() {
        if (lost) throw new GPUDeviceLostException("Browser GPU generation retired");
    }

    /// Stable queue identity.
    @Override public long deviceGeneration() { return queue.deviceGeneration(); }
    /// One ordered remote queue.
    @Override public QueueKey primaryQueue() { return queue; }
    /// Negotiated limits.
    @Override public GPUCapabilities capabilities() { return caps; }
    /// Non-blocking client completion.
    @Override public long completedFence() { return completed; }
    /// Permanent generation status.
    @Override public boolean isLost() { return lost; }

    /// Exposes the programmable graphics pipeline capability.
    @Override public <C> @Nullable C queryCapability(Class<C> type) {
        return type == GPUProgrammableDevice.class ? type.cast(this) : null;
    }

    /// Allocates a remote buffer without initial data.
    @Override public GPUBuffer createBuffer(GPUBufferDescriptor descriptor) {
        check();
        return new WebGPUBuffer(this, ++serial, descriptor);
    }

    /// Allocates a persistent browser texture.
    @Override public GPUTexture createTexture(GPUTextureDescriptor descriptor) {
        check();
        return new WebGPUTexture(this, ++serial, descriptor);
    }

    /// Allocates a remote browser texture sampler state object.
    @Override public GPUSampler createSampler(GPUSamplerDescriptor descriptor) {
        check();
        Objects.requireNonNull(descriptor, "descriptor");
        return new WebGPUSampler(this, ++serial, descriptor);
    }

    /// Allocates a remote browser bind-group layout.
    @Override public GPUBindGroupLayout createBindGroupLayout(GPUBindGroupLayoutDescriptor descriptor) {
        check();
        Objects.requireNonNull(descriptor, "descriptor");
        return new WebGPUBindGroupLayout(this, ++serial, descriptor);
    }

    /// Allocates a remote browser bind group after validating all referenced handles.
    @Override public GPUBindGroup createBindGroup(GPUBindGroupDescriptor descriptor) {
        check();
        Objects.requireNonNull(descriptor, "descriptor");
        if (!(descriptor.layout() instanceof WebGPUBindGroupLayout layout)) {
            throw new IllegalArgumentException("Foreign bind group layout");
        }
        int layoutId = layout.handle(this);
        for (var entry : descriptor.entries()) {
            switch (entry) {
                case GPUBindGroupEntry.BufferBinding bufferBinding -> {
                    if (!(bufferBinding.buffer() instanceof WebGPUBuffer buffer)
                            || buffer.device != this || buffer.closed) {
                        throw new IllegalArgumentException("Invalid buffer binding");
                    }
                }
                case GPUBindGroupEntry.TextureBinding textureBinding -> {
                    if (!(textureBinding.texture() instanceof WebGPUTexture texture)) {
                        throw new IllegalArgumentException("Foreign texture binding");
                    }
                    texture.handle(this);
                }
                case GPUBindGroupEntry.SamplerBinding samplerBinding -> {
                    if (!(samplerBinding.sampler() instanceof WebGPUSampler sampler)) {
                        throw new IllegalArgumentException("Foreign sampler binding");
                    }
                    sampler.handle(this);
                }
            }
        }
        return new WebGPUBindGroup(this, ++serial, layoutId, descriptor);
    }

    /// Compiles a remote programmable graphics pipeline using WGSL for WebGPU or ESSL 3.00 for WebGL2.
    @Override public GPURenderPipeline createRenderPipeline(GPURenderPipelineDescriptor descriptor) {
        check();
        Objects.requireNonNull(descriptor, "descriptor");
        var bindGroupLayouts = descriptor.bindGroupLayouts();
        if (bindGroupLayouts.size() > caps.maxBindGroups()) {
            throw new IllegalArgumentException(
                    "Pipeline bind group count " + bindGroupLayouts.size()
                            + " exceeds maxBindGroups " + caps.maxBindGroups());
        }
        var requiredFormat = requiredShaderFormat();
        byte @Nullable [] vertexPayload = descriptor.vertexShader().payload(requiredFormat);
        if (vertexPayload == null) {
            throw new IllegalArgumentException(
                    "Vertex shader '" + descriptor.vertexShader().label()
                            + "' is missing required " + requiredFormat + " payload");
        }
        byte @Nullable [] fragmentPayload = null;
        var fragmentShader = descriptor.fragmentShader();
        if (fragmentShader != null) {
            fragmentPayload = fragmentShader.payload(requiredFormat);
            if (fragmentPayload == null) {
                throw new IllegalArgumentException(
                        "Fragment shader '" + fragmentShader.label()
                                + "' is missing required " + requiredFormat + " payload");
            }
        }
        int[] layoutIds = new int[bindGroupLayouts.size()];
        for (int i = 0; i < bindGroupLayouts.size(); i++) {
            if (!(bindGroupLayouts.get(i) instanceof WebGPUBindGroupLayout layout)) {
                throw new IllegalArgumentException("Foreign bind group layout at index " + i);
            }
            layoutIds[i] = layout.handle(this);
        }
        return new WebGPURenderPipeline(this, ++serial, descriptor, vertexPayload, fragmentPayload, layoutIds);
    }

    /// Compiles a remote programmable compute pipeline using WGSL on WebGPU.
    /// Throws {@link UnsupportedOperationException} on WebGL2 ({@link GPUBackendKind#GLES3}).
    @Override public GPUComputePipeline createComputePipeline(GPUComputePipelineDescriptor descriptor) {
        check();
        Objects.requireNonNull(descriptor, "descriptor");
        GPUProgrammableValidation.validateComputePipeline(caps, descriptor);
        byte @Nullable [] wgslPayload = descriptor.computeShader().payload(GPUShaderFormat.WGSL);
        if (wgslPayload == null) {
            throw new IllegalArgumentException(
                    "Compute shader '" + descriptor.computeShader().label()
                            + "' is missing required " + GPUShaderFormat.WGSL + " payload");
        }
        var bindGroupLayouts = descriptor.bindGroupLayouts();
        int[] layoutIds = new int[bindGroupLayouts.size()];
        for (int i = 0; i < bindGroupLayouts.size(); i++) {
            if (!(bindGroupLayouts.get(i) instanceof WebGPUBindGroupLayout layout)) {
                throw new IllegalArgumentException("Foreign bind group layout at index " + i);
            }
            layoutIds[i] = layout.handle(this);
        }
        return new WebGPUComputePipeline(this, ++serial, descriptor, wgslPayload, layoutIds);
    }

    /// Selects the shader payload format matching the negotiated browser API backend.
    private GPUShaderFormat requiredShaderFormat() {
        return switch (caps.backendKind()) {
            case WEBGPU -> GPUShaderFormat.WGSL;
            case GLES3 -> GPUShaderFormat.ESSL_3_0;
            default -> throw new UnsupportedOperationException(
                    "Unsupported browser GPU backend: " + caps.backendKind());
        };
    }

    /// Restricts the canvas to this device's negotiated surface.
    @Override public GPUSwapchain createSwapchain(Surface surface, int width, int height, FramePacingConfig pacing) {
        check();
        if (surface != transport.surface()) throw new IllegalArgumentException("Foreign surface");
        return new WebGPUSwapchain(this, width, height);
    }

    /// Reserves the canvas when the transport has capacity.
    boolean acquire(WebGPUSwapchain chain) {
        if (acquired != null) throw new IllegalStateException("Backbuffer already acquired");
        check();
        if (!transport.acquire(this)) return false;
        acquired = chain;
        return true;
    }

    /// Starts an ordered sequence of passes after any resource updates.
    @Override public GPUCommandEncoder beginFrame() {
        check();
        if (recording != null || submitted) throw new IllegalStateException("Unfinished frame");
        recording = new WebGPUCommandEncoder(this);
        return recording;
    }

    /// Offscreen batches flush immediately. Canvas batches include their final presentation command.
    @Override public long submit(GPUCommandEncoder encoder) {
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
    void cancel(WebGPUCommandEncoder encoder) {
        if (recording == encoder) close();
    }

    /// Queues the completed canvas image for display.
    PresentationFeedback present(WebGPUSwapchain chain, long version) {
        check();
        if (acquired != chain || !submitted) throw new IllegalStateException("No submitted frame");
        commands.op(11).wide(version).word(chain.width()).word(chain.height());
        flush();
        submitted = false;
        acquired = null;
        return new PresentationFeedback(transport.surface().surfaceGeneration(), version, System.nanoTime(), 0, 0);
    }

    /// Publishes an immutable copy and retains the writer's capacity.
    private void flush() {
        sent = fence;
        commands.send(this, fence);
    }

    /// Invalidates browser resources even when a frame was abandoned.
    @Override public void close() {
        if (closed) return;
        closed = true;
        markLost();
        commands.release();
        recording = null;
        acquired = null;
        transport.release(this);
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

        /// Appends a length-prefixed raw byte payload.
        Commands payload(byte[] data) {
            word(data.length);
            if (data.length > 0) {
                write(data, 0, data.length);
            }
            return this;
        }

        /// Appends a length-prefixed UTF-8 encoded string.
        Commands utf8(String value) {
            return payload(value.getBytes(StandardCharsets.UTF_8));
        }

        /// Seals one GPU_BATCH packet.
        void send(WebGPUDevice device, long fence) {
            ByteBuffer.wrap(buf).put((byte) 2).putLong(device.transport.surfaceId()).putLong(fence).putInt(operations);
            device.transport.send(device, fence, toByteArray());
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
