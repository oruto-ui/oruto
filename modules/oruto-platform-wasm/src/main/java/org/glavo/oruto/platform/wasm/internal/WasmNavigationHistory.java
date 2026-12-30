package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.glavo.oruto.spi.host.NavigationHistoryCapability;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// GraalVM Web Image adapter for same-origin {@code window.history} and {@code popstate} events.
@NotNullByDefault
public final class WasmNavigationHistory implements NavigationHistoryCapability {
    /// Active {@code popstate} detachment handle.
    private @Nullable JSObject detach;
    /// Optional listener notified on browser Back/Forward navigation.
    private @Nullable Consumer<String> listener;

    /// Creates a browser history adapter.
    public WasmNavigationHistory() {}

    /// Returns the current relative location (`pathname + search + hash`).
    @Override
    public String currentLocation() {
        String raw = readLocation();
        return raw == null || raw.isEmpty() ? "/" : raw;
    }

    /// Pushes a sanitized same-origin relative location.
    @Override
    public void pushLocation(String location) {
        String safe = NavigationHistoryCapability.sanitizeRelativeLocation(location);
        pushState(safe);
    }

    /// Replaces the current history entry with a sanitized same-origin relative location.
    @Override
    public void replaceLocation(String location) {
        String safe = NavigationHistoryCapability.sanitizeRelativeLocation(location);
        replaceState(safe);
    }

    /// Installs or clears the browser {@code popstate} listener.
    @Override
    public void setLocationListener(@Nullable Consumer<String> listener) {
        if (detach != null) {
            detach.invoke();
            detach = null;
        }
        this.listener = listener;
        if (listener != null) {
            detach = watchPopstate(raw -> {
                if (this.listener == null || raw == null) return;
                try {
                    this.listener.accept(NavigationHistoryCapability.sanitizeRelativeLocation(raw));
                } catch (IllegalArgumentException ignored) {
                    // Ignore unsafe external URLs.
                }
            });
        }
    }

    /// Reads the relative browser URL path, query, and hash.
    @JS("""
            if (typeof window === "undefined" || !window.location) return "/";
            return (window.location.pathname || "/") + (window.location.search || "") + (window.location.hash || "");
            """)
    private static native @Nullable String readLocation();

    /// Invokes {@code window.history.pushState}.
    @JS(args = {"loc"}, value = """
            if (typeof window !== "undefined" && window.history && typeof window.history.pushState === "function") {
                window.history.pushState(null, "", loc);
            }
            """)
    private static native void pushState(String loc);

    /// Invokes {@code window.history.replaceState}.
    @JS(args = {"loc"}, value = """
            if (typeof window !== "undefined" && window.history && typeof window.history.replaceState === "function") {
                window.history.replaceState(null, "", loc);
            }
            """)
    private static native void replaceState(String loc);

    /// Subscribes to {@code popstate} and returns an unsubscribe closure.
    @JS(args = {"onPop"}, value = """
            if (typeof window === "undefined" || typeof window.addEventListener !== "function") return () => {};
            const handler = () => onPop((window.location.pathname || "/") + (window.location.search || "") + (window.location.hash || ""));
            window.addEventListener("popstate", handler);
            return () => window.removeEventListener("popstate", handler);
            """)
    private static native JSObject watchPopstate(Consumer<@Nullable String> onPop);
}
