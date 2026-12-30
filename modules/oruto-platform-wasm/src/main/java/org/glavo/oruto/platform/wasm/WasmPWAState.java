package org.glavo.oruto.platform.wasm;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable lifecycle snapshot of a WebAssembly Progressive Web App.
@NotNullByDefault
public record WasmPWAState(
        WasmPWADisplayMode displayMode,
        boolean installAvailable,
        boolean updateAvailable,
        boolean offline) {
    /// Default state when no PWA bootstrap bridge is present.
    public static final WasmPWAState DEFAULT = new WasmPWAState(WasmPWADisplayMode.BROWSER, false, false, false);

    /// Validates that `displayMode` is non-null.
    public WasmPWAState {
        Objects.requireNonNull(displayMode, "displayMode");
    }
}
