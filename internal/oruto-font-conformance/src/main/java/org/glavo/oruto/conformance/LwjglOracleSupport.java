package org.glavo.oruto.conformance;

import org.jetbrains.annotations.NotNullByDefault;
import org.lwjgl.util.freetype.FreeType;
import org.lwjgl.util.harfbuzz.HarfBuzz;

/// Availability of the two independent native references.
@NotNullByDefault
public final class LwjglOracleSupport {
    /// No instances.
    private LwjglOracleSupport() {}

    /// Returns false on unsupported hosts or missing native libraries.
    public static boolean isAvailable() {
        if (!Boolean.getBoolean("oruto.conformance.nativeHost")) return false;
        try {
            return FreeType.getLibrary().address() != 0 && HarfBuzz.hb_version_string() != null;
        } catch (LinkageError unavailable) {
            return false;
        }
    }
}
