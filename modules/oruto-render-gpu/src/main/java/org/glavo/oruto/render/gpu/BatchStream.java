package org.glavo.oruto.render.gpu;

import org.glavo.oruto.render.gpu.internal.GPUInstanceLayout;

import org.glavo.oruto.scene.strips.StripRasterizer;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable state columns and a contiguous native-order instance upload.
@NotNullByDefault
final class BatchStream {
    /// One attachment interval. Pixel origins stay in the global device grid.
    @NotNullByDefault
    private static final class Pass {
        /// Borrowed attachment.
        @Nullable GPUTexture target;
        /// Initial contents.
        GPULoadOp load = GPULoadOp.load();
        /// Cached viewport.
        GPUViewport viewport = new GPUViewport(0, 0, 1, 1);
        /// Coordinate origin and first instance.
        int x, y, first;
    }

    /// Device and retirement queue.
    private final GPUDevice device;
    /// Shared lifetime tracker.
    final ResourceLifecycleTracker tracker;
    /// Most recent successful submission.
    long fence;
    /// Coverage atlas row width.
    final int pitch;
    /// Lazy GPU storage.
    private @Nullable GPUBuffer buffer;
    /// Packed strip samples.
    private @Nullable GPUTexture coverage;
    /// Upload scratch retained across frames.
    private MemorySegment alpha = MemorySegment.ofArray(new byte[0]);
    /// Ordered pass boundaries.
    private @Nullable Pass[] passes = new Pass[16];
    /// Number of passes and instances.
    private int passCount, count;
    /// Current global scissor.
    int left, top, right, bottom;
    /// Instance bounds for scissoring.
    private int[] l = new int[256], t = new int[256], r = new int[256], b = new int[256];
    /// Pipeline column.
    private @Nullable GPUPipelineKind[] kind = new GPUPipelineKind[256];
    /// Blend column.
    private @Nullable GPUBlendState[] blend = new GPUBlendState[256];
    /// Ordered sampled resources.
    private @Nullable GPUTexture[] tex = new GPUTexture[256], ramp = new GPUTexture[256];
    /// Mesh texture alpha convention.
    boolean[] straight = new boolean[256];
    /// First sampler.
    private @Nullable GPUFilterMode[] filter = new GPUFilterMode[256];
    /// ABI lanes before optional independent shadow grouping.
    float[] data = new float[256 * 16];
    /// Ordered indices for submission.
    private int[] order = new int[256];
    /// Final contiguous instance bytes.
    private float[] packed = new float[256 * 16];
    /// Borrowed upload view.
    private MemorySegment upload = MemorySegment.ofArray(packed);

    /// Configures a fixed sample row pitch for all frame sizes.
    BatchStream(GPUDevice device, ResourceLifecycleTracker tracker) {
        this.device = device;
        this.tracker = tracker;
        pitch = Math.min(4096, device.capabilities().maxTextureDimension());
    }

    /// Releases borrowed attachments even when recording aborts.
    void reset() {
        for (int i = 0; i < passCount; i++) passes[i].target = null;
        Arrays.fill(tex, 0, count, null);
        Arrays.fill(ramp, 0, count, null);
        count = passCount = 0;
    }

    /// Reserves one pass using explicit valid viewport dimensions rather than bucket padding size.
    void begin(GPUTexture target, GPULoadOp load, int x, int y, int vw, int vh) {
        if (passCount == passes.length) passes = Arrays.copyOf(passes, passCount * 2);
        if (passes[passCount] == null) passes[passCount] = new Pass();
        Pass p = passes[passCount++];
        p.first = count;
        p.target = target;
        p.load = load;
        p.x = x;
        p.y = y;
        if (p.viewport.width() != vw || p.viewport.height() != vh) {
            p.viewport = new GPUViewport(0, 0, vw, vh);
        }
    }

