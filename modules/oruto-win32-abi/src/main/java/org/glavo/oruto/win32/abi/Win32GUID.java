package org.glavo.oruto.win32.abi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.ByteOrder;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNullByDefault;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED;
import static java.lang.foreign.ValueLayout.JAVA_LONG_UNALIGNED;
import static java.lang.foreign.ValueLayout.JAVA_SHORT_UNALIGNED;

/// Mixed-endian Windows GUID / COM IID encoder and decoder shared across Win32 FFM bindings.
@NotNullByDefault
public final class Win32GUID {
    /// Byte size of a Windows {@code GUID} struct.
    public static final long BYTE_SIZE = 16L;

    /// Byte layout of a Windows {@code GUID} struct (little-endian {@code Data1/Data2/Data3}, big-endian {@code Data4}).
    private static final ByteOrder LE = ByteOrder.LITTLE_ENDIAN;

    /// Shared {@code IUnknown} interface identifier ({@code 00000000-0000-0000-C000-000000000046}).
    public static final MemorySegment IID_IUNKNOWN =
            encode(Arena.global(), "00000000-0000-0000-c000-000000000046");

    /// Static helpers only.
    private Win32GUID() {}

    /// Encodes {@code uuid} into a 16-byte mixed-endian {@code GUID} segment allocated from {@code arena}.
    public static MemorySegment encode(Arena arena, UUID uuid) {
        Objects.requireNonNull(arena, "arena");
        Objects.requireNonNull(uuid, "uuid");
        var data = arena.allocate(BYTE_SIZE, 8L);
        write(data, uuid);
        return data;
    }

    /// Parses canonical GUID text and encodes it into a 16-byte segment allocated from {@code arena}.
    public static MemorySegment encode(Arena arena, String text) {
        return encode(arena, UUID.fromString(Objects.requireNonNull(text, "text")));
    }

    /// Parses canonical GUID text and encodes it into an auto-managed 16-byte segment.
    public static MemorySegment encode(String text) {
        return encode(Arena.ofAuto(), text);
    }

    /// Encodes explicit Windows {@code GUID} fields into a 16-byte segment allocated from {@code arena}.
    public static MemorySegment encode(
            Arena arena, int data1, int data2, int data3,
            int b0, int b1, int b2, int b3, int b4, int b5, int b6, int b7) {
        Objects.requireNonNull(arena, "arena");
        var seg = arena.allocate(BYTE_SIZE, 8L);
        seg.set(JAVA_INT_UNALIGNED.withOrder(LE), 0L, data1);
        seg.set(JAVA_SHORT_UNALIGNED.withOrder(LE), 4L, (short) data2);
        seg.set(JAVA_SHORT_UNALIGNED.withOrder(LE), 6L, (short) data3);
        seg.set(JAVA_BYTE, 8L, (byte) b0);
        seg.set(JAVA_BYTE, 9L, (byte) b1);
        seg.set(JAVA_BYTE, 10L, (byte) b2);
        seg.set(JAVA_BYTE, 11L, (byte) b3);
        seg.set(JAVA_BYTE, 12L, (byte) b4);
        seg.set(JAVA_BYTE, 13L, (byte) b5);
        seg.set(JAVA_BYTE, 14L, (byte) b6);
        seg.set(JAVA_BYTE, 15L, (byte) b7);
        return seg;
    }

    /// Encodes explicit Windows {@code GUID} fields into a 16-byte Java array.
    public static byte[] encodeBytes(int data1, int data2, int data3, int... data4) {
        if (data4.length != 8) {
            throw new IllegalArgumentException("GUID Data4 must contain exactly 8 bytes, got " + data4.length);
        }
        var bytes = new byte[(int) BYTE_SIZE];
        var seg = MemorySegment.ofArray(bytes);
        seg.set(JAVA_INT_UNALIGNED.withOrder(LE), 0L, data1);
        seg.set(JAVA_SHORT_UNALIGNED.withOrder(LE), 4L, (short) data2);
        seg.set(JAVA_SHORT_UNALIGNED.withOrder(LE), 6L, (short) data3);
        for (int i = 0; i < 8; i++) {
            bytes[8 + i] = (byte) data4[i];
        }
        return bytes;
    }

    /// Writes {@code uuid} in Windows mixed-endian layout starting at offset {@code 0} of {@code destination}.
    public static void write(MemorySegment destination, UUID uuid) {
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(uuid, "uuid");
        long high = uuid.getMostSignificantBits();
        destination.set(JAVA_INT_UNALIGNED.withOrder(LE), 0L, (int) (high >>> 32));
        destination.set(JAVA_SHORT_UNALIGNED.withOrder(LE), 4L, (short) (high >>> 16));
        destination.set(JAVA_SHORT_UNALIGNED.withOrder(LE), 6L, (short) high);
        destination.set(JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN), 8L, uuid.getLeastSignificantBits());
    }

    /// Decodes a 16-byte mixed-endian Windows {@code GUID} into a {@link UUID}.
    public static UUID decode(MemorySegment guid) {
        Objects.requireNonNull(guid, "guid");
        long d1 = Integer.toUnsignedLong(guid.get(JAVA_INT_UNALIGNED.withOrder(LE), 0L));
        long d2 = Short.toUnsignedLong(guid.get(JAVA_SHORT_UNALIGNED.withOrder(LE), 4L));
        long d3 = Short.toUnsignedLong(guid.get(JAVA_SHORT_UNALIGNED.withOrder(LE), 6L));
        long high = (d1 << 32) | (d2 << 16) | d3;
        long low = guid.get(JAVA_LONG_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN), 8L);
        return new UUID(high, low);
    }

    /// Returns whether the first 16 bytes of {@code a} and {@code b} represent the same {@code GUID}.
    public static boolean matches(MemorySegment a, MemorySegment b) {
        return MemorySegment.mismatch(a, 0L, BYTE_SIZE, b, 0L, BYTE_SIZE) == -1L;
    }
}
