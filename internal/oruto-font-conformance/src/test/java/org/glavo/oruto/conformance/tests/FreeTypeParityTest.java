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
    /// The selected component supplies the origin even when the parent stores another bearing.
    @Test void inheritedOrigin() {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        try (var oracle = new FreeTypeParityOracle()) {
            var bytes = org.glavo.oruto.text.tests.SyntheticShapes.inheritedOrigin();
            var face = org.glavo.oruto.font.FontFace.parse(java.lang.foreign.MemorySegment.ofArray(bytes));
            assertEquals('A', org.glavo.oruto.font.DecodedFont.horizontalMetricSource(face, ' '));
            assertEquals(75, face.leftSideBearing(' '));
            var result = oracle.compare("inherited", bytes, List.of()).getFirst();
            assertEquals(0, result.failures(), result.examples()::toString);
        }
    }

    /// Enforces point parity for bundled and explicitly enabled local font corpora.
    @Test void parity() throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        try (var oracle = new FreeTypeParityOracle()) {
            int failures = 0, sizes = 0;
            for (var name : FontCorpus.BUNDLED) {
                for (var result : oracle.compare(name, FontCorpus.read(name), List.of())) {
                    System.out.println(result);
                    failures += result.failures();
                    for (var row : result.coverage()) {
                        if (row.ppem() != 32) continue;
                        assertEquals(0, row.maxDelta(), row::toString);
                        assertEquals(0, row.topDelta(), row::toString);
                        assertEquals(0, row.baselineDelta(), row::toString);
                    }
                    for (var row : result.nativeCoverage()) {
                        sizes++;
                        assertTrue(row.glyphs() > row.fallbacks());
                        assertEquals(0, row.different(), row::toString);
                        assertTrue(row.maxCoordDelta() <= 1f / 32 && row.maxBoundsDelta() <= 1f / 32);
                        assertEquals(0, row.fittedPeak(), row::toString);
                        assertEquals(0, row.maxDelta(), row::toString);
                        assertEquals(0, row.lcdMaxDelta(), row::toString);
                        // Two components with missing CALL operands and their two composite parents.
                        if (name.equals("NotoSansMongolian-Regular.ttf")) assertEquals(4, row.fallbacks());
                    }
                }
            }
            assertTrue(sizes >= 6);
            assertEquals(0, failures);
            for (var path : FontCorpus.external()) {
                var bytes = FontCorpus.read(path);
                var results = new java.util.ArrayList<>(oracle.compare(path, bytes, List.of()));
                for (var probe : FontCorpus.probes(org.glavo.oruto.font.FontFace.parse(java.lang.foreign.MemorySegment.ofArray(bytes)))) {
                    results.addAll(oracle.compare(path + " " + probe, bytes, probe));
                }
                for (var result : results) {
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
