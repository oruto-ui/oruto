package org.glavo.oruto.widgets.tests;

import org.glavo.oruto.text.FontFallbackChain;
import org.jetbrains.annotations.NotNullByDefault;

/// Exposes the shared parity font fixture to Fluent 2 test packages.
@NotNullByDefault
public final class Fluent2TestFonts {
    /// Utility class only.
    private Fluent2TestFonts() {}

    /// Returns the deterministic in-memory font fallback chain.
    public static FontFallbackChain chain() {
        return TestFonts.chain();
    }
}
