package org.glavo.oruto.spi;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Provides optional backend services by their public contract.
@SuppressWarnings("exports")
@NotNullByDefault
public interface CapabilityProvider {
    /// Returns the requested service, or null when unsupported.
    default <C> @Nullable C queryCapability(Class<C> capabilityType) {
        return null;
    }
}
