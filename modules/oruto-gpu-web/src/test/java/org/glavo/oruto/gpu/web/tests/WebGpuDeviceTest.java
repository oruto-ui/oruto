package org.glavo.oruto.gpu.web.tests;

import org.glavo.oruto.base.geometry.IntSize;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.gpu.web.WebGpuDevice;
import org.glavo.oruto.gpu.web.WebGpuTransport;
import org.glavo.oruto.spi.gpu.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.Test;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Exercises GPU_BATCH framing and lifetime rules without a browser.
@NotNullByDefault
final class WebGpuDeviceTest {
    /// A single canvas whose consumer can delay acquisition and completion independently.
    @NotNullByDefault
    private static final class Canvas implements WebGpuTransport, Surface {
        /// Packets in queue order.
        final List<ByteBuffer> packets = new ArrayList<>();
        /// Simulates a busy consumer.
        boolean stalled;
        /// Local consumers can request complete updates.
        boolean incremental = true;
        /// Number of retired generations.
        int releases;
        /// Whether an allocation exceeded the texture limit.
        boolean unsupported;

        /// Owns its swapchain.
        @Override public Surface surface() { return this; }
        /// Selects the upload policy for this canvas.
        @Override public boolean incrementalUploads() { return incremental; }
        /// Uses both halves of the routing field.
        @Override public long surfaceId() { return 0x1122334455667788L; }
        /// A generation distinct from commit versions.
        @Override public long surfaceGeneration() { return 7; }
        /// Always visible.
        @Override public SurfaceLifecycleState lifecycleState() { return SurfaceLifecycleState.ACTIVE; }
        /// Fixed canvas geometry.
        @Override public SurfaceMetrics metrics() {
            return new SurfaceMetrics(new Size(20, 10), new IntSize(20, 10), 1, new Rect(0, 0, 0, 0));
        }
        /// The test drives acquisition directly.
        @Override public void setFramePacing(FramePacingConfig config) {}
        /// No event loop is needed.
        @Override public void requestWakeup() {}
        /// No platform resources are retained.
        @Override public void close() {}
        /// Exposes the consumer's current capacity.
        @Override public boolean acquire(WebGpuDevice device) { return !stalled; }

        /// Checks routing and queue identity before retaining the immutable packet.
        @Override public void send(WebGpuDevice device, long fence, byte @Unmodifiable [] packet) {
            var bytes = ByteBuffer.wrap(packet).asReadOnlyBuffer();
            assertEquals(2, bytes.get());
            assertEquals(surfaceId(), bytes.getLong());
            assertEquals(fence, bytes.getLong());
            packets.add(bytes);
        }

        /// Records requests to fall back.
        @Override public void unsupported(WebGpuDevice device) { unsupported = true; }
        /// Counts releases even after a generation was lost.
        @Override public void release(WebGpuDevice device) { releases++; }
    }

    /// The browser receives exactly one ordered batch, including the final presentation dimensions.
    @Test void presentsInstancedGlyphs() {
        var canvas = new Canvas();
        try (var device = new WebGpuDevice(canvas, 4096, GpuTextureFormat.BGRA8_UNORM, 40);
             var chain = device.createSwapchain(canvas, 20, 10, FramePacingConfig.DEFAULT);
             var instances = device.createBuffer(new GpuBufferDescriptor(64, GpuBufferUsage.INSTANCE.mask(), true, "UI"));
             var glyphs = device.createTexture(new GpuTextureDescriptor(2, 2, GpuTextureFormat.R8_UNORM,
                     GpuTextureUsage.SAMPLED.mask(), "Glyphs"))) {
            assertEquals(GpuBackendKind.WEBGPU, device.capabilities().backendKind());
            assertFalse(device.capabilities().supportsDualSourceBlending());
            canvas.stalled = true;
            assertNull(chain.acquireNextBackbuffer());
            canvas.stalled = false;
            var target = Objects.requireNonNull(chain.acquireNextBackbuffer());
            instances.upload(MemorySegment.ofArray(new byte[]{9, 8, 7, 6}), 0, 0, 4);
            glyphs.uploadRegion(0, 0, 2, 2, MemorySegment.ofArray(new byte[]{1, 2, 0, 3, 4}), 3);
            try (var encoder = device.beginFrame()) {
                encoder.beginRenderPass(target, GpuLoadOp.load(), new GpuViewport(0, 0, 20, 10));
                encoder.drawInstanced(GpuPipelineKind.GLYPH_QUAD, GpuBlendState.SRC_OVER_PREMULTIPLIED,
                        instances, 0, 1, 64, glyphs, GpuFilterMode.LINEAR, null, GpuFilterMode.NEAREST, 1, 2, 0, 0);
                encoder.endRenderPass();
                assertEquals(41, device.submit(encoder));
            }
            assertTrue(canvas.packets.isEmpty());
            device.complete(41);
            assertEquals(40, device.completedFence());
            var feedback = chain.present(123);
            assertEquals(7, feedback.surfaceGeneration());
            assertEquals(123, feedback.commitVersion());
            assertEquals(1, canvas.packets.size());
            // Match the browser's fixed opcodes and packed fields, including row padding removal.
            var expected = ByteBuffer.allocate(256).putInt(8)
                    .put((byte) 1).putInt(1).putInt(64).putInt(4)
                    .put((byte) 4).putInt(2).putInt(2).putInt(2).put((byte) 2).putInt(1)
                    .put((byte) 2).putInt(1).putInt(0).putInt(4).putInt(0x09080706)
                    .put((byte) 5).putInt(2).putInt(0).putInt(0).putInt(2).putInt(2).putInt(4).putInt(0x01020304)
                    .put((byte) 7).putInt(0).put((byte) 1).putLong(0).putLong(0).putInt(0).putInt(0).putInt(20).putInt(10)
                    .put((byte) 9).put((byte) 4).put((byte) 0).putInt(1).putInt(0).putInt(1)
                    .putInt(2).put((byte) 1).putInt(0).put((byte) 0).putFloat(1).putFloat(2).putFloat(0).putFloat(5)
                    .put((byte) 10).put((byte) 11).putLong(123).putInt(20).putInt(10).flip();
            assertEquals(expected, canvas.packets.getFirst());
            device.complete(41);
            assertEquals(41, device.completedFence());
        }
        assertEquals(1, canvas.releases);
    }

