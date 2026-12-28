package org.glavo.oruto.conformance.tests;

import java.io.IOException;
import java.util.List;
import org.glavo.oruto.conformance.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Native reference comparisons for all bundled faces.
@NotNullByDefault
final class FreeTypeParityTest {
    /// Enforces point parity for bundled and explicitly enabled local font corpora.
    @Test void parity() throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        try (var oracle = new FreeTypeParityOracle()) {
            int failures = 0, sizes = 0;
            for (var name : FontCorpus.BUNDLED) {
                for (var result : oracle.compare(name, FontCorpus.read(name), List.of())) {
                    System.out.println(result);
                    failures += result.failures();
                    for (var row : result.nativeCoverage()) {
                        sizes++;
                        assertTrue(row.glyphs() > row.fallbacks());
                        assertEquals(0, row.different(), row::toString);
                        assertTrue(row.maxCoordDelta() <= 1f / 32 && row.maxBoundsDelta() <= 1f / 32);
                        assertTrue(row.mse() <= 16 && row.lcdMse() <= 32, row::toString);
                        // Two components with missing CALL operands and their two composite parents.
                        if (name.equals("NotoSansMongolian-Regular.ttf")) assertEquals(4, row.fallbacks());
                    }
                }
            }
            assertTrue(sizes >= 6);
            assertEquals(0, failures);
            for (var path : FontCorpus.external()) {
                for (var result : oracle.compare(path, FontCorpus.read(path), List.of())) {
                    System.out.println(result);
                    for (var row : result.nativeCoverage()) {
                        if (!result.compact()) assertEquals(0, row.different(), () -> path + " " + row);
                        assertTrue(Double.isFinite(row.mse()) && Double.isFinite(row.lcdMse()));
                    }
                }
            }
        }
    }
}
