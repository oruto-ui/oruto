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
    /// Every bundled comparison must pass. External font differences are diagnostic.
    @Test void parity() throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        try (var oracle = new FreeTypeParityOracle()) {
            int failures = 0;
            for (var name : FontCorpus.BUNDLED) {
                for (var result : oracle.compare(name, FontCorpus.read(name), List.of())) {
                    System.out.println(result);
                    failures += result.failures();
                }
            }
            assertEquals(0, failures);
            for (var path : FontCorpus.external()) System.out.println(oracle.compare(path, FontCorpus.read(path), List.of()));
        }
    }
}