    /// Local batches repeat the full requested range and all live R8 rows even after a sparse change.
    @Test void sendsCompleteUploadsWhenIncrementalUploadsAreDisabled() {
        var canvas = new Canvas();
        canvas.incremental = false;
        try (var device = new WebGpuDevice(canvas, 4096, GpuTextureFormat.BGRA8_UNORM, 0);
             var instances = device.createBuffer(new GpuBufferDescriptor(256, GpuBufferUsage.INSTANCE.mask(), true, "UI"));
             var coverage = device.createTexture(new GpuTextureDescriptor(2, 3, GpuTextureFormat.R8_UNORM,
                     GpuTextureUsage.SAMPLED.mask(), "Coverage"))) {
            var packed = new float[32];
            packed[0] = 1;
            var data = MemorySegment.ofArray(packed);
            var rows = new byte[]{1, 2, 3, 4, 5, 6};
            for (int frame = 0; frame < 3; frame++) {
                if (frame == 2) {
                    packed[31] = 2;
                    rows[2] = 7;
                }
                instances.upload(data, 0, 64, data.byteSize());
                coverage.uploadRegion(0, 0, 2, 3, MemorySegment.ofArray(rows), 2);
                try (var encoder = device.beginFrame()) {
                    device.complete(device.submit(encoder));
                }
                if (frame == 0) continue;
                var expected = ByteBuffer.allocate(256).putInt(2)
                        .put((byte) 2).putInt(1).putInt(64).putInt(128).put(data.toArray(ValueLayout.JAVA_BYTE))
                        .put((byte) 5).putInt(2).putInt(0).putInt(0).putInt(2).putInt(3).putInt(6).put(rows).flip();
                assertEquals(expected, canvas.packets.get(frame));
            }
        }
    }

    /// Offscreen work flushes at submit and only sent fences can advance the watermark.
    @Test void acknowledgesOnlyLiveSubmissions() {
        var canvas = new Canvas();
        try (var device = new WebGpuDevice(canvas, 4096, GpuTextureFormat.RGBA8_UNORM, 8)) {
            for (long fence = 9; fence <= 11; fence++) {
                try (var encoder = device.beginFrame()) {
                    assertEquals(fence, device.submit(encoder));
                }
            }
            assertEquals(3, canvas.packets.size());
            device.complete(10);
            device.complete(9);
            device.complete(12);
            assertEquals(10, device.completedFence());
            device.markLost();
            device.complete(11);
            assertEquals(10, device.completedFence());
            assertThrows(GpuDeviceLostException.class, device::beginFrame);
        }
        assertEquals(1, canvas.releases);
    }

    /// An unsupported texture invalidates the generation before it can send a partial stream.
    @Test void rejectsOversizedTexture() {
        var canvas = new Canvas();
        try (var device = new WebGpuDevice(canvas, 2048, GpuTextureFormat.BGRA8_UNORM, 0)) {
            assertThrows(GpuDeviceLostException.class, () -> device.createTexture(new GpuTextureDescriptor(
                    2049, 1, GpuTextureFormat.RGBA8_UNORM, GpuTextureUsage.SAMPLED.mask(), "Oversized")));
            assertTrue(canvas.unsupported);
            assertTrue(device.isLost());
            assertTrue(canvas.packets.isEmpty());
        }
        assertEquals(1, canvas.releases);
    }

    /// Cancelling an unfinished encoder retires its handles exactly once.
    @Test void discardsAbandonedPass() {
        var canvas = new Canvas();
        try (var device = new WebGpuDevice(canvas, 4096, GpuTextureFormat.BGRA8_UNORM, 0);
             var chain = device.createSwapchain(canvas, 20, 10, FramePacingConfig.DEFAULT)) {
            try (var encoder = device.beginFrame()) {
                encoder.beginRenderPass(Objects.requireNonNull(chain.acquireNextBackbuffer()),
                        GpuLoadOp.dontCare(), new GpuViewport(0, 0, 20, 10));
            }
            assertTrue(device.isLost());
            assertThrows(GpuDeviceLostException.class, chain::acquireNextBackbuffer);
        }
        assertEquals(1, canvas.releases);
        assertTrue(canvas.packets.isEmpty());
    }
}
