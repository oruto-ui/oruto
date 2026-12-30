package org.glavo.oruto.platform.kms.internal;

import java.lang.foreign.MemoryLayout;
import java.lang.foreign.ValueLayout;
import java.nio.ByteOrder;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Platform-dependent open flags and shared DRM read/write request encoding.
@NotNullByDefault
public enum KMSOperatingSystem {
    /// Linux generic ioctl ABI.
    LINUX(0x80000, 0x800),
    /// FreeBSD amd64 and arm64.
    FREEBSD(0x100000, 4);

    /// Close on exec.
    final int cloexec;
    /// Nonblocking mode.
    final int nonblock;

    /// Sets the native descriptor flags.
    KMSOperatingSystem(int cloexec, int nonblock) {
        this.cloexec = cloexec;
        this.nonblock = nonblock;
    }

    /// Only little-endian LP64 hosts support direct BGRX scanout.
    public static @Nullable KMSOperatingSystem current() {
        if (ValueLayout.ADDRESS.byteSize() != 8 || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN) return null;
        return switch (System.getProperty("os.name", "")) {
            case "Linux" -> LINUX;
            case "FreeBSD" -> FREEBSD;
            default -> null;
        };
    }

    /// Both ioctl ABIs encode these small DRM read/write requests identically.
    public long ioctl(int number, MemoryLayout layout) {
        return 0xc0006400L | (layout.byteSize() << 16) | number;
    }
}
