package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;

/// GraalVM Web Image driver probing CSS `color-gamut` and `dynamic-range` media queries.
@NotNullByDefault
final class WasmDisplayBrowserDriver implements WasmDisplayBinding.Driver {
    /// Creates a browser color-gamut and HDR media-query driver.
    WasmDisplayBrowserDriver() {}

    /// Samples current gamut and dynamic range.
    @Override public WasmDisplayBinding.ColorSnapshot readColor() {
        return toSnapshot(readMedia());
    }

    /// Subscribes to gamut and dynamic-range media query changes with an `AbortController`.
    @Override public Runnable subscribe(Consumer<WasmDisplayBinding.ColorSnapshot> onChange) {
        var detach = watchMedia(snapshot -> onChange.accept(toSnapshot(snapshot)));
        return () -> detach.invoke();
    }

    /// Converts a JS color probe payload into a validated snapshot.
    private static WasmDisplayBinding.ColorSnapshot toSnapshot(JSObject obj) {
        String gamut = obj.get("colorGamut", String.class);
        String range = obj.get("dynamicRange", String.class);
        float headroom = obj.get("hdrHeadroom", Float.class);
        return WasmDisplayBinding.interpret(gamut, range, headroom);
    }

    /// Reads `color-gamut`, `dynamic-range`, and optional `screen.highDynamicRangeHeadroom`.
    @JS("""
            const match = q => typeof matchMedia === "function" && matchMedia(q).matches;
            const rec2020 = match("(color-gamut: rec2020)");
            const p3 = match("(color-gamut: p3)");
            const hdr = match("(dynamic-range: high)");
            const raw = typeof window !== "undefined" && typeof window.screen?.highDynamicRangeHeadroom === "number"
                && Number.isFinite(window.screen.highDynamicRangeHeadroom) && window.screen.highDynamicRangeHeadroom >= 1
                ? window.screen.highDynamicRangeHeadroom : 0;
            return {
                colorGamut: rec2020 ? "rec2020" : p3 ? "p3" : "srgb",
                dynamicRange: hdr ? "high" : "standard",
                hdrHeadroom: hdr ? Math.max(1.5, raw || 2.0) : 1.0
            };
            """)
    private static native JSObject readMedia();

    /// Watches gamut and dynamic-range media queries until aborted.
    @JS(args = {"onChange"}, value = """
            if (typeof matchMedia !== "function") return () => {};
            const controller = new AbortController();
            const options = {signal: controller.signal};
            const rec2020 = matchMedia("(color-gamut: rec2020)");
            const p3 = matchMedia("(color-gamut: p3)");
            const hdr = matchMedia("(dynamic-range: high)");
            const emit = () => {
                const raw = typeof window !== "undefined" && typeof window.screen?.highDynamicRangeHeadroom === "number"
                    && Number.isFinite(window.screen.highDynamicRangeHeadroom) && window.screen.highDynamicRangeHeadroom >= 1
                    ? window.screen.highDynamicRangeHeadroom : 0;
                onChange({
                    colorGamut: rec2020.matches ? "rec2020" : p3.matches ? "p3" : "srgb",
                    dynamicRange: hdr.matches ? "high" : "standard",
                    hdrHeadroom: hdr.matches ? Math.max(1.5, raw || 2.0) : 1.0
                });
            };
            for (const query of [rec2020, p3, hdr]) {
                query.addEventListener("change", emit, options);
            }
            return () => controller.abort();
            """)
    private static native JSObject watchMedia(Consumer<JSObject> onChange);
}
