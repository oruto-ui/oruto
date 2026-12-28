package org.glavo.oruto.image.tests;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.image.AlphaMode;
import org.glavo.oruto.image.GainMapComposer;
import org.glavo.oruto.image.HdrGainMapMetadata;
import org.glavo.oruto.image.PixelBuffer;
import org.glavo.oruto.image.PixelBufferAllocator;
import org.glavo.oruto.image.PixelFormat;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests ISO 21496-1 / UltraHDR gain map composition into extended-linear RGBA16_FLOAT buffers.
@NotNullByDefault
class GainMapComposerTest {
    /// Little-endian binary16 layout matching {@link GainMapComposer}.
    private static final ValueLayout.OfShort HALF_LE = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Reads one binary16 channel from an RGBA16_FLOAT pixel buffer.
    private static float readHalf(PixelBuffer buffer, int x, int y, int channel) {
        long off = buffer.rowOffset(y) + x * 8L + channel * 2L;
        return Float.float16ToFloat(buffer.segment().get(HALF_LE, off));
    }

    /// Target headroom 1.0 reproduces the decoded SDR base exactly, while headroom 4.0 boosts highlights.
    @Test
    void composesFullResolutionAndBoostsHighlights() {
        var meta = HdrGainMapMetadata.sdrBase(2.0f, 2.0f); // max boost = 2^2 = 4x at headroom 4.0.
        try (var base = PixelBuffer.allocateHeap(2, 1, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
             var gain = PixelBuffer.allocateHeap(2, 1, PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB)) {
            // Pixel 0: mid gray (188 -> ~0.5 linear); Pixel 1: white (255 -> 1.0 linear).
            base.segment().set(ValueLayout.JAVA_BYTE, 0, (byte) 188);
            base.segment().set(ValueLayout.JAVA_BYTE, 1, (byte) 188);
            base.segment().set(ValueLayout.JAVA_BYTE, 2, (byte) 188);
            base.segment().set(ValueLayout.JAVA_BYTE, 3, (byte) 255);
            base.segment().set(ValueLayout.JAVA_BYTE, 4, (byte) 255);
            base.segment().set(ValueLayout.JAVA_BYTE, 5, (byte) 255);
            base.segment().set(ValueLayout.JAVA_BYTE, 6, (byte) 255);
            base.segment().set(ValueLayout.JAVA_BYTE, 7, (byte) 255);
            gain.segment().set(ValueLayout.JAVA_BYTE, 0, (byte) 0);
            gain.segment().set(ValueLayout.JAVA_BYTE, 1, (byte) 255);

            float expectedMid = Color.srgb8ToLinear(188);
            try (var sdr = GainMapComposer.compose(base, gain, meta, 1.0f, PixelBufferAllocator.heap());
                 var hdr = GainMapComposer.compose(base, gain, meta, 4.0f, PixelBufferAllocator.heap())) {
                assertEquals(PixelFormat.RGBA16_FLOAT, sdr.pixelFormat());
                assertEquals(ColorSpace.EXTENDED_LINEAR_SRGB, sdr.colorSpace());
                assertEquals(expectedMid, readHalf(sdr, 0, 0, 0), 1e-3f);
                assertEquals(1.0f, readHalf(sdr, 1, 0, 0), 1e-4f);

                assertEquals(expectedMid, readHalf(hdr, 0, 0, 0), 1e-3f);
                assertEquals(4.0f, readHalf(hdr, 1, 0, 0), 1e-3f);
            }
        }
    }

    /// Half-resolution RGB gain maps interpolate smoothly across the base image dimensions.
    @Test
    void bilinearlySamplesLowerResolutionGainMap() {
        var meta = HdrGainMapMetadata.sdrBase(2.0f, 2.0f);
        try (var base = PixelBuffer.allocateHeap(4, 1, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
             var gain = PixelBuffer.allocateHeap(2, 1, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB)) {
            for (int x = 0; x < 4; x++) {
                long off = x * 4L;
                base.segment().set(ValueLayout.JAVA_BYTE, off, (byte) 255);
                base.segment().set(ValueLayout.JAVA_BYTE, off + 1, (byte) 255);
                base.segment().set(ValueLayout.JAVA_BYTE, off + 2, (byte) 255);
                base.segment().set(ValueLayout.JAVA_BYTE, off + 3, (byte) 255);
            }
            // Left texel: 0 gain, right texel: full red gain.
            gain.segment().set(ValueLayout.JAVA_BYTE, 4, (byte) 255);
            try (var hdr = GainMapComposer.compose(base, gain, meta, 4.0f, PixelBufferAllocator.heap())) {
                float r0 = readHalf(hdr, 0, 0, 0);
                float r1 = readHalf(hdr, 1, 0, 0);
                float r2 = readHalf(hdr, 2, 0, 0);
                float r3 = readHalf(hdr, 3, 0, 0);
                assertEquals(1.0f, r0, 1e-3f);
                assertTrue(r1 > r0 && r2 > r1 && r3 >= r2);
                assertEquals(4.0f, r3, 1e-3f);
                assertEquals(1.0f, readHalf(hdr, 3, 0, 1), 1e-3f);
            }
        }
    }

    /// Rejects invalid metadata and sub-unity target headrooms.
    @Test
    void validatesInputs() {
        assertThrows(IllegalArgumentException.class,
                () -> new HdrGainMapMetadata(2f, 1f, 1f, 0f, 0f, 0f, 1f, false));
        assertThrows(IllegalArgumentException.class,
                () -> new HdrGainMapMetadata(0f, 1f, 0f, 0f, 0f, 0f, 1f, false));
        var meta = HdrGainMapMetadata.sdrBase(1f, 1f);
        try (var base = PixelBuffer.allocateHeap(1, 1, PixelFormat.RGBA8_UNORM, AlphaMode.OPAQUE, ColorSpace.SRGB);
             var gain = PixelBuffer.allocateHeap(1, 1, PixelFormat.R8_UNORM, AlphaMode.OPAQUE, ColorSpace.LINEAR_SRGB)) {
            assertThrows(IllegalArgumentException.class,
                    () -> GainMapComposer.compose(base, gain, meta, 0.5f, PixelBufferAllocator.heap()));
        }
    }
}
