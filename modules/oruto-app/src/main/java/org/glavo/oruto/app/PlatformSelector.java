package org.glavo.oruto.app;

import org.glavo.oruto.spi.host.HostEnvironmentInfo;
import org.glavo.oruto.spi.host.PlatformHostProvider;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/// Application policy for platform host selection.
@FunctionalInterface
@SuppressWarnings("exports")
@NotNullByDefault
public interface PlatformSelector {
    /// Selects a host given available providers in descending priority order.
    PlatformHostProvider select(@Unmodifiable List<PlatformHostProvider> available, HostEnvironmentInfo env);
}
