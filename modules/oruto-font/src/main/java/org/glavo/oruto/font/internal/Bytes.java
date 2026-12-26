package org.glavo.oruto.font.internal;

import org.glavo.oruto.font.CorruptFontException;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.jetbrains.annotations.NotNullByDefault;

/// Unaligned big-endian reads with explicit, overflow-safe bounds checks.
@NotNullByDefault
public final class Bytes {
    /// Network-order short.
    private static final ValueLayout.OfShort SHORT = ValueLayout.JAVA_SHORT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);
    /// Network-order integer.
    private static final ValueLayout.OfInt INT = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.BIG_ENDIAN);

    /// No instances.
    private Bytes() {
    }

    /// Rejects invalid format invariants.
    public static void require(boolean valid) {
        if (!valid) throw new CorruptFontException("Invalid OpenType record");
    }

    /// Checks an entire range before following a reference.
    public static void range(MemorySegment data, long pos, long length) {
        if (pos < 0 || length < 0 || pos > data.byteSize() - length) {
            throw new CorruptFontException("Invalid font span at " + pos + " of length " + length);
        }
    }

    /// Checked slice for cold table setup.
    public static MemorySegment slice(MemorySegment data, long pos, long length) {
        range(data, pos, length);
        return data.asSlice(pos, length);
    }

    /// Unsigned byte.
    public static int u8(MemorySegment data, long pos) {
        range(data, pos, 1);
        return data.get(ValueLayout.JAVA_BYTE, pos) & 255;
    }

    /// Signed short.
    public static int s16(MemorySegment data, long pos) {
        range(data, pos, 2);
        return data.get(SHORT, pos);
    }

    /// Unsigned short.
    public static int u16(MemorySegment data, long pos) {
        return s16(data, pos) & 65535;
    }

    /// Unsigned 24-bit scalar.
    public static int u24(MemorySegment data, long pos) {
        return u16(data, pos) << 8 | u8(data, pos + 2);
    }

    /// Raw 32-bit word.
    public static int word(MemorySegment data, long pos) {
        range(data, pos, 4);
        return data.get(INT, pos);
    }

    /// Unsigned 32-bit offset or size.
    public static long u32(MemorySegment data, long pos) {
        return Integer.toUnsignedLong(word(data, pos));
    }

    /// Rebases a required relative offset in the layout address space.
    public static int offset(MemorySegment data, int base, long delta) {
        long target = base + delta;
        require(base >= 0 && delta > 0 && target <= Integer.MAX_VALUE);
        range(data, target, 2);
        return (int) target;
    }

    /// Follows a mandatory Offset16 relative to base.
    public static int ref(MemorySegment data, int base, long field) {
        return offset(data, base, u16(data, field));
    }

    /// Validates an index originating in font data.
    public static int index(int i, int count) {
        require(i >= 0 && i < count);
        return i;
    }
}
