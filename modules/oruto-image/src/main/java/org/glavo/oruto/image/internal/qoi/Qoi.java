package org.glavo.oruto.image.internal.qoi;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared wire constants and packed RGBA operations.
@NotNullByDefault
final class Qoi {
    /// ASCII qoif.
    static final int MAGIC = 0x716f6966;
    /// Big-endian header layout.
    static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Big-endian end marker layout.
    static final ValueLayout.OfLong LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Initial opaque black pixel.
    static final int BLACK = 255;

    /// No instances.
    private Qoi() {
    }

    /// Returns the six-bit QOI color index.
    static int hash(int pixel) {
        return ((pixel >>> 24) * 3 + (pixel >>> 16) * 5 + (pixel >>> 8) * 7 + pixel * 11) & 63;
    }

    /// Multiplies an unsigned byte by normalized alpha with nearest rounding.
    static int premultiply(int channel, int alpha) {
        return (channel * alpha + 127) / 255;
    }
}
