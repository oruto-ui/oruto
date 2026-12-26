package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.*;
import java.util.function.Consumer;

/// System power preferences on the platform thread.
@NotNullByDefault
@SuppressWarnings("exports")
public interface SystemPowerCapability {
    /// Returns the latest snapshot or UNKNOWN.
    SystemPowerState currentPowerState();

    /// Installs one observer. Passing null detaches all native power subscriptions.
    void setListener(@Nullable Consumer<SystemPowerState> listener);
}
