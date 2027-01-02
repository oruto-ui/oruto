package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.graalvm.webimage.api.JSString;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// GraalVM Web Image driver observing `window.location`, `hashchange`, `popstate`, and `visibilitychange`.
@NotNullByDefault
final class WasmActivationBrowserDriver implements WasmActivationBinding.Driver {
    /// Returns the current `window.location.href` string, or {@code null} when unavailable.
    @Override
    public @Nullable String currentLocation() {
        @Nullable JSString href = readHref();
        return href == null ? null : href.asString();
    }

    /// Returns whether the document is currently visible (`!document.hidden`).
    @Override
    public boolean isVisible() {
        return readVisible();
    }

    /// Subscribes to `hashchange`, `popstate`, and `visibilitychange` events.
    @Override
    public Runnable subscribe(Consumer<String> onURI, Consumer<Boolean> onVisibility) {
        JSObject cancel = attach(
                () -> {
                    @Nullable String href = currentLocation();
                    if (href != null) onURI.accept(href);
                },
                () -> onVisibility.accept(readVisible()));
        return cancel::invoke;
    }

    /// Reads `window.location.href`.
    @JS("return typeof window !== 'undefined' && window.location ? window.location.href : null;")
    private static native @Nullable JSString readHref();

    /// Reads `!document.hidden`.
    @JS.Coerce
    @JS("return typeof document === 'undefined' ? true : !document.hidden;")
    private static native boolean readVisible();

    /// Registers DOM listeners and returns a detach closure.
    @JS(args = {"onURL", "onVis"}, value = """
            const urlHandler = () => onURL();
            const visHandler = () => onVis();
            window.addEventListener("hashchange", urlHandler);
            window.addEventListener("popstate", urlHandler);
            document.addEventListener("visibilitychange", visHandler);
            return () => {
                window.removeEventListener("hashchange", urlHandler);
                window.removeEventListener("popstate", urlHandler);
                document.removeEventListener("visibilitychange", visHandler);
            };
            """)
    private static native JSObject attach(Runnable onURL, Runnable onVis);
}
