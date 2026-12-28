package org.glavo.oruto.conformance.tests;

import java.io.IOException;
import org.glavo.oruto.conformance.FontConsistencySweep;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Verifies consistent valid-input results across parsing and layout entry points.
@NotNullByDefault
final class FontConsistencyTest {
    /// Runs even when native libraries are unavailable.
    @Test void consistent() throws IOException {
        var result = FontConsistencySweep.run();
        assertTrue(result.glyphs() >= result.iterations());
        System.out.println(result);
    }
}
