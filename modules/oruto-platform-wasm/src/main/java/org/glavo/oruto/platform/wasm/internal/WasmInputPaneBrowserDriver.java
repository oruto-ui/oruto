package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// GraalVM Web Image driver observing `window.visualViewport` `resize` and `scroll` events.
@NotNullByDefault
final class WasmInputPaneBrowserDriver implements WasmInputPaneBinding.Driver {
    /// Reads the current `window.visualViewport` snapshot, returning {@code null} when unsupported.
    @Override
    public @Nullable WasmInputPaneBinding.ViewportSnapshot read() {
        if (!hasVisualViewport()) return null;
        return new WasmInputPaneBinding.ViewportSnapshot(
                innerWidth(), innerHeight(),
                visualWidth(), visualHeight(),
                offsetLeft(), offsetTop());
    }

    /// Registers `resize` and `scroll` listeners on `window.visualViewport`.
    @Override
    public Runnable subscribe(Consumer<WasmInputPaneBinding.ViewportSnapshot> onChange) {
        if (!hasVisualViewport()) return () -> {};
        JSObject cancel = attach(() -> {
            @Nullable var snapshot = read();
            if (snapshot != null) onChange.accept(snapshot);
        });
        return cancel::invoke;
    }

    /// Checks whether `window.visualViewport` is exposed by the browser.
    @JS.Coerce
    @JS("return typeof window !== 'undefined' && !!window.visualViewport;")
    private static native boolean hasVisualViewport();

    /// Reads `window.innerWidth`.
    @JS.Coerce
    @JS("return window.innerWidth || 0;")
    private static native float innerWidth();

    /// Reads `window.innerHeight`.
    @JS.Coerce
    @JS("return window.innerHeight || 0;")
    private static native float innerHeight();

    /// Reads `window.visualViewport.width`.
    @JS.Coerce
    @JS("return window.visualViewport ? window.visualViewport.width : (window.innerWidth || 0);")
    private static native float visualWidth();

    /// Reads `window.visualViewport.height`.
    @JS.Coerce
    @JS("return window.visualViewport ? window.visualViewport.height : (window.innerHeight || 0);")
    private static native float visualHeight();

    /// Reads `window.visualViewport.offsetLeft`.
    @JS.Coerce
    @JS("return window.visualViewport ? (window.visualViewport.offsetLeft || 0) : 0;")
    private static native float offsetLeft();

    /// Reads `window.visualViewport.offsetTop`.
    @JS.Coerce
    @JS("return window.visualViewport ? (window.visualViewport.offsetTop || 0) : 0;")
    private static native float offsetTop();

    /// Attaches `resize` and `scroll` listeners to `window.visualViewport` and returns a detach closure.
    @JS(args = {"callback"}, value = """
            const vv = window.visualViewport;
            if (!vv) return () => {};
            const notify = () => callback();
            vv.addEventListener("resize", notify);
            vv.addEventListener("scroll", notify);
            return () => {
                vv.removeEventListener("resize", notify);
                vv.removeEventListener("scroll", notify);
            };
            """)
    private static native JSObject attach(Runnable callback);
}
