package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.lang.foreign.ValueLayout;
import java.util.*;

/// Probes the ABI without linking AppKit.
@NotNullByDefault
@SuppressWarnings("exports")
public final class MacosPlatformHostProvider implements PlatformHostProvider {
    /// Service loader entry point.
    public MacosPlatformHostProvider() {}
    /// Stable command-line identifier.
    @Override public String id() { return "macos"; }
    /// Desktop host.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }
    /// Preferred native platform.
    @Override public int priority() { return 100; }
    /// Checks the current process.
    @Override public boolean isAvailable() {
        return isAvailable(System.getProperty("os.name"), ValueLayout.ADDRESS.byteSize());
    }
    /// Requires the LP64 AppKit ABI.
    public static boolean isAvailable(String name, long bytes) {
        return bytes == 8 && name.toLowerCase(Locale.ROOT).contains("mac");
    }
    /// Requires the process main thread.
    @Override public PlatformHost create(@Unmodifiable Map<String, String> options) { return new MacosPlatformHost(); }
}
