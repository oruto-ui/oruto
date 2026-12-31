package org.glavo.oruto.platform.wasm.internal;

import java.util.function.Consumer;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;

/// GraalVM Web Image driver observing CSS appearance and accessibility media queries.
@NotNullByDefault
final class WasmAppearanceBrowserDriver implements WasmAppearanceBinding.Driver {
    /// Creates a browser media-query driver.
    WasmAppearanceBrowserDriver() {}

    /// Reads the current appearance from `window.matchMedia(...)`.
    @Override public SystemAppearance readAppearance() {
        return toAppearance(readMedia());
    }

    /// Registers `change` listeners backed by an `AbortController`.
    @Override public Runnable subscribe(Consumer<SystemAppearance> onChange) {
        var detach = watchMedia(snapshot -> onChange.accept(toAppearance(snapshot)));
        return () -> detach.invoke();
    }

    /// Converts a JS snapshot object into an immutable [SystemAppearance].
    private static SystemAppearance toAppearance(JSObject snapshot) {
        boolean dark = Boolean.TRUE.equals(snapshot.get("dark", Boolean.class));
        boolean highContrast = Boolean.TRUE.equals(snapshot.get("highContrast", Boolean.class));
        boolean reducedMotion = Boolean.TRUE.equals(snapshot.get("reducedMotion", Boolean.class));
        Double rawScale = snapshot.get("textScale", Double.class);
        float textScale = rawScale == null ? 1.0f : SystemAppearance.clampTextScale(rawScale.floatValue());
        return new SystemAppearance(dark ? ColorScheme.DARK : ColorScheme.LIGHT, highContrast, reducedMotion,
                null, textScale, true, false);
    }

    /// Samples current color-scheme, contrast, forced-colors, reduced-motion, and root font-size scale.
    @JS("""
            const match = q => typeof matchMedia === "function" && matchMedia(q).matches;
            const rootSize = typeof getComputedStyle === "function" && typeof document !== "undefined"
                ? parseFloat(getComputedStyle(document.documentElement).fontSize) : 16;
            const textScale = Number.isFinite(rootSize) && rootSize > 0 ? Math.max(0.5, Math.min(4.0, rootSize / 16)) : 1.0;
            return {
                dark: match("(prefers-color-scheme: dark)"),
                highContrast: match("(prefers-contrast: more)") || match("(forced-colors: active)"),
                reducedMotion: match("(prefers-reduced-motion: reduce)"),
                textScale
            };
            """)
    private static native JSObject readMedia();

    /// Subscribes to all appearance media queries with a single abortable controller.
    @JS(args = {"onChange"}, value = """
            if (typeof matchMedia !== "function") return () => {};
            const controller = new AbortController();
            const options = {signal: controller.signal};
            const dark = matchMedia("(prefers-color-scheme: dark)");
            const contrast = matchMedia("(prefers-contrast: more)");
            const forced = matchMedia("(forced-colors: active)");
            const reduced = matchMedia("(prefers-reduced-motion: reduce)");
            const emit = () => {
                const rootSize = typeof getComputedStyle === "function" && typeof document !== "undefined"
                    ? parseFloat(getComputedStyle(document.documentElement).fontSize) : 16;
                const textScale = Number.isFinite(rootSize) && rootSize > 0 ? Math.max(0.5, Math.min(4.0, rootSize / 16)) : 1.0;
                onChange({
                    dark: dark.matches,
                    highContrast: contrast.matches || forced.matches,
                    reducedMotion: reduced.matches,
                    textScale
                });
            };
            for (const query of [dark, contrast, forced, reduced]) {
                query.addEventListener("change", emit, options);
            }
            return () => controller.abort();
            """)
    private static native JSObject watchMedia(Consumer<JSObject> onChange);
}
