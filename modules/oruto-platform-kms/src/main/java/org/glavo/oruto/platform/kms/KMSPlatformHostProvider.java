package org.glavo.oruto.platform.kms;

import org.glavo.oruto.platform.kms.internal.KMSPlatformHost;
import org.glavo.oruto.spi.host.*;
import java.util.Map;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Direct Linux and FreeBSD console host, ranked below desktop sessions.
@NotNullByDefault
public final class KMSPlatformHostProvider implements PlatformHostProvider {
    /// Service loader entry point.
    public KMSPlatformHostProvider() {}
    /// Command-line identifier.
    @Override public String id() { return "kms"; }
    /// Native display host.
    @Override public PlatformHostKind kind() { return PlatformHostKind.NATIVE; }
    /// Defers to active XDG sessions.
    @Override public int priority() { return 40; }
    /// Probes the platform and card nodes without claiming a display.
    @Override public boolean isAvailable() { return !HostEnvironmentInfo.isAndroidEnvironment() && KMSPlatformHost.available(); }
    /// An explicit connector takes precedence over the environment.
    @Override public PlatformHost create(@Unmodifiable Map<String, String> options) {
        return new KMSPlatformHost(options.getOrDefault("connector", System.getenv("ORUTO_KMS_CONNECTOR")));
    }
}
