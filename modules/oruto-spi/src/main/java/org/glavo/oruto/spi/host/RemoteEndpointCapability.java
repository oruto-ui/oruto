package org.glavo.oruto.spi.host;

import java.net.URI;
import java.nio.file.Path;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional connection information for a remotely presented host.
@SuppressWarnings("exports")
@NotNullByDefault
public interface RemoteEndpointCapability {
    /// Authenticated HTTP endpoint for TCP. Treat this URI as sensitive.
    @Nullable URI endpointUri();

    /// Bound socket file for a Unix domain listener.
    @Nullable Path unixSocketPath();
}
