package org.glavo.oruto.image.png.internal;

import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.image.*;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.jetbrains.annotations.NotNullByDefault;

/// PNG wire values and shared sample arithmetic.
@NotNullByDefault
public final class PNG {
    /// Eight-byte file signature.
    public static final long SIGNATURE = 0x89504e470d0a1a0aL;
    /// Unsigned wire fields read as big-endian integers.
    public static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Wire layout for the signature.
    public static final ValueLayout.OfLong LONG = ValueLayout.JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Byte offset of the high byte of a native short.
    public static final int HIGH = ByteOrder.nativeOrder() == ByteOrder.BIG_ENDIAN ? 0 : 1;

    /// Image header.
    public static final int IHDR = 0x49484452;
    /// Palette.
    public static final int PLTE = 0x504c5445;
    /// Transparency.
    public static final int TRNS = 0x74524e53;
    /// Compressed image data.
    public static final int IDAT = 0x49444154;
    /// Stream terminator.
    public static final int IEND = 0x49454e44;
    /// Coding-independent color points.
    public static final int CICP = 0x63494350;
    /// Compressed profile.
    public static final int ICCP = 0x69434350;
    /// Standard RGB intent.
    public static final int SRGB = 0x73524742;
    /// Image gamma.
    public static final int GAMA = 0x67414d41;
    /// Chromaticities.
    public static final int CHRM = 0x6348524d;
    /// Exif payload.
    public static final int EXIF = 0x65584966;
    /// APNG animation control.
    public static final int ACTL = 0x6163544c;
    /// APNG frame control.
    public static final int FCTL = 0x6663544c;
    /// APNG frame data.
    public static final int FDAT = 0x66644154;
    /// Mastering display color volume (PNG Third Edition).
    public static final int MDCV = 0x6d444376;
    /// Content light level information (PNG Third Edition).
    public static final int CLLI = 0x634c4c69;
    /// Physical pixel dimensions.
    public static final int PHYS = 0x70485973;
    /// Uncompressed Latin-1 textual metadata.
    public static final int TEXT = 0x74455874;
    /// Compressed Latin-1 textual metadata.
    public static final int ZTXT = 0x7a545874;
    /// International UTF-8 textual metadata.
    public static final int ITXT = 0x69545874;

    /// APNG dispose op: leave canvas unchanged.
    public static final int DISPOSE_NONE = 0;
    /// APNG dispose op: clear frame region to transparent black.
    public static final int DISPOSE_BACKGROUND = 1;
    /// APNG dispose op: restore previous canvas contents.
    public static final int DISPOSE_PREVIOUS = 2;
    /// APNG blend op: overwrite destination pixels.
    public static final int BLEND_SOURCE = 0;
    /// APNG blend op: Porter-Duff Source-Over.
    public static final int BLEND_OVER = 1;

    /// No instances.
    private PNG() {
    }

    /// Rejects malformed wire data.
    public static void require(boolean valid, String message) {
        if (!valid) {
            throw new CorruptImageException(message);
        }
    }

    /// Stops at chunk and scanline boundaries.
    public static void check(CancellationToken token) {
        if (token.isCancelled()) {
            throw new ImageDecodeCancelledException("PNG operation cancelled");
        }
    }

    /// Predicts a byte from its left, upper and upper-left neighbors.
    public static int predict(int filter, int left, int up, int corner) {
        return switch (filter) {
            case 0 -> 0;
            case 1 -> left;
            case 2 -> up;
            case 3 -> (left + up) >>> 1;
            case 4 -> {
                int a = Math.abs(up - corner);
                int b = Math.abs(left - corner);
                int c = Math.abs(left + up - 2 * corner);
                yield a <= b && a <= c ? left : b <= c ? up : corner;
            }
            default -> throw new CorruptImageException("Invalid PNG filter");
        };
    }
}
