package cloud.oruto.test;

import cloud.oruto.image.PixelBuffer;
import cloud.oruto.image.PixelFormat;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import org.jetbrains.annotations.NotNullByDefault;

/// Compares visible pixel data independently of row padding or backing storage.
@SuppressWarnings("exports")
@NotNullByDefault
public final class GoldenAssert {
    /// Static assertions only.
    private GoldenAssert() {}

    /// Reads channels in native order. Signed half values are ordered around a common zero.
    private static int read(MemorySegment data, long offset, PixelFormat format) {
        if (format.bytesPerPixel() <= 4) return Byte.toUnsignedInt(data.get(ValueLayout.JAVA_BYTE, offset));
        short channel = data.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset);
        if (format == PixelFormat.RGBA16_UNORM) return Short.toUnsignedInt(channel);
        return channel < 0 ? -(channel & 0x7fff) : channel;
    }

    /// Compares matching surfaces in channel steps (ULPs for half floats) and reports the first mismatch.
    public static void assertPixelBufferEquals(PixelBuffer expected, PixelBuffer actual, int maxChannelTolerance) {
        var format = expected.pixelFormat();
        int step = format.bytesPerPixel() <= 4 ? 1 : 2;
        if (maxChannelTolerance < 0 || maxChannelTolerance > (step == 1 ? 255 : 65535)) {
            throw new IllegalArgumentException("Tolerance outside channel range");
        }
        if (expected.width() != actual.width() || expected.height() != actual.height()
                || expected.pixelFormat() != actual.pixelFormat() || expected.alphaMode() != actual.alphaMode()
                || expected.colorSpace() != actual.colorSpace()) {
            throw new AssertionError("Incompatible pixel dimensions, format, alpha mode or color space");
        }
        int channels = format.bytesPerPixel() / step;
        var a = expected.segment();
        var b = actual.segment();
        for (int y = 0; y < expected.height(); y++) {
            long left = expected.rowOffset(y), right = actual.rowOffset(y);
            for (int i = 0; i < expected.width() * channels; i++) {
                int x = read(a, left + i * step, format);
                int z = read(b, right + i * step, format);
                if (Math.abs(x - z) > maxChannelTolerance) {
                    throw new AssertionError("Pixel (" + i / channels + ", " + y + "), channel " + i % channels
                            + " expected " + x + " but was " + z + " with tolerance " + maxChannelTolerance);
                }
            }
        }
    }
}
