package org.glavo.oruto.audio.system.internal.wasapi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.audio.system.internal.AudioCalls.*;

/// Package-private COM endpoint string and property store readers extracted from {@link WASAPIAudioBackend}.
@NotNullByDefault
@SuppressWarnings("restricted")
final class WASAPIDeviceEnumerator {
    /// Read-only property store mode (`STGM_READ`).
    private static final int STGM_READ = 0;
    /// `VT_LPWSTR` variant tag.
    private static final short VT_LPWSTR = 31;
    /// Size of `PROPVARIANT` on 64-bit Windows.
    private static final long PROPVARIANT_SIZE = 24L;

    private WASAPIDeviceEnumerator() {}

    /// Reads an endpoint's wide-character device id.
    static @Nullable String readDeviceId(MemorySegment device, Arena arena, MemorySegment coTaskMemFree) {
        MemorySegment strPtrOut = arena.allocate(ADDRESS);
        if (callIPP(vtableSlot(device, 5), device, strPtrOut) < 0) {
            return null;
        }
        MemorySegment widePtr = strPtrOut.get(ADDRESS, 0);
        if (widePtr.equals(NULL)) {
            return null;
        }
        try {
            return readWideString(widePtr);
        } finally {
            callVP(coTaskMemFree, widePtr);
        }
    }

    /// Reads `PKEY_Device_FriendlyName` from an endpoint's property store.
    static String readFriendlyName(MemorySegment device, Arena arena, String fallback,
                                   MemorySegment pkeyFriendlyName, MemorySegment propVariantClear) {
        MemorySegment storeOut = arena.allocate(ADDRESS);
        if (callIPIP(vtableSlot(device, 4), device, STGM_READ, storeOut) < 0) {
            return fallback;
        }
        MemorySegment store = storeOut.get(ADDRESS, 0);
        MemorySegment variant = arena.allocate(PROPVARIANT_SIZE, 8);
        try {
            if (callIPPP(vtableSlot(store, 5), store, pkeyFriendlyName, variant) < 0) {
                return fallback;
            }
            if (variant.get(JAVA_SHORT, 0) != VT_LPWSTR) {
                return fallback;
            }
            MemorySegment strPtr = variant.get(ADDRESS, 8);
            return strPtr.equals(NULL) ? fallback : readWideString(strPtr);
        } finally {
            callIP(propVariantClear, variant);
            WASAPIAudioBackend.release(store);
        }
    }

    /// Reads a null-terminated UTF-16LE string from native memory.
    static String readWideString(MemorySegment ptr) {
        MemorySegment view = ptr.reinterpret(4096L);
        int len = 0;
        while (len < 2047 && view.get(JAVA_SHORT_UNALIGNED, len * 2L) != 0) {
            len++;
        }
        byte[] bytes = new byte[len * 2];
        MemorySegment.copy(view, JAVA_BYTE, 0L, bytes, 0, bytes.length);
        return new String(bytes, StandardCharsets.UTF_16LE);
    }

    /// Encodes a null-terminated UTF-16LE string into {@code arena}.
    static MemorySegment utf16(String text, Arena arena) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_16LE);
        MemorySegment seg = arena.allocate(raw.length + 2L, 2);
        MemorySegment.copy(raw, 0, seg, JAVA_BYTE, 0L, raw.length);
        seg.set(JAVA_SHORT, raw.length, (short) 0);
        return seg;
    }
}
