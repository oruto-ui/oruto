package org.glavo.oruto.image.qoi.internal;

import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.jetbrains.annotations.NotNullByDefault;

/// Shared wire constants and packed RGBA operations.
@NotNullByDefault
public final class QOI {
    /// ASCII qoif.
    public static final int MAGIC = 0x716f6966;
    /// Big-endian header layout.
    public static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Big-endian end marker layout.
    public static final ValueLayout.OfLong LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Initial opaque black pixel.
    public static final int BLACK = 255;

    /// No instances.
    private QOI() {
    }

    /// Returns the six-bit QOI color index.
    public static int hash(int pixel) {
        return ((pixel >>> 24) * 3 + (pixel >>> 16) * 5 + (pixel >>> 8) * 7 + pixel * 11) & 63;
    }

    /// Multiplies an unsigned byte by normalized alpha with nearest rounding.
    public static int premultiply(int channel, int alpha) {
        return (channel * alpha + 127) / 255;
    }
}
