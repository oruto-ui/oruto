package org.glavo.oruto.platform.wasm.internal;

import org.graalvm.webimage.api.JS;
import org.jetbrains.annotations.NotNullByDefault;

/// GraalVM Web Image driver launching validated HTTP(S) and `mailto:` URIs.
@NotNullByDefault
final class WasmDesktopLaunchBrowserDriver implements WasmDesktopLaunchBinding.Driver {
    /// Creates a browser external-URI launcher.
    WasmDesktopLaunchBrowserDriver() {}

    /// Opens `mailto:` links via a temporary anchor to avoid leaving an empty tab behind.
    @Override public boolean openExternalUri(String uri) {
        return openUri(uri);
    }

    /// Uses `window.open` with `noopener,noreferrer` for web URLs and an anchor click for `mailto:`.
    @JS.Coerce
    @JS(args = {"uri"}, value = """
            try {
                if (/^mailto:/i.test(uri)) {
                    const link = document.createElement("a");
                    link.href = uri;
                    link.rel = "noopener noreferrer";
                    document.body.append(link);
                    try {
                        link.click();
                    } finally {
                        link.remove();
                    }
                    return true;
                }
                return window.open(uri, "_blank", "noopener,noreferrer") !== null;
            } catch {
                return false;
            }
            """)
    private static native boolean openUri(String uri);
}
