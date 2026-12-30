package org.glavo.oruto.gpu.vulkan.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.vulkan.VulkanGPUBackend;
import org.glavo.oruto.gpu.vulkan.internal.VulkanBuffer;
import org.glavo.oruto.gpu.vulkan.internal.VulkanDevice;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static org.junit.jupiter.api.Assertions.*;

/// Validates partial uploads, row pitch and device ownership independently of scene lowering.
@NotNullByDefault
class VulkanTransferTest {
    /// Enables lossless uploads and readbacks without sRGB conversion.
    private static final int USAGE = GPUTextureUsage.COPY_DST.mask()
            | GPUTextureUsage.COPY_SRC.mask() | GPUTextureUsage.SAMPLED.mask();

    /// Requires a graphics queue but no window system.
    @BeforeEach void available() {
        Assumptions.assumeTrue(VulkanGPUBackend.availablePhysicalDeviceCount() > 0);
    }

    /// Updating the middle of a shadow buffer must preserve both ends.
    @Test void partialBuffer() {
        try (var device = (VulkanDevice) VulkanGPUBackend.createDefault()) {
            int initial = device.liveHandleCount();
            try (var buffer = (VulkanBuffer) device.createBuffer(
                    new GPUBufferDescriptor(8, GPUBufferUsage.INSTANCE.mask(), true, "Shadow"))) {
                var src = MemorySegment.ofArray(new byte[] {1, 2, 3, 4, 5, 6, 7, 8});
                buffer.upload(src, 0, 0, 8);
                buffer.upload(src, 4, 1, 3);
                assertArrayEquals(new byte[] {1, 5, 6, 7, 5, 6, 7, 8}, buffer.snapshot());
                assertThrows(IndexOutOfBoundsException.class, () -> buffer.upload(src, 0, 7, 2));
            }
            assertEquals(initial, device.liveHandleCount());
        }
    }

    /// Compares exact texel bytes and verifies untouched row padding and adjacent texels.
    @Test void formats() {
        try (var device = (VulkanDevice) VulkanGPUBackend.createDefault(); var arena = Arena.ofConfined()) {
            var read = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));
            int initial = device.liveHandleCount();
            for (var format : GPUTextureFormat.values()) {
                if (format == GPUTextureFormat.DEPTH32_FLOAT) continue;
                int bpp = format.bytesPerPixel(), stride = 5 * bpp + 8;
                var desc = new GPUTextureDescriptor(5, 4, format, USAGE, "Padded rows");
                try (var texture = device.createTexture(desc)) {
                    var heap = MemorySegment.ofArray(new byte[stride * 4]);
                    var nativeBytes = arena.allocate(stride * 4L);
                    for (int n = 0; n < heap.byteSize(); n++) heap.set(JAVA_BYTE, n, (byte) (17 * n + 1));
                    texture.uploadRegion(0, 0, 5, 4, heap, stride);
                    nativeBytes.fill((byte) 0x7a);
                    texture.uploadRegion(2, 1, 2, 2, nativeBytes, stride);
                    for (int row = 1; row <= 2; row++) heap.asSlice(row * stride + 2L * bpp, 2L * bpp).fill((byte) 0x7a);
                    for (var destination : new MemorySegment[] {nativeBytes, MemorySegment.ofArray(new byte[stride * 4])}) {
                        destination.fill((byte) 0);
                        read.readback(texture, destination, stride);
                        for (int y = 0; y < 4; y++) {
                            int start = y * stride;
                            assertEquals(-1, heap.asSlice(start, 5L * bpp).mismatch(destination.asSlice(start, 5L * bpp)),
                                    format.name());
                            for (int pad = 5 * bpp; pad < stride; pad++) assertEquals(0, destination.get(JAVA_BYTE, start + pad));
                        }
                    }
                    assertThrows(IllegalArgumentException.class, () -> texture.uploadRegion(4, 0, 2, 2, heap, stride));
                    assertThrows(IllegalArgumentException.class, () -> texture.uploadRegion(0, 0, 2, 2, heap, bpp));
                    assertThrows(IllegalArgumentException.class, () -> read.readback(texture, heap, bpp));
                }
                assertEquals(initial, device.liveHandleCount());
            }
        }
    }

    /// Crosses four descriptor pools and both mapped ring boundaries with one mutable source.
    @Test void independentDrawSlices() {
        int width = 1030;
        try (var device = VulkanGPUBackend.createDefault();
             var buffer = device.createBuffer(new GPUBufferDescriptor(64, GPUBufferUsage.INSTANCE.mask(), true, "Box"));
             var target = device.createTexture(new GPUTextureDescriptor(width, 1, GPUTextureFormat.RGBA8_UNORM,
                     GPUTextureUsage.RENDER_TARGET.mask(), "Stripes"))) {
            var viewport = new GPUViewport(0, 0, width, 1);
            var fields = new float[]{0, 0, 1, 1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 0, 0, 0};
            var input = MemorySegment.ofArray(fields);
            for (int frame = 0; frame < 2; frame++) {
                try (var commands = device.beginFrame()) {
                    commands.beginRenderPass(target, GPULoadOp.clear(Color.BLACK), viewport);
                    commands.setScissor(-1, -1, width + 1, 2);
                    for (int x = 0; x < width; x++) {
                        fields[0] = x;
                        fields[8] = (frame + x) & 1;
                        buffer.upload(input, 0, 0, 64);
                        commands.drawInstanced(GPUPipelineKind.SDF_BOX, GPUBlendState.SRC_OVER_PREMULTIPLIED,
                                buffer, 0, 1, 64, null, GPUFilterMode.NEAREST, null, GPUFilterMode.NEAREST,
                                0, 0, 0, 0);
                    }
                    commands.endRenderPass();
                    assertEquals(frame + 1, device.submit(commands));
                }
            }
            try (var canceled = device.beginFrame()) {
                canceled.beginRenderPass(target, GPULoadOp.clear(Color.WHITE), viewport);
            }
            var result = MemorySegment.ofArray(new byte[width * 4]);
            Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class)).readback(target, result, width * 4);
            for (int x = 0; x < width; x++) {
                assertEquals((1 - x % 2) * 255, result.get(JAVA_BYTE, 4L * x) & 255, "Pixel " + x);
            }
            assertEquals(2, device.completedFence());
        }
    }

    /// Even two logical devices on the same adapter use disjoint object namespaces.
    @Test void foreignTexture() {
        try (var device = VulkanGPUBackend.createDefault(); var other = VulkanGPUBackend.createDefault();
             var texture = other.createTexture(new GPUTextureDescriptor(1, 1, GPUTextureFormat.R8_UNORM, USAGE, "Foreign"))) {
            var read = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));
            var dst = MemorySegment.ofArray(new byte[1]);
            assertThrows(IllegalArgumentException.class, () -> read.readback(texture, dst, 1));
        }
    }
}
