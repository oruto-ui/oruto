package org.glavo.oruto.platform.wasm;

import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Exposes Progressive Web App install, update, display-mode, and connectivity state on the browser thread.
@SuppressWarnings("exports")
@NotNullByDefault
public interface WasmPwaCapability {
    /// Returns the latest lifecycle snapshot.
    WasmPwaState state();

    /// Replaces the state-change listener invoked on the browser thread when a snapshot changes.
    void setListener(@Nullable Consumer<WasmPwaState> listener);

    /// Requests the deferred browser install prompt and delivers `true` when accepted, or `false` otherwise.
    /// Invokes `outcome` immediately with `false` if installation is unavailable.
    void promptInstall(Consumer<Boolean> outcome);

    /// Activates a waiting Service Worker update and reloads once the new worker takes control.
    /// No-op when no update is waiting.
    void applyUpdate();
}