    /// Reserves a complete instance with zeroed spare lanes.
    int add(GPUPipelineKind pipeline, GPUBlendState mode, @Nullable GPUTexture image,
            GPUFilterMode sampling, @Nullable GPUTexture gradient) {
        if (count == kind.length) {
            int n = count * 2;
            kind = Arrays.copyOf(kind, n);
            blend = Arrays.copyOf(blend, n);
            tex = Arrays.copyOf(tex, n);
            ramp = Arrays.copyOf(ramp, n);
            filter = Arrays.copyOf(filter, n);
            straight = Arrays.copyOf(straight, n);
            l = Arrays.copyOf(l, n);
            t = Arrays.copyOf(t, n);
            r = Arrays.copyOf(r, n);
            b = Arrays.copyOf(b, n);
            order = Arrays.copyOf(order, n);
            data = Arrays.copyOf(data, n * 16);
            packed = new float[n * 16];
            upload = MemorySegment.ofArray(packed);
        }
        int i = count++;
        kind[i] = pipeline;
        straight[i] = false;
        blend[i] = mode;
        tex[i] = image;
        filter[i] = sampling;
        ramp[i] = gradient;
        l[i] = left;
        t[i] = top;
        r[i] = right;
        b[i] = bottom;
        order[i] = i;
        Arrays.fill(data, i * 16, i * 16 + 16, 0);
        return i * 16;
    }

    /// Writes one aligned float4.
    void put(int i, float x, float y, float z, float w) {
        data[i] = x;
        data[i + 1] = y;
        data[i + 2] = z;
        data[i + 3] = w;
    }

    /// Compares every state that must be constant across an instanced draw.
    private boolean compatible(int i, int j) {
        if (kind[i] == GPUPipelineKind.TRIANGLE_MESH && (straight[i] != straight[j]
                || tex[i] != null && blend[i] == GPUBlendState.SRC_OVER_PREMULTIPLIED
                && device.capabilities().backendKind() == GPUBackendKind.VULKAN
                || blend[i] == GPUBlendState.MULTIPLY || blend[i] == GPUBlendState.OVERLAY
                || blend[i] == GPUBlendState.DARKEN || blend[i] == GPUBlendState.LIGHTEN)) return false;
        return kind[i] == kind[j] && blend[i] == blend[j] && tex[i] == tex[j] && ramp[i] == ramp[j]
                && filter[i] == filter[j] && l[i] == l[j] && t[i] == t[j] && r[i] == r[j] && b[i] == b[j];
    }

    /// Only move shadows across boxes outside their conservative coverage, including edge AA.
    private boolean independent(int start, int shadow) {
        int a = shadow * 16;
        float pad = Math.max(0, data[a + 11]) + 3 * Math.abs(data[a + 10]) + 1;
        float x = data[a] + data[a + 8], y = data[a + 1] + data[a + 9];
        if (Float.floatToRawIntBits(data[a + 10]) < 0) return false;
        for (int j = start + 1; j < shadow; j += 2) {
            int k = j * 16;
            float margin = pad + data[k + 12] * 0.5f;
            if (x - margin < data[k] + data[k + 2] && x + data[a + 2] + margin > data[k]
                    && y - margin < data[k + 1] + data[k + 3] && y + data[a + 3] + margin > data[k + 1]) return false;
        }
        return true;
    }

    /// Stable grouping with bounded lookahead. Overlapping primitives retain painter order.
    private void pack(int first, int end) {
        for (int i = first; i + 3 < end; i++) {
            if (kind[i] != GPUPipelineKind.SDF_SHADOW || kind[i + 1] != GPUPipelineKind.SDF_BOX) continue;
            int j = i + 2;
            while (j + 1 < end && j - i < 512 && compatible(i, j) && compatible(i + 1, j + 1)
                    && independent(i, j)) j += 2;
            int half = (j - i) / 2;
            for (int k = 0; k < half; k++) {
                order[i + k] = i + k * 2;
                order[i + half + k] = i + k * 2 + 1;
            }
            i = j - 1;
        }
        for (int i = first; i < end; i++) System.arraycopy(data, order[i] * 16, packed, i * 16, 16);
    }

