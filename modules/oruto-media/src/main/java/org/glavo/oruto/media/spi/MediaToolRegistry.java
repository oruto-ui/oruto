package org.glavo.oruto.media.spi;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Thread-safe discovery and explicit AOT-friendly registration for {@link MediaToolProvider} implementations.
@NotNullByDefault
public final class MediaToolRegistry {
    /// Deterministic ordering: descending priority, then ascending identifier.
    private static final Comparator<MediaToolProvider> ORDER =
            Comparator.comparingInt(MediaToolProvider::priority).reversed()
                    .thenComparing(MediaToolProvider::id);

    /// Explicitly registered providers overriding or supplementing {@link ServiceLoader} discovery.
    private static final Map<String, MediaToolProvider> REGISTERED = new LinkedHashMap<>();

    /// Static registry only.
    private MediaToolRegistry() {}

    /// Registers or replaces an explicit provider by its {@link MediaToolProvider#id()}.
    public static void register(MediaToolProvider provider) {
        Objects.requireNonNull(provider, "provider");
        synchronized (REGISTERED) {
            REGISTERED.put(provider.id(), provider);
        }
    }

    /// Removes all explicitly registered providers without affecting {@link ServiceLoader} providers.
    public static void clearRegistered() {
        synchronized (REGISTERED) {
            REGISTERED.clear();
        }
    }

    /// Returns all discovered and explicitly registered providers sorted by priority and identifier.
    /// Explicitly registered providers override {@link ServiceLoader} entries with the same {@link MediaToolProvider#id()}.
    public static @Unmodifiable List<MediaToolProvider> discover() {
        var merged = new LinkedHashMap<String, MediaToolProvider>();
        for (var loaderProvider : ServiceLoader.load(MediaToolProvider.class).stream()
                .map(ServiceLoader.Provider::get).toList()) {
            merged.put(loaderProvider.id(), loaderProvider);
        }
        synchronized (REGISTERED) {
            merged.putAll(REGISTERED);
        }
        return merged.values().stream().sorted(ORDER).toList();
    }

    /// Returns all currently available providers in priority order.
    public static @Unmodifiable List<MediaToolProvider> available() {
        return discover().stream()
                .filter(p -> p.probeAvailability().available())
                .toList();
    }

    /// Selects the highest-priority available provider, or {@code null} when none is usable.
    public static @Nullable MediaToolProvider selectBest() {
        var providers = available();
        return providers.isEmpty() ? null : providers.getFirst();
    }

    /// Selects the provider matching {@code id}, or {@code null} when missing.
    public static @Nullable MediaToolProvider select(String id) {
        Objects.requireNonNull(id, "id");
        for (var provider : discover()) {
            if (provider.id().equals(id)) return provider;
        }
        return null;
    }
}
