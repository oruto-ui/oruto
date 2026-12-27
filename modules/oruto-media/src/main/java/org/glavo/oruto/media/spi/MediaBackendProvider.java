package org.glavo.oruto.media.spi;

import org.glavo.oruto.media.*;
import org.glavo.oruto.spi.external.ExternalSurfaceChannel;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Discoverable factory for independent media sessions.
@SuppressWarnings("exports")
@NotNullByDefault
public interface MediaBackendProvider {
    /// Stable lowercase identifier for explicit selection.
    String id();

    /// Higher values win automatic selection.
    int priority();

    /// Features offered by this provider.
    MediaCapabilities capabilities();

    /// Whether this provider can run with the given host, possibly headless.
    boolean isAvailable(@Nullable PlatformHost host);

    /// Returns a provider whose source probes reflect this host's capabilities.
    default MediaBackendProvider forHost(@Nullable PlatformHost host) { return this; }

    /// Whether this provider accepts the source type.
    default boolean supportsSource(MediaSource source) { return true; }

    /// Creates a session using the initial preferences and a borrowed video output channel.
    MediaEngine create(MediaPlayerConfig config, ExternalSurfaceChannel channel,
                       MediaEngineCallbacks callbacks, @Nullable PlatformHost host);
}
