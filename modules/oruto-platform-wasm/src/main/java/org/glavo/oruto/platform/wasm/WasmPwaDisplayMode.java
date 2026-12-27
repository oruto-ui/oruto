package org.glavo.oruto.platform.wasm;

import org.jetbrains.annotations.NotNullByDefault;

/// Browser display mode reported for a WebAssembly Progressive Web App.
@NotNullByDefault
@SuppressWarnings("exports")
public enum WasmPwaDisplayMode {
    /// Standard browser tab or window with full browser chrome.
    BROWSER,
    /// Standalone-like window retaining minimal navigation controls.
    MINIMAL_UI,
    /// App window without browser address bar or navigation chrome.
    STANDALONE,
    /// Fullscreen presentation occupying the entire display.
    FULLSCREEN,
    /// Desktop window with title bar area extended via Window Controls Overlay.
    WINDOW_CONTROLS_OVERLAY
}
