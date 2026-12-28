package org.glavo.oruto.platform.android;

import java.util.Map;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.PlatformHost;
import org.glavo.oruto.spi.host.PlatformHostKind;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Service provider discovering the native Android platform host when an Activity bridge is attached.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AndroidPlatformHostProvider implements PlatformHostProvider {
    /// Service loader entry point.
    public AndroidPlatformHostProvider() {}

    /// Stable backend identifier.
    @Override
    public String id() {
        return "android";
    }

    /// Native presentation backend.
    @Override
    public PlatformHostKind kind() {
        return PlatformHostKind.NATIVE;
    }

    /// Preferred host when running on Android with an attached Activity bridge.
    @Override
    public int priority() {
        return 100;
    }

    /// Checks Android runtime hints and bridge attachment without loading native libraries.
    @Override
    public boolean isAvailable() {
        return HostEnvironmentInfo.isAndroidEnvironment() && AndroidPlatformHost.hasAttachedBridge();
    }

    /// Creates a new [AndroidPlatformHost] bound to the currently attached bridge.
    @Override
    public PlatformHost create(@Unmodifiable Map<String, String> options) {
        @Nullable var bridge = AndroidPlatformHost.attachedBridge();
        if (bridge == null) {
            throw new IllegalStateException("No AndroidHostBridge is attached");
        }
        return new AndroidPlatformHost(bridge);
    }
}
