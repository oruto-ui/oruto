package org.glavo.oruto.platform.wasm;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable lifecycle snapshot of a WebAssembly Progressive Web App.
@NotNullByDefault
@SuppressWarnings("exports")
public record WasmPwaState(
        WasmPwaDisplayMode displayMode,
        boolean installAvailable,
        boolean updateAvailable,
        boolean offline) {
    /// Default state when no PWA bootstrap bridge is present.
    public static final WasmPwaState DEFAULT = new WasmPwaState(WasmPwaDisplayMode.BROWSER, false, false, false);

    /// Validates that `displayMode` is non-null.
    public WasmPwaState {
        Objects.requireNonNull(displayMode, "displayMode");
    }
}
