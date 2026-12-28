package org.glavo.oruto.conformance.tests;

import java.io.IOException;
import java.util.List;
import org.glavo.oruto.conformance.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Frozen and live single-run comparisons.
@NotNullByDefault
final class HarfBuzzParityTest {
    /// The curated suite remains executable without any native libraries.
    @Test void frozen() throws IOException {
        verify(HarfBuzzTestsRunner.bundled(false));
        if (!LwjglOracleSupport.isAvailable()) reportExternal(false);
    }

    /// Also checks every position against the bundled HarfBuzz binary.
    @Test void live() throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        verify(HarfBuzzTestsRunner.bundled(true));
        reportExternal(true);
    }

    /// Checks lookup formats, GDEF filtering, variation deltas and syllable reordering.
    @Test void synthetic() {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        var rows = HarfBuzzTestsRunner.synthetic();
        assertTrue(rows.size() >= 50);
        var failures = rows.stream().filter(row -> !row.status().equals("PASS")).toList();
        assertTrue(failures.isEmpty(), failures::toString);
    }

    /// Requires every bundled script and direction to match.
    private static void verify(List<HarfBuzzTestsRunner.Result> rows) {
        assertEquals(57, rows.size());
        for (var row : rows) {
            assertEquals("PASS", row.status(), row::toString);
        }
    }

    /// Summarizes opt-in upstream runs independently of the frozen regression gate.
    private static void reportExternal(boolean live) throws IOException {
        var rows = HarfBuzzTestsRunner.external(live);
        if (!rows.isEmpty()) {
            System.out.println(HarfBuzzTestsRunner.counts(rows, true));
            System.out.println(HarfBuzzTestsRunner.counts(rows, false));
        }
    }

    /// Preserves signed vertical advances, offsets and variation settings.
    @Test void options() {
        var run = ShapeCase.parse("font.ttf;--direction=ttb --variations=wght=550 --features=-kern;U+0041;[gid7=0@2,-4+0,-900]");
        assertEquals(550, run.variations().getFirst().value());
        assertEquals(0, run.features().getFirst().value());
        assertEquals(List.of(new ShapedGlyph(7, 0, 0, -900, 2, -4)), HarfBuzzTestsRunner.expected(run, null));
    }
}
