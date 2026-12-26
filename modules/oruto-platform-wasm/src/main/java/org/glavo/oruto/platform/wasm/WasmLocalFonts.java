package org.glavo.oruto.platform.wasm;

import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/// Browser-local font metadata and on-demand access to the corresponding font files.
@NotNullByDefault
public final class WasmLocalFonts {
    /// Static operations only.
    private WasmLocalFonts() {}

    /// Whether the page exposes the Local Font Access API, regardless of permission.
    @JS.Coerce
    @JS("return globalThis.isSecureContext && typeof globalThis.queryLocalFonts === 'function';")
    public static native boolean isSupported();

    /// Lists available faces without reading their files. Set `requestPermission` only during a
    /// user action. Otherwise, enumeration requires a previously granted permission.
    /// The callback runs asynchronously with an empty list if access is unavailable or fails.
    public static void query(boolean requestPermission, Consumer<@Unmodifiable List<Face>> onResult) {
        Objects.requireNonNull(onResult);
        var faces = new ArrayList<Face>();
        enumerate(requestPermission, data -> faces.add(new Face(data)), () -> onResult.accept(List.copyOf(faces)));
    }

    /// A browser-provided face whose file is read only by [#load].
    @NotNullByDefault
    public static final class Face {
        /// Retained FontData handle for deferred reads.
        private final JSObject data;
        /// Family shared by related faces.
        private final String family;
        /// Browser-supplied style name.
        private final String style;
        /// PostScript name identifying this face.
        private final String postScriptName;

        /// Captures the metadata exposed during enumeration.
        private Face(JSObject data) {
            this.data = data;
            family = data.get("family", String.class);
            style = data.get("style", String.class);
            postScriptName = data.get("postscriptName", String.class);
        }

        /// Returns the font family name.
        public String family() { return family; }

        /// Returns the style name as reported by the browser.
        public String style() { return style; }

        /// Returns the PostScript name of this face.
        public String postScriptName() { return postScriptName; }

        /// Reads a fresh, caller-owned copy of the font bytes. Exactly one callback runs
        /// asynchronously on the browser thread.
        public void load(Consumer<byte[]> onLoad, Runnable onError) {
            Objects.requireNonNull(onLoad);
            Objects.requireNonNull(onError);
            WasmResources.read(readFont(data), onLoad, _ -> onError.run());
        }
    }

    /// Keeps the permission request in the initiating event's call stack.
    @JS.Coerce
    @JS(args = {"requestPermission", "add", "done"}, value = """
            const query = async () => {
                if (!globalThis.isSecureContext || typeof globalThis.queryLocalFonts !== "function") return [];
                if (!requestPermission) {
                    const permission = await navigator.permissions.query({name: "local-fonts"});
                    if (permission.state !== "granted") return [];
                }
                return globalThis.queryLocalFonts();
            };
            query().then(fonts => {
                for (const font of fonts) {
                    if (typeof font?.family === "string" && font.family.trim() && typeof font.style === "string"
                            && typeof font.postscriptName === "string" && typeof font.blob === "function") add(font);
                }
                done();
            }, () => done());
            """)
    private static native void enumerate(boolean requestPermission, Consumer<JSObject> add, Runnable done);

    /// Checks for revocation even when the browser retains a previously authorized FontData handle.
    @JS(args = {"data"}, value = """
            return (async () => {
                let permission;
                try {
                    permission = await navigator.permissions.query({name: "local-fonts"});
                } catch {
                    // Browsers without this permission descriptor enforce access on FontData itself.
                }
                if (permission && permission.state !== "granted") {
                    throw new DOMException("Local font access revoked", "NotAllowedError");
                }
                const blob = await data.blob();
                return blob.arrayBuffer();
            })();
            """)
    private static native JSObject readFont(JSObject data);
}
