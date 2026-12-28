package org.glavo.oruto.conformance.tests;

import java.io.IOException;
import java.nio.ByteBuffer;
import org.glavo.oruto.font.TableTag;
import java.util.List;
import org.glavo.oruto.conformance.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Native reference comparisons for all bundled faces.
@NotNullByDefault
final class FreeTypeParityTest {
    /// One cubic ends one design unit from its start. The other returns to it exactly.
    private static byte[] compactCurves(boolean stems) {
        var cff = ByteBuffer.allocate(64);
        // Header, name, CharStrings offset, empty strings and global subroutines.
        for (int value : new int[]{1, 0, 4, 1, 0, 1, 1, 1, 2, 'A', 0, 1, 1, 1, 3, 160, 17, 0, 0, 0, 0})
            cff.put((byte) value);
        // .notdef, an optional horizontal stem, then two move/curve pairs.
        for (int value : new int[]{0, 2, 1, 1, 2, stems ? 26 : 23, 14})
            cff.put((byte) value);
        if (stems) cff.put((byte) 139).put((byte) 189).put((byte) 1);
        for (int value : new int[]{
                139, 139, 21, 119, 219, 239, 139, 60, 59, 8,
                238, 139, 21, 119, 219, 239, 139, 59, 59, 8, 14})
            cff.put((byte) value);
        var sfnt = ByteBuffer.allocate(384);
        sfnt.putInt(0x4f54544f).putShort((short) 6).putShort((short) 64).putShort((short) 2).putShort((short) 32);
        String[] tags = {"CFF ", "cmap", "head", "hhea", "hmtx", "maxp"};
        var tables = new ByteBuffer[]{cff.flip(), ByteBuffer.allocate(40), ByteBuffer.allocate(54),
                ByteBuffer.allocate(36), ByteBuffer.allocate(6), ByteBuffer.allocate(6)};
        tables[1].putInt(1).putInt(0x3000a).putInt(12).putInt(12 << 16).putInt(28)
                .putInt(0).putInt(1).putInt('A').putInt('A').putInt(1);
        tables[2].putInt(0x10000).putInt(12, 0x5f0f3cf5).putShort(18, (short) 1000)
                .putShort(36, (short) -20).putShort(40, (short) 180).putShort(42, (short) 80);
        tables[3].putInt(0x10000).putShort((short) 800).putShort((short) -200).putShort(34, (short) 1);
        tables[4].putInt(500 << 16).putShort((short) -20);
        tables[5].putInt(0x5000).putShort((short) 2);
        int offset = 12 + 16 * tables.length;
        for (int i = 0; i < tables.length; i++) {
            int length = tables[i].limit();
            sfnt.putInt(TableTag.of(tags[i]).value()).putInt(0).putInt(offset).putInt(length);
            sfnt.put(offset, tables[i].array(), 0, length);
            offset += (length + 3) & ~3;
        }
        return sfnt.array();
    }

    /// Compares cubic controls and both kinds of closure directly with the native point array.
    @Test void compactDeviceGrid() {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        try (var oracle = new FreeTypeParityOracle()) {
            var result = oracle.compare("compact", compactCurves(true), List.of()).getFirst();
            assertTrue(result.compact());
            checkCompactLight(result);
            checkCompactLight(oracle.compare("stemless", compactCurves(false), List.of()).getFirst());
            assertEquals(6, result.nativeCoverage().size());
            for (var row : result.nativeCoverage()) {
                assertEquals(1, row.glyphs());
                assertEquals(0, row.topology(), row::toString);
                assertEquals(0, row.maxCoordDelta(), row::toString);
                assertEquals(0, row.maxBoundsDelta(), row::toString);
                assertEquals(0, row.maxDelta(), row::toString);
                assertEquals(0, row.lcdMaxDelta(), row::toString);
            }
        }
    }

    /// Both explicit and raster light requests must agree with the native LIGHT target.
    private static void checkCompactLight(FontParityReport result) {
        assertEquals(4, result.coverage().size());
        for (var row : result.coverage()) {
            if (row.ppem() == 32) continue;
            assertEquals(1, row.glyphs());
            assertEquals(0, row.compactDifferences(), row::toString);
            assertEquals(0, row.maxDelta(), row::toString);
            assertEquals(0, row.topDelta(), row::toString);
            assertEquals(0, row.baselineDelta(), row::toString);
        }
    }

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
                var collection = org.glavo.oruto.font.FontCollection.parse(java.lang.foreign.MemorySegment.ofArray(bytes));
                var probes = new java.util.LinkedHashSet<List<org.glavo.oruto.font.VariationSetting>>();
                for (int i = 0; i < collection.faceCount(); i++) {
                    probes.addAll(FontCorpus.probes(collection.face(i)));
                }
                for (var probe : probes) {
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
