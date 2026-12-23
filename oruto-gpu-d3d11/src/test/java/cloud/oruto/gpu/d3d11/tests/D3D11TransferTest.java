package cloud.oruto.gpu.d3d11.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.gpu.d3d11.D3D11GpuHal;
import cloud.oruto.spi.gpu.*;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Covers raw atlas and transfer paths independently of scene lowering.
@NotNullByDefault
class D3D11TransferTest {
    /// Stages a subrect with row padding, draws tinted glyph coverage and reads padded BGRA.
    @Test void glyphCoverageAndPaddedRows() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        int uploads = GpuTextureUsage.COPY_DST.mask() | GpuTextureUsage.SAMPLED.mask();
        int attachment = GpuTextureUsage.RENDER_TARGET.mask() | GpuTextureUsage.COPY_SRC.mask();
        try (var device = D3D11GpuHal.createWarp();
             var mask = device.createTexture(new GpuTextureDescriptor(4, 4, GpuTextureFormat.R8_UNORM, uploads, "Mask"));
             var target = device.createTexture(new GpuTextureDescriptor(2, 2, GpuTextureFormat.BGRA8_UNORM, attachment, "Target"));
             var buffer = device.createBuffer(new GpuBufferDescriptor(64, GpuBufferUsage.INSTANCE.mask(), true, "Glyph"))) {
            var coverage = MemorySegment.ofArray(new byte[] {0, -1, 75, 75, -128, 64});
            mask.uploadRegion(1, 1, 2, 2, coverage, 4);
            assertThrows(IllegalArgumentException.class, () -> mask.uploadRegion(2, 3, 2, 2, coverage, 4));
            var instance = MemorySegment.ofArray(new float[] {
                    0, 0, 2, 2, 0.25f, 0.25f, 0.75f, 0.75f, 1, 0, 0, 1, 1, 0, 0, 0});
            buffer.upload(instance, 0, 0, 32);
            buffer.upload(instance, 32, 32, 32);
            try (var frame = device.beginFrame()) {
                frame.beginRenderPass(target, GpuLoadOp.clear(Color.BLACK), new GpuViewport(0, 0, 2, 2));
                frame.drawInstanced(GpuPipelineKind.GLYPH_QUAD, GpuBlendState.SRC_OVER_PREMULTIPLIED,
                        buffer, 0, 1, 64, mask, GpuFilterMode.LINEAR, null, GpuFilterMode.NEAREST, 0, 0, 0, 0);
                frame.endRenderPass();
                device.submit(frame);
            }
            var read = Objects.requireNonNull(device.queryCapability(GpuReadbackCapability.class));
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
                    assertEquals(Color.linearToSrgb8(value / 255f), output[i + 2] & 255, 1);
                    assertEquals(255, output[i + 3] & 255);
                }
            }
            assertEquals(0, bytes.get(ValueLayout.JAVA_INT_UNALIGNED, 8));
        }
    }
}
