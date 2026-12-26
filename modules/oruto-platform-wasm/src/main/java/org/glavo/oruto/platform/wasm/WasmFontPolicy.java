package org.glavo.oruto.platform.wasm;

import org.jetbrains.annotations.NotNullByDefault;

/// Sources a browser application may use for automatic font selection and fallback.
/// Files explicitly chosen by the user are independent of system font enumeration.
@NotNullByDefault
public enum WasmFontPolicy {
    /// Wait for local font permission and a readable system face before mounting the application.
    SYSTEM_REQUIRED,
    /// Prefer accessible system faces and fall back to application resources without prompting.
    SYSTEM_PREFERRED,
    /// Use application resources without checking or requesting local font permission.
    BUNDLED_ONLY;

    /// Whether the host may check for local font access and enumerate system faces.
    public boolean allowsSystemFonts() {
        return this != BUNDLED_ONLY;
    }

    /// Whether the distribution provides font files for startup or missing glyphs.
    public boolean allowsBundledFonts() {
        return this != SYSTEM_REQUIRED;
    }
}
