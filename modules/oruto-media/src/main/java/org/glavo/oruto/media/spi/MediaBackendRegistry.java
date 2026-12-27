package org.glavo.oruto.media.spi;

import org.glavo.oruto.media.MediaPlayerConfig;
import org.glavo.oruto.spi.host.PlatformHost;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;

/// Stateless backend discovery and host-specific selection.
@SuppressWarnings("exports")
@NotNullByDefault
public final class MediaBackendRegistry {
    /// No instances.
    private MediaBackendRegistry() {}

    /// All installed providers in descending priority, with ties ordered by identifier.
    public static @Unmodifiable List<MediaBackendProvider> discover() {
        return ServiceLoader.load(MediaBackendProvider.class).stream()
                .map(ServiceLoader.Provider::get)
                .sorted(Comparator.comparingInt(MediaBackendProvider::priority).reversed()
                        .thenComparing(MediaBackendProvider::id))
                .toList();
    }

    /// Installed providers usable on this host, in selection order.
    public static @Unmodifiable List<MediaBackendProvider> available(@Nullable PlatformHost host) {
        return discover().stream().filter(provider -> provider.isAvailable(host))
                .map(provider -> provider.forHost(host)).toList();
    }

    /// Selects an available explicit, preferred or automatic provider in that order.
    /// An unavailable explicit choice never falls back to another provider.
    public static @Nullable MediaBackendProvider select(MediaPlayerConfig config, @Nullable PlatformHost host) {
        @Nullable var explicit = config.explicitProvider();
        if (explicit != null) return explicit.isAvailable(host) ? explicit.forHost(host) : null;
        @Nullable var preferred = config.preferredBackendId();
        for (var provider : discover()) {
            if ((preferred == null || preferred.equals(provider.id())) && provider.isAvailable(host)) {
                return provider.forHost(host);
            }
        }
        return null;
    }
}
