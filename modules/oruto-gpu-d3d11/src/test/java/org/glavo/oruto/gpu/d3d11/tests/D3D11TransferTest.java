package org.glavo.oruto.gpu.d3d11.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.gpu.d3d11.D3D11GPUBackend;
import org.glavo.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Covers raw atlas and transfer paths independently of scene lowering.
@NotNullByDefault
class D3D11TransferTest {
    /// Alternating instance offsets and single-pixel scissors must survive scratch reuse across draws and passes.
    @Test void manyDrawsPerFrame() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        int uploads = GPUTextureUsage.COPY_DST.mask() | GPUTextureUsage.SAMPLED.mask();
        int attachment = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var device = D3D11GPUBackend.createWarp();
             var mask = device.createTexture(new GPUTextureDescriptor(1, 1, GPUTextureFormat.R8_UNORM, uploads, "Opaque"));
             var target = device.createTexture(new GPUTextureDescriptor(16, 16, GPUTextureFormat.RGBA8_UNORM, attachment, "Grid"));
             var buffer = device.createBuffer(new GPUBufferDescriptor(128, GPUBufferUsage.INSTANCE.mask(), true, "Colors"))) {
            mask.uploadRegion(0, 0, 1, 1, MemorySegment.ofArray(new byte[] {-1}), 1);
            var instances = MemorySegment.ofArray(new float[] {
                    0, 0, 16, 16, 0, 0, 1, 1, 1, 0, 0, 1, 1, 0, 0, 0,
                    0, 0, 16, 16, 0, 0, 1, 1, 0, 1, 0, 1, 1, 0, 0, 0});
            buffer.upload(instances, 0, 0, instances.byteSize());
            try (var frame = device.beginFrame()) {
                for (int pass = 0; pass < 2; pass++) {
                    frame.beginRenderPass(target, GPULoadOp.clear(Color.BLACK), new GPUViewport(0, 0, 16, 16));
                    for (int pixel = 0; pixel < 256; pixel++) {
                        frame.setScissor(pixel % 16, pixel / 16, 1, 1);
                        int color = (pixel + pass) % 2;
                        frame.drawInstanced(GPUPipelineKind.GLYPH_QUAD, GPUBlendState.SRC_OVER_PREMULTIPLIED,
                                buffer, color * 64, 1, 64, mask, GPUFilterMode.NEAREST, null, GPUFilterMode.LINEAR,
                                0, 0, 0, 0);
                    }
                    frame.endRenderPass();
                }
                device.submit(frame);
            }
            var output = new byte[256 * 4];
            Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class))
                    .readback(target, MemorySegment.ofArray(output), 64);
            for (int pixel = 0; pixel < 256; pixel++) {
                assertEquals(255, output[pixel * 4 + (pixel + 1) % 2] & 255);
                assertEquals(0, output[pixel * 4 + pixel % 2] & 255);
            }
        }
    }

    /// Stages a subrect with row padding, draws tinted glyph coverage and reads padded BGRA.
    @Test void glyphCoverageAndPaddedRows() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        int uploads = GPUTextureUsage.COPY_DST.mask() | GPUTextureUsage.SAMPLED.mask();
        int attachment = GPUTextureUsage.RENDER_TARGET.mask() | GPUTextureUsage.COPY_SRC.mask();
        try (var device = D3D11GPUBackend.createWarp();
             var mask = device.createTexture(new GPUTextureDescriptor(4, 4, GPUTextureFormat.R8_UNORM, uploads, "Mask"));
             var target = device.createTexture(new GPUTextureDescriptor(2, 2, GPUTextureFormat.BGRA8_UNORM, attachment, "Target"));
             var buffer = device.createBuffer(new GPUBufferDescriptor(64, GPUBufferUsage.INSTANCE.mask(), true, "Glyph"))) {
            var coverage = MemorySegment.ofArray(new byte[] {0, -1, 75, 75, -128, 64});
            mask.uploadRegion(1, 1, 2, 2, coverage, 4);
            assertThrows(IllegalArgumentException.class, () -> mask.uploadRegion(2, 3, 2, 2, coverage, 4));
            var instance = MemorySegment.ofArray(new float[] {
                    0, 0, 2, 2, 0.25f, 0.25f, 0.75f, 0.75f, 1, 0, 0, 1, 1, 0, 0, 0});
            buffer.upload(instance, 0, 0, 32);
            buffer.upload(instance, 32, 32, 32);
            try (var frame = device.beginFrame()) {
                frame.beginRenderPass(target, GPULoadOp.clear(Color.BLACK), new GPUViewport(0, 0, 2, 2));
                frame.drawInstanced(GPUPipelineKind.GLYPH_QUAD, GPUBlendState.SRC_OVER_PREMULTIPLIED,
                        buffer, 0, 1, 64, mask, GPUFilterMode.LINEAR, null, GPUFilterMode.NEAREST, 0, 0, 0, 0);
                frame.endRenderPass();
                device.submit(frame);
            }
            var read = Objects.requireNonNull(device.queryCapability(GPUReadbackCapability.class));
            var output = new byte[20];
            var bytes = MemorySegment.ofArray(output);
            assertThrows(IllegalArgumentException.class, () -> read.readback(target, bytes, 7));
            read.readback(target, bytes, 12);
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 2; col++) {
                    int i = row * 12 + col * 4;
                    int value = coverage.get(ValueLayout.JAVA_BYTE, row * 4L + col) & 255;
                    assertEquals(0, output[i]);
                    assertEquals(0, output[i + 1]);
                    assertEquals(Color.linearToSRGB8(value / 255f), output[i + 2] & 255, 1);
                    assertEquals(255, output[i + 3] & 255);
                }
            }
            assertEquals(0, bytes.get(ValueLayout.JAVA_INT_UNALIGNED, 8));
        }
    }
}