    /// Grows and uploads only the live R8 rows.
    private void samples(StripRasterizer strips) {
        int size = strips.alphaByteCount();
        if (size == 0) return;
        int rows = 1 + (size - 1) / pitch;
        // Strip offsets are multiples of four bytes, exactly representable up to 2^26.
        if (rows > device.capabilities().maxTextureDimension() || size > 1 << 26) {
            throw new IllegalArgumentException("Strip atlas exceeds device or exact float offset range");
        }
        if (coverage == null || coverage.height() < rows) {
            if (coverage != null) tracker.retireOwned(device.primaryQueue(), fence, coverage::close);
            coverage = null;
            alpha = MemorySegment.ofArray(new byte[rows * pitch]);
            coverage = device.createTexture(new GPUTextureDescriptor(pitch, rows, GPUTextureFormat.R8_UNORM,
                    GPUTextureUsage.COPY_DST.mask() | GPUTextureUsage.SAMPLED.mask(), "Strip coverage"));
        }
        strips.copyAlphasTo(alpha, 0);
        coverage.uploadRegion(0, 0, pitch, rows, alpha, pitch);
    }

    /// Uploads once, then submits all passes on the primary queue.
    long submit(StripRasterizer strips) {
        return submit(strips, java.util.List.of());
    }

    /// Executes any dirty offscreen 3D passes before submitting the 2D UI passes inside one command encoder.
    long submit(StripRasterizer strips, java.util.List<ExternalTextureCache.Pending3D> passes3d) {
        samples(strips);
        for (int p = 0; p < passCount; p++) pack(passes[p].first, end(p));
        long bytes = (long) count * GPUInstanceLayout.STRIDE_BYTES;
        if (bytes > 0) {
            if (buffer == null || buffer.byteSize() < bytes) {
                if (buffer != null) tracker.retireOwned(device.primaryQueue(), fence, buffer::close);
                buffer = null;
                buffer = device.createBuffer(new GPUBufferDescriptor(upload.byteSize(),
                        GPUBufferUsage.INSTANCE.mask(), true, "Instances"));
            }
            buffer.upload(upload, 0, 0, bytes);
        }
        try (var encoder = device.beginFrame()) {
            for (int i = 0; i < passes3d.size(); i++) {
                var p3d = passes3d.get(i);
                p3d.producer().render(device, encoder, p3d.color(), p3d.depth());
            }
            for (int p = 0; p < passCount; p++) encode(encoder, passes[p], end(p));
            fence = device.submit(encoder);
            return fence;
        }
    }

    /// Exclusive instance cursor for a pass.
    private int end(int pass) {
        return pass + 1 == passCount ? count : passes[pass + 1].first;
    }

    /// Coalesces adjacent compatible states without allocating batch objects.
    private void encode(GPUCommandEncoder encoder, Pass pass, int end) {
        encoder.beginRenderPass(pass.target, pass.load, pass.viewport);
        int first = pass.first;
        while (first < end) {
            int i = order[first], next = first + 1;
            while (next < end && compatible(i, order[next])) next++;
            if (l[i] < r[i] && t[i] < b[i]) {
                encoder.setScissor(l[i] - pass.x, t[i] - pass.y, r[i] - l[i], b[i] - t[i]);
                encoder.drawInstanced(kind[i], blend[i], buffer, first * GPUInstanceLayout.STRIDE_BYTES,
                        next - first, GPUInstanceLayout.STRIDE_BYTES,
                        kind[i] == GPUPipelineKind.SPARSE_STRIP ? coverage : tex[i], filter[i],
                        ramp[i], GPUFilterMode.LINEAR, pass.x, pass.y, 0, straight[i] ? 8 : 0);
            }
            first = next;
        }
        encoder.endRenderPass();
    }

    /// Releases dynamic uploads once earlier reads are complete.
    void purge() {
        if (buffer != null) tracker.retireOwned(device.primaryQueue(), fence, buffer::close);
        if (coverage != null) tracker.retireOwned(device.primaryQueue(), fence, coverage::close);
        buffer = null;
        coverage = null;
    }
}
