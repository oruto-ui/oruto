package cloud.oruto.platform.win32;

import cloud.oruto.spi.host.*;
import java.lang.foreign.ValueLayout;
import java.util.Map;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Discovers the Windows backend without resolving native symbols.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Win32PlatformHostProvider implements PlatformHostProvider {
    /// Service loader entry point.
    public Win32PlatformHostProvider() {}

    /// Stable command-line identifier.
    @Override public String id() { return "win32"; }

    /// Advertised backend family.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }

    /// Standard native priority.
    @Override public int priority() { return 100; }

    /// Checks compatibility before opening any device or window.
    @Override public boolean isAvailable() {
        return System.getProperty("os.name", "").startsWith("Windows")
                && (ValueLayout.ADDRESS.byteSize() == 4 || ValueLayout.ADDRESS.byteSize() == 8)
                && !Thread.currentThread().isVirtual()
                && !"Services".equalsIgnoreCase(System.getenv("SESSIONNAME"))
                && System.getenv("SSH_CONNECTION") == null
                && System.getenv("SSH_CLIENT") == null;
    }

    /// Creates a message loop on the calling platform thread.
    @Override public PlatformHost create(@Unmodifiable Map<String, String> options) {
        return new Win32PlatformHost();
    }
}
