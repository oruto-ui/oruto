package org.glavo.oruto.media;

import org.glavo.oruto.media.spi.MediaBackendProvider;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/// Application policy for media backend selection.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface MediaBackendSelector {
    /// Returns providers in opening order, including any fallbacks for unsupported formats.
    @Unmodifiable List<MediaBackendProvider> select(@Unmodifiable List<MediaBackendProvider> available,
                                                   @Nullable PlatformHost host, HostEnvironmentInfo env);
}
