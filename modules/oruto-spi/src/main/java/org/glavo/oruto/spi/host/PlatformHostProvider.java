package org.glavo.oruto.spi.host;

import java.util.Map;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

/// Discovery metadata. Selection and fallback policy belong to the application.
@SuppressWarnings("exports")
@NotNullByDefault
public interface PlatformHostProvider {
    /// Stable lowercase backend identifier.
    String id();

    /// Presentation technology.
    PlatformHostKind kind();

    /// Higher values indicate a stronger preference among compatible providers.
    int priority();

    /// Cheap availability probe safe on unsupported operating systems.
    boolean isAvailable();

    /// Opens a host using backend-specific settings.
    PlatformHost create(@Unmodifiable Map<String, String> options);

    /// Opens a host with its default settings.
    default PlatformHost create() { return create(Map.of()); }
}
