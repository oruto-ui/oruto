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
        return new SystemAppearance(dark ? ColorScheme.DARK : ColorScheme.LIGHT, highContrast, reducedMotion);
    }

    /// Samples current color-scheme, contrast, forced-colors, and reduced-motion queries.
    @JS("""
            const match = q => typeof matchMedia === "function" && matchMedia(q).matches;
            return {
                dark: match("(prefers-color-scheme: dark)"),
                highContrast: match("(prefers-contrast: more)") || match("(forced-colors: active)"),
                reducedMotion: match("(prefers-reduced-motion: reduce)")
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
            const emit = () => onChange({
                dark: dark.matches,
                highContrast: contrast.matches || forced.matches,
                reducedMotion: reduced.matches
            });
            for (const query of [dark, contrast, forced, reduced]) {
                query.addEventListener("change", emit, options);
            }
            return () => controller.abort();
            """)
    private static native JSObject watchMedia(Consumer<JSObject> onChange);
}
