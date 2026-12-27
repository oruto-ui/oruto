package org.glavo.oruto.media.spi;

import org.glavo.oruto.media.MediaPlayerConfig;
import org.glavo.oruto.spi.host.HostEnvironmentInfo;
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

    /// Returns the first provider in the selected chain, or null when unavailable.
    public static @Nullable MediaBackendProvider select(MediaPlayerConfig config, @Nullable PlatformHost host) {
        var chain = selectChain(config, host);
        return chain.isEmpty() ? null : chain.getFirst();
    }

    /// Explicit providers and preferred identifiers are strict. Automatic selection keeps all available backends.
    public static @Unmodifiable List<MediaBackendProvider> selectChain(MediaPlayerConfig config,
                                                                      @Nullable PlatformHost host) {
        @Nullable var explicit = config.explicitProvider();
        if (explicit != null) return explicit.isAvailable(host) ? List.of(explicit.forHost(host)) : List.of();
        var providers = available(host);
        @Nullable var selector = config.backendSelector();
        if (selector != null) {
            return selector.select(providers, host, HostEnvironmentInfo.current()).stream()
                    .filter(provider -> provider.isAvailable(host)).map(provider -> provider.forHost(host)).toList();
        }
        if (!config.backendFallbackOrder().isEmpty()) {
            return config.backendFallbackOrder().stream().distinct()
                    .flatMap(id -> providers.stream().filter(p -> id.equals(p.id())).limit(1)).toList();
        }
        @Nullable var preferred = config.preferredBackendId();
        return preferred == null ? providers : providers.stream().filter(p -> preferred.equals(p.id())).limit(1).toList();
    }
}
