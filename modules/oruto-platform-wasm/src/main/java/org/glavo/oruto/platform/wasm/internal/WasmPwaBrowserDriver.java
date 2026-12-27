package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.glavo.oruto.platform.wasm.WasmPwaDisplayMode;
import org.glavo.oruto.platform.wasm.WasmPwaState;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;

/// GraalVM Web Image driver talking to the `window.__orutoPwa` bootstrap bridge.
@NotNullByDefault
final class WasmPwaBrowserDriver implements WasmPwaBinding.Driver {
    /// Creates a driver that degrades gracefully when `window.__orutoPwa` is absent.
    WasmPwaBrowserDriver() {}

    /// Reads and converts the current bridge snapshot.
    @Override public WasmPwaState readState() {
        return toState(readBridgeState());
    }

    /// Subscribes to bridge notifications and returns an idempotent detach action.
    @Override public Runnable subscribe(Consumer<WasmPwaState> onChange) {
        var detach = subscribeBridge(snapshot -> onChange.accept(toState(snapshot)));
        return () -> detach.invoke();
    }

    /// Delegates install prompt handling to `window.__orutoPwa`.
    @Override public void promptInstall(Consumer<Boolean> outcome) {
        promptBridge(() -> outcome.accept(Boolean.TRUE), () -> outcome.accept(Boolean.FALSE));
    }

    /// Delegates Service Worker activation and reload to `window.__orutoPwa`.
    @Override public void applyUpdate() {
        applyUpdateBridge();
    }

    /// Maps a JS snapshot object into an immutable [WasmPwaState].
    private static WasmPwaState toState(JSObject snapshot) {
        String mode = snapshot.get("displayMode", String.class);
        boolean install = Boolean.TRUE.equals(snapshot.get("installAvailable", Boolean.class));
        boolean update = Boolean.TRUE.equals(snapshot.get("updateAvailable", Boolean.class));
        boolean offline = Boolean.TRUE.equals(snapshot.get("offline", Boolean.class));
        return new WasmPwaState(parseDisplayMode(mode), install, update, offline);
    }

    /// Maps CSS `display-mode` strings to [WasmPwaDisplayMode].
    private static WasmPwaDisplayMode parseDisplayMode(String mode) {
        return switch (mode) {
            case "window-controls-overlay" -> WasmPwaDisplayMode.WINDOW_CONTROLS_OVERLAY;
            case "fullscreen" -> WasmPwaDisplayMode.FULLSCREEN;
            case "standalone" -> WasmPwaDisplayMode.STANDALONE;
            case "minimal-ui" -> WasmPwaDisplayMode.MINIMAL_UI;
            default -> WasmPwaDisplayMode.BROWSER;
        };
    }

    /// Returns the bootstrap snapshot or default values when the bridge is absent.
    @JS("""
            const bridge = globalThis.__orutoPwa;
            if (bridge && typeof bridge.state === "function") {
                const s = bridge.state();
                return {
                    displayMode: typeof s?.displayMode === "string" ? s.displayMode : "browser",
                    installAvailable: Boolean(s?.installAvailable),
                    updateAvailable: Boolean(s?.updateAvailable),
                    offline: Boolean(s?.offline)
                };
            }
            return {displayMode: "browser", installAvailable: false, updateAvailable: false, offline: false};
            """)
    private static native JSObject readBridgeState();

    /// Registers a state listener on `globalThis.__orutoPwa` when present.
    @JS(args = {"onChange"}, value = """
            const bridge = globalThis.__orutoPwa;
            if (bridge && typeof bridge.subscribe === "function") {
                const detach = bridge.subscribe(s => onChange({
                    displayMode: typeof s?.displayMode === "string" ? s.displayMode : "browser",
                    installAvailable: Boolean(s?.installAvailable),
                    updateAvailable: Boolean(s?.updateAvailable),
                    offline: Boolean(s?.offline)
                }));
                if (typeof detach === "function") return detach;
            }
            return () => {};
            """)
    private static native JSObject subscribeBridge(Consumer<JSObject> onChange);

    /// Triggers the deferred install prompt or immediately calls `dismissed` when unavailable.
    @JS(args = {"accepted", "dismissed"}, value = """
            const bridge = globalThis.__orutoPwa;
            if (bridge && typeof bridge.promptInstall === "function") {
                bridge.promptInstall(ok => {
                    if (ok) accepted();
                    else dismissed();
                });
            } else {
                dismissed();
            }
            """)
    private static native void promptBridge(Runnable accepted, Runnable dismissed);

    /// Asks the bootstrap bridge to promote the waiting Service Worker and reload.
    @JS("""
            const bridge = globalThis.__orutoPwa;
            if (bridge && typeof bridge.applyUpdate === "function") {
                bridge.applyUpdate();
            }
            """)
    private static native void applyUpdateBridge();
}
