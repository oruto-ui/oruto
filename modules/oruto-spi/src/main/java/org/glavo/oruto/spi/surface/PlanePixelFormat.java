package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Pixel formats supported by display-controller and compositor hardware planes.
@NotNullByDefault
public enum PlanePixelFormat {
    /// 32-bit RGB with ignored high byte (`XR24`, little-endian B-G-R-X).
    XRGB8888(fourCC('X', 'R', '2', '4'), false, false),
    /// 32-bit ARGB with alpha channel (`AR24`, little-endian B-G-R-A).
    ARGB8888(fourCC('A', 'R', '2', '4'), true, false),
    /// 32-bit BGR with ignored high byte (`XB24`, little-endian R-G-B-X).
    XBGR8888(fourCC('X', 'B', '2', '4'), false, false),
    /// 32-bit ABGR with alpha channel (`AB24`, little-endian R-G-B-A).
    ABGR8888(fourCC('A', 'B', '2', '4'), true, false),
    /// 32-bit 10-bit-per-channel ABGR (`AB30`).
    ABGR2101010(fourCC('A', 'B', '3', '0'), true, false),
    /// 64-bit IEEE 754 binary16 RGBA (`AB4H`).
    RGBA16F(fourCC('A', 'B', '4', 'H'), true, false),
    /// 8-bit 4:2:0 semi-planar YUV (`NV12`: full-res Y plane + interleaved half-res UV plane).
    NV12(fourCC('N', 'V', '1', '2'), false, true),
    /// 10-bit-in-16-bit 4:2:0 semi-planar YUV (`P010`: full-res Y plane + interleaved half-res UV plane).
    P010(fourCC('P', '0', '1', '0'), false, true);

    /// Standard little-endian DRM fourcc identifier.
    private final int drmFourCC;
    /// Whether this format carries an alpha channel.
    private final boolean hasAlpha;
    /// Whether this format stores luma and chroma in separate planes.
    private final boolean planarYUV;

    /// Associates DRM fourcc and layout properties with a plane pixel format.
    PlanePixelFormat(int drmFourCC, boolean hasAlpha, boolean planarYUV) {
        this.drmFourCC = drmFourCC;
        this.hasAlpha = hasAlpha;
        this.planarYUV = planarYUV;
    }

    /// Standard little-endian DRM fourcc code.
    public int drmFourCC() {
        return drmFourCC;
    }

    /// Whether this format contains an explicit alpha channel.
    public boolean hasAlpha() {
        return hasAlpha;
    }

    /// Whether this format uses semi-planar YUV storage (`NV12` or `P010`).
    public boolean isPlanarYUV() {
        return planarYUV;
    }

    /// Minimum bytes per luma or pixel sample on the primary plane.
    public int primaryBytesPerPixel() {
        return switch (this) {
            case NV12 -> 1;
            case P010 -> 2;
            case RGBA16F -> 8;
            default -> 4;
        };
    }

    /// Number of memory planes required by this format.
    public int planeCount() {
        return planarYUV ? 2 : 1;
    }

    /// Maps a little-endian DRM fourcc integer to its corresponding format, or {@code null} if unsupported.
    public static @Nullable PlanePixelFormat fromDRMFourCC(int fourCC) {
        for (var format : values()) {
            if (format.drmFourCC == fourCC) {
                return format;
            }
        }
        return null;
    }

    /// Encodes four ASCII characters into a little-endian DRM fourcc code.
    private static int fourCC(char a, char b, char c, char d) {
        return (a & 0xFF) | ((b & 0xFF) << 8) | ((c & 0xFF) << 16) | ((d & 0xFF) << 24);
    }
}
