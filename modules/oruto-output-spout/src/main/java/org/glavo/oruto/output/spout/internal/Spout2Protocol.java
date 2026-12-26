package org.glavo.oruto.output.spout.internal;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.nio.ByteOrder;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/// Platform-independent Spout2 wire records.
@NotNullByDefault
public final class Spout2Protocol {
    /// Discovery mappings and their locks.
    public static final String SENDER_NAMES_MAP = "SpoutSenderNames", SENDER_NAMES_MUTEX = "SpoutSenderNames_mutex",
            ACTIVE_SENDER_MAP = "ActiveSenderName", ACTIVE_SENDER_MUTEX = "ActiveSenderName_mutex";
    /// Fixed field widths and default registry capacity.
    public static final int MAX_NAME_LENGTH = 256, DEFAULT_MAX_SENDERS = 64, SHARED_TEXTURE_INFO_BYTES = 280;
    /// The wire format always uses little-endian DWORDs.
    private static final ValueLayout.OfInt WORD = ValueLayout.JAVA_INT_UNALIGNED.withOrder(ByteOrder.LITTLE_ENDIAN);

    /// Static codec.
    private Spout2Protocol() {}
    /// Sender metadata lock.
    public static String senderInfoMutexName(String name) { return name + "_mutex"; }
    /// Shared texture lock.
    public static String accessMutexName(String name) { return name + "_SpoutAccessMutex"; }
    /// Frame notification semaphore.
    public static String frameCountSemaphoreName(String name) { return name + "_Count_Semaphore"; }

    /// Rejects ambiguous or truncated object names.
    public static void validateSenderName(String name) {
        if (name.isBlank() || name.indexOf(0) >= 0 || name.contains("\\") || name.contains("/")
                || name.getBytes(UTF_8).length >= MAX_NAME_LENGTH || !UTF_8.newEncoder().canEncode(name)
                || accessMutexName(name).length() > 260
                || name.equals(SENDER_NAMES_MAP) || name.equals(ACTIVE_SENDER_MAP))
            throw new IllegalArgumentException("Invalid Spout2 sender name");
    }

    /// One NUL-terminated slot, with no partial UTF-8 sequence.
    private static void write(MemorySegment dst, long offset, String text) {
        var bytes = text.getBytes(UTF_8);
        int n = Math.min(255, bytes.length);
        while (n > 0 && n < bytes.length && (bytes[n] & 0xc0) == 0x80) n--;
        var slot = dst.asSlice(offset, MAX_NAME_LENGTH).fill((byte) 0);
        MemorySegment.copy(bytes, 0, slot, ValueLayout.JAVA_BYTE, 0, n);
    }

    /// Bounds reads to the current slot even for malformed peer data.
    private static String read(MemorySegment src, long offset) {
        var slot = src.asSlice(offset, MAX_NAME_LENGTH);
        int n = 0;
        while (n < MAX_NAME_LENGTH && slot.get(ValueLayout.JAVA_BYTE, n) != 0) n++;
        return new String(slot.asSlice(0, n).toArray(ValueLayout.JAVA_BYTE), UTF_8);
    }

    /// Low 32 bits of the legacy handle followed by image and sender metadata.
    @NotNullByDefault
    public record SharedTextureInfo(int shareHandle, int width, int height, int dxgiFormat,
                                    int usage, String description, int partnerId) {}

    /// Packs the 280-byte sender record.
    public static void writeSharedTextureInfo(MemorySegment dst, SharedTextureInfo info) {
        dst = dst.asSlice(0, SHARED_TEXTURE_INFO_BYTES);
        dst.set(WORD, 0, info.shareHandle);
        dst.set(WORD, 4, info.width);
        dst.set(WORD, 8, info.height);
        dst.set(WORD, 12, info.dxgiFormat);
        dst.set(WORD, 16, info.usage);
        write(dst, 20, info.description);
        dst.set(WORD, 276, info.partnerId);
    }

    /// Reads the sender record.
    public static SharedTextureInfo readSharedTextureInfo(MemorySegment src) {
        return new SharedTextureInfo(src.get(WORD, 0), src.get(WORD, 4), src.get(WORD, 8),
                src.get(WORD, 12), src.get(WORD, 16), read(src, 20), src.get(WORD, 276));
    }

    /// Returns occupied slots in discovery order.
    public static @Unmodifiable List<String> listSenders(MemorySegment table) {
        var names = new ArrayList<String>();
        for (long i = 0; i <= table.byteSize() - MAX_NAME_LENGTH; i += MAX_NAME_LENGTH) {
            if (table.get(ValueLayout.JAVA_BYTE, i) != 0) names.add(read(table, i));
        }
        return List.copyOf(names);
    }

    /// Inserts once, even in a sparse registry.
    public static boolean registerSender(MemorySegment table, String name) {
        validateSenderName(name);
        long first = -1;
        for (long i = 0; i <= table.byteSize() - MAX_NAME_LENGTH; i += MAX_NAME_LENGTH) {
            if (table.get(ValueLayout.JAVA_BYTE, i) == 0) {
                if (first < 0) first = i;
            } else if (name.equals(read(table, i))) return true;
        }
        if (first < 0) return false;
        write(table, first, name);
        return true;
    }

    /// Clears the matching slot.
    public static boolean unregisterSender(MemorySegment table, String name) {
        validateSenderName(name);
        for (long i = 0; i <= table.byteSize() - MAX_NAME_LENGTH; i += MAX_NAME_LENGTH) {
            if (name.equals(read(table, i))) {
                table.asSlice(i, MAX_NAME_LENGTH).fill((byte) 0);
                return true;
            }
        }
        return false;
    }

    /// Selects the active sender or clears the selection.
    public static void writeActiveSender(MemorySegment dst, @Nullable String name) {
        if (name != null) validateSenderName(name);
        write(dst, 0, name == null ? "" : name);
    }
    /// Returns null for an empty selection.
    public static @Nullable String readActiveSender(MemorySegment src) {
        var name = read(src, 0);
        return name.isEmpty() ? null : name;
    }
}
