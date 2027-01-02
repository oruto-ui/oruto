package org.glavo.oruto.spi.host;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional host capability delivering OS activation, foreground/background, deep-link, Open-With,
/// and single-instance relaunch events.
@NotNullByDefault
public interface AppActivationCapability {
    /// Installs or clears the activation event listener.
    ///
    /// Installing a non-{@code null} listener immediately drains any cold-start pending events
    /// queued before registration in FIFO order so startup deep links and Open-With files are never lost.
    void setListener(@Nullable Consumer<AppActivationEvent> listener);
}
