package org.glavo.oruto.audio.spi;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceLoader;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Registry discovering [AudioBackendProvider] instances via [ServiceLoader] or explicit AOT registration.
@NotNullByDefault
public final class AudioBackendRegistry {
    /// Canonical provider order: descending priority, then ascending id.
    private static final Comparator<AudioBackendProvider> ORDER =
            Comparator.comparingInt(AudioBackendProvider::priority).reversed()
                    .thenComparing(AudioBackendProvider::id);

    /// Explicitly registered providers overriding discovered ones with the same id.
    private static final Map<String, AudioBackendProvider> EXPLICIT = new LinkedHashMap<>();

    /// Static utility class.
    private AudioBackendRegistry() {}

    /// Registers or replaces an explicit provider for AOT-friendly or test wiring.
    public static synchronized void register(AudioBackendProvider provider) {
        Objects.requireNonNull(provider, "provider");
        EXPLICIT.put(provider.id(), provider);
    }

    /// Removes a previously registered explicit provider by id.
    public static synchronized void unregister(String id) {
        Objects.requireNonNull(id, "id");
        EXPLICIT.remove(id);
    }

    /// Returns all known providers sorted by descending priority and ascending id.
    public static synchronized @Unmodifiable List<AudioBackendProvider> providers() {
        var merged = new LinkedHashMap<String, AudioBackendProvider>();
        for (AudioBackendProvider provider : ServiceLoader.load(AudioBackendProvider.class)) {
            merged.putIfAbsent(provider.id(), provider);
        }
        merged.putAll(EXPLICIT);
        var list = new ArrayList<>(merged.values());
        list.sort(ORDER);
        return List.copyOf(list);
    }

    /// Selects the requested available provider, or the highest-priority available provider when `preferredId` is `null`.
    public static @Nullable AudioBackendProvider select(@Nullable String preferredId) {
        var all = providers();
        if (preferredId != null) {
            for (AudioBackendProvider provider : all) {
                if (provider.id().equals(preferredId) && provider.isAvailable()) {
                    return provider;
                }
            }
            return null;
        }
        for (AudioBackendProvider provider : all) {
            if (provider.isAvailable()) {
                return provider;
            }
        }
        return null;
    }
}
