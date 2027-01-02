package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Optional capability controlling mobile/tablet OS status and navigation bar appearance and visibility.
@NotNullByDefault
public interface SystemBarsCapability {
    /// Applies the requested system-bar configuration to the host surface or window.
    void apply(SystemBarsConfig config);

    /// Returns the most recently applied system-bar configuration.
    SystemBarsConfig current();
}
