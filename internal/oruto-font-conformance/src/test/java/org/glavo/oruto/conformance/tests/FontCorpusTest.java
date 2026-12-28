package org.glavo.oruto.conformance.tests;

import java.io.IOException;
import org.glavo.oruto.conformance.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Checks fixture packaging and supported native bundles.
@NotNullByDefault
final class FontCorpusTest {
    /// Missing classifiers may skip native comparisons, broken supported installations must be visible.
    @Test void resources() throws IOException {
        for (var name : FontCorpus.BUNDLED) assertTrue(FontCorpus.read(name).length > 0, name);
        if (Boolean.getBoolean("oruto.conformance.nativeHost")) assertTrue(LwjglOracleSupport.isAvailable());
    }
}
