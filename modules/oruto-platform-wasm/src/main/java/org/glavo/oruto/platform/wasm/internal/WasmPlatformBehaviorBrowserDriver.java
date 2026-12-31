package org.glavo.oruto.platform.wasm.internal;

import org.glavo.oruto.spi.host.PlatformBehavior;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;

/// GraalVM Web Image driver detecting the browser's host OS via `navigator`.
@NotNullByDefault
final class WasmPlatformBehaviorBrowserDriver implements WasmPlatformBehaviorBinding.Driver {
    /// Creates a browser OS behavior driver.
    WasmPlatformBehaviorBrowserDriver() {}

    /// Maps the normalized browser platform string onto a [PlatformBehavior] preset.
    @Override public PlatformBehavior readBehavior() {
        return PlatformBehavior.forClientPlatform(readPlatform().asString());
    }

    /// Reads the most specific available browser platform hint.
    @JS("""
            if (typeof navigator === "undefined") return "";
            const raw = ((navigator.userAgentData && navigator.userAgentData.platform)
                || navigator.platform || navigator.userAgent || "").toLowerCase();
            if (raw.includes("iphone") || raw.includes("ipad") || raw.includes("ios")) return "ios";
            if (raw.includes("android")) return "android";
            if (raw.includes("mac") || raw.includes("darwin")) return "macos";
            if (raw.includes("win")) return "windows";
            if (raw.includes("linux") || raw.includes("x11") || raw.includes("wayland") || raw.includes("bsd")) return "linux";
            return "";
            """)
    private static native JSString readPlatform();
}
