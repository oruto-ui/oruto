package org.glavo.oruto.platform.win32.internal;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.platform.win32.internal.Call.*;
import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static java.nio.charset.StandardCharsets.UTF_16LE;

/// Read-only registry key using the original wide-character query API.
@NotNullByDefault
final class Win32Registry implements AutoCloseable {
    /// Key with KEY_QUERY_VALUE access.
    final MemorySegment handle;

    /// Owns an open registry key.
    private Win32Registry(MemorySegment handle) {
        this.handle = handle;
    }

    /// Returns null for missing or inaccessible keys.
    static @Nullable Win32Registry open(int root, String path, Arena arena) {
        var out = arena.allocate(ADDRESS);
        if (RegOpenKeyExW.number(MemorySegment.ofAddress(root), arena.allocateFrom(path, UTF_16LE),
                0, 1, out) != 0) return null;
        return new Win32Registry(out.get(ADDRESS, 0));
    }

    /// Reads a DWORD only if both the type and size match.
    int number(String name, int fallback, Arena arena) {
        var value = arena.allocate(JAVA_INT);
        var type = arena.allocate(JAVA_INT);
        var bytes = arena.allocateFrom(JAVA_INT, 4);
        return RegQueryValueExW.number(handle, arena.allocateFrom(name, UTF_16LE), NULL, type, value, bytes) == 0
                && type.get(JAVA_INT, 0) == 4 && bytes.get(JAVA_INT, 0) == 4 ? value.get(JAVA_INT, 0) : fallback;
    }

    /// Returns a bounded REG_MULTI_SZ snapshot, ignoring changes in size or type.
    @Nullable MemorySegment strings(MemorySegment name, Arena arena) {
        var bytes = arena.allocate(JAVA_INT);
        var type = arena.allocate(JAVA_INT);
        if (RegQueryValueExW.number(handle, name, NULL, type, NULL, bytes) != 0 || type.get(JAVA_INT, 0) != 7)
            return null;
        int size = bytes.get(JAVA_INT, 0);
        if (size < 2 || size > 1_048_576 || size % 2 != 0) return null;
        var data = arena.allocate(size, 2);
        return RegQueryValueExW.number(handle, name, NULL, type, data, bytes) == 0
                && type.get(JAVA_INT, 0) == 7 && bytes.get(JAVA_INT, 0) == size ? data : null;
    }

    /// Releases the key.
    @Override public void close() {
        RegCloseKey.number(handle);
    }
}
