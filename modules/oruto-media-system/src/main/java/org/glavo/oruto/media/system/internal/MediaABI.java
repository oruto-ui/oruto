package org.glavo.oruto.media.system.internal;

import org.glavo.oruto.media.MediaErrorCode;
import org.glavo.oruto.win32.abi.Win32GUID;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;

import static java.lang.foreign.ValueLayout.*;

/// Portable blueprints for the 64-bit media interfaces. No native libraries are loaded here.
@NotNullByDefault
public final class MediaABI {
    /// MF_MEDIA_ENGINE_EVENT_LOADEDMETADATA from mfmediaengine.h.
    public static final int METADATA = 10;
    /// MF_MEDIA_ENGINE_EVENT_FORMATCHANGE.
    public static final int FORMAT_CHANGE = 1000;
    /// Byte offset following GstMiniObject.
    public static final int MESSAGE_TYPE = 64;
    /// Size of GstMapInfo including private padding.
    public static final int MAP_SIZE = 104;

    /// Static ABI utilities.
    private MediaABI() {}

    /// Marshals the three little-endian fields and eight network-order bytes of a Windows GUID via {@link Win32GUID}.
    public static MemorySegment guid(Arena arena, String string) {
        return Win32GUID.encode(arena, string);
    }

    /// Maps MF_MEDIA_ENGINE_ERR values.
    public static MediaErrorCode error(long code) {
        return switch ((int) code) {
            case 1, 2 -> MediaErrorCode.IO_ERROR;
            case 4 -> MediaErrorCode.UNSUPPORTED_FORMAT;
            default -> MediaErrorCode.DECODE_FAILED;
        };
    }

    /// Converts numeric CMTime values to seconds. Indefinite or invalid times remain unknown.
    public static double seconds(MemorySegment time) {
        int flags = time.get(JAVA_INT, 12);
        int scale = time.get(JAVA_INT, 8);
        return (flags & 29) == 1 && scale > 0 ? (double) time.get(JAVA_LONG, 0) / scale : Double.NaN;
    }

    /// Checks mapped RGBA rows against the dimensions of negotiated packed caps.
    public static int pitch(int width, int height, long bytes) {
        if (width <= 0 || height <= 0 || bytes / height < width * 4L || bytes % height != 0) {
            throw new IllegalArgumentException("Invalid RGBA plane");
        }
        return Math.toIntExact(bytes / height);
    }
}
