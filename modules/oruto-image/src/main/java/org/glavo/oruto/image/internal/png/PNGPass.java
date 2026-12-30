package org.glavo.oruto.image.internal.png;

import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Sampling lattice and preview footprint for a PNG pass.
@NotNullByDefault
record PNGPass(int x, int y, int dx, int dy, int blockWidth, int blockHeight) {
    /// Ordinary sequential scanlines.
    static final @Unmodifiable List<PNGPass> PLAIN = List.of(new PNGPass(0, 0, 1, 1, 1, 1));
    /// Seven interlaced lattices in wire order.
    static final @Unmodifiable List<PNGPass> ADAM7 = List.of(
            new PNGPass(0, 0, 8, 8, 8, 8),
            new PNGPass(4, 0, 8, 8, 4, 8),
            new PNGPass(0, 4, 4, 8, 4, 4),
            new PNGPass(2, 0, 4, 4, 2, 4),
            new PNGPass(0, 2, 2, 4, 2, 2),
            new PNGPass(1, 0, 2, 2, 1, 2),
            new PNGPass(0, 1, 1, 2, 1, 1));

    /// Number of samples per scanline.
    int width(int width) {
        return Math.ceilDiv(Math.max(0, width - x), dx);
    }

    /// Empty passes contribute no filter bytes.
    int height(PNGMetadata info) {
        return width(info.width) == 0 ? 0 : Math.ceilDiv(Math.max(0, info.height - y), dy);
    }

    /// Packed samples plus one filter byte.
    long rowBytes(PNGMetadata info) {
        return 1 + ((long) width(info.width) * info.bits + 7) / 8;
    }
}
