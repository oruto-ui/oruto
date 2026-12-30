package org.glavo.oruto.conformance.tests;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.glavo.oruto.conformance.FauntletComparer;
import org.glavo.oruto.conformance.FauntletHinting;
import org.glavo.oruto.conformance.FauntletMain;
import org.glavo.oruto.conformance.FauntletOptions;
import org.glavo.oruto.conformance.FontCorpus;
import org.glavo.oruto.conformance.LwjglOracleSupport;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Command-level outline and advance parity tests mirroring upstream fauntlet.
@NotNullByDefault
final class FauntletParityTest {
    /// Strict modes expected to match FreeType exactly across outlines and advances.
    private static final List<FauntletHinting.Mode> STRICT_MODES = List.of(
            FauntletHinting.Mode.NONE,
            new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.NORMAL),
            new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.LIGHT),
            new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.LCD),
            new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.VERTICAL_LCD));

    /// Runs all synthetic font archetypes across fauntlet's full size and variation matrix.
    @Test void syntheticArchetypes() {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        var config = new FauntletOptions.Config(FauntletOptions.DEFAULT_PPEM_SIZES, FauntletOptions.DEFAULT_VAR_COORDS,
                STRICT_MODES, false, false, false, 1);
        var monoConfig = new FauntletOptions.Config(FauntletOptions.DEFAULT_PPEM_SIZES, FauntletOptions.DEFAULT_VAR_COORDS,
                List.of(new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.MONO)),
                false, false, false, 1);
        var errors = new java.util.ArrayList<String>();
        try (var comparer = new FauntletComparer()) {
            for (var entry : List.of(
                    new Named("hintedCff1", FauntletFixtures.hintedCFF1(), false),
                    new Named("variableCff2", FauntletFixtures.variableCFF2(), false),
                    new Named("hintedTrueType", FauntletFixtures.hintedTrueType(false), true),
                    new Named("hintedTrueTypeForceInt", FauntletFixtures.hintedTrueType(true), true),
                    new Named("variableTrueType", FauntletFixtures.variableTrueType(), true),
                    new Named("multiFaceCollection", FauntletFixtures.multiFaceCollection(), true))) {
                var summary = comparer.compare(entry.name, entry.bytes, config, null, null);
                if (!summary.passed() || summary.glyphs() == 0) {
                    errors.add(entry.name + " glyphs=" + summary.glyphs() + " out=" + summary.outlineMismatches()
                            + " adv=" + summary.advanceMismatches() + " err=" + summary.errors() + " " + summary.samples());
                }
                if (entry.trueType) {
                    var mono = comparer.compare(entry.name + "-mono", entry.bytes, monoConfig, null, null);
                    if (!mono.passed()) {
                        errors.add(entry.name + "-mono out=" + mono.outlineMismatches()
                                + " adv=" + mono.advanceMismatches() + " err=" + mono.errors() + " " + mono.samples());
                    }
                }
            }
            var bitmap = comparer.compare("bitmapOnly", FauntletFixtures.bitmapOnly(), config, null, null);
            if (!bitmap.passed() || bitmap.skippedNonScalable() == 0 || bitmap.glyphs() != 0) {
                errors.add("bitmapOnly skip=" + bitmap.skippedNonScalable() + " glyphs=" + bitmap.glyphs() + " " + bitmap.samples());
            }
        }
        assertTrue(errors.isEmpty(), () -> String.join("\n", errors));
    }

    /// Runs all bundled fonts across fauntlet's full size matrix and strict hinting targets.
    @Test void bundledCorpus() throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        var config = new FauntletOptions.Config(FauntletOptions.DEFAULT_PPEM_SIZES, FauntletOptions.DEFAULT_VAR_COORDS,
                STRICT_MODES, false, false, false, 1);
        var errors = new java.util.ArrayList<String>();
        try (var comparer = new FauntletComparer()) {
            for (var name : FontCorpus.BUNDLED) {
                var summary = comparer.compare(name, FontCorpus.read(name), config, null, null);
                if (!summary.passed() || summary.glyphs() == 0) {
                    errors.add(name + " glyphs=" + summary.glyphs() + " out=" + summary.outlineMismatches()
                            + " adv=" + summary.advanceMismatches() + " err=" + summary.errors() + " " + summary.samples());
                }
            }
        }
        assertTrue(errors.isEmpty(), () -> String.join("\n", errors));
    }

    /// Verifies that AUTO(LIGHT) and INTERPRETER(MONO) complete without errors across bundled fonts.
    @Test void autoAndMonoSmoke() throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        var modes = List.of(
                new FauntletHinting.Mode(FauntletHinting.Engine.AUTO, FauntletHinting.Target.LIGHT),
                new FauntletHinting.Mode(FauntletHinting.Engine.INTERPRETER, FauntletHinting.Target.MONO));
        var config = new FauntletOptions.Config(new float[]{12.0f, 16.0f, 24.8f}, FauntletOptions.DEFAULT_VAR_COORDS,
                modes, false, false, false, 1);
        try (var comparer = new FauntletComparer()) {
            for (var name : FontCorpus.BUNDLED) {
                var summary = comparer.compare(name, FontCorpus.read(name), config, null, null);
                assertEquals(0, summary.errors(), () -> name + " errored: " + summary.samples());
                assertTrue(summary.glyphs() > 0, name);
            }
        }
    }

    /// Exercises the CLI entrypoint end-to-end with flags, globs, and invalid option handling.
    @Test void cliEndToEnd(@TempDir Path temp) throws IOException {
        Assumptions.assumeTrue(LwjglOracleSupport.isAvailable());
        Files.write(temp.resolve("sample.ttf"), FauntletFixtures.hintedTrueType(false));
        Files.write(temp.resolve("ignored.cff"), new byte[]{1, 2, 3});
        var outBytes = new ByteArrayOutputStream();
        var errBytes = new ByteArrayOutputStream();
        try (var out = new PrintStream(outBytes, true, StandardCharsets.UTF_8);
             var err = new PrintStream(errBytes, true, StandardCharsets.UTF_8)) {
            int exit = FauntletMain.run(new String[]{
                    "compare-glyphs", "--print-paths", "--print-instances",
                    "--hinting-engine", "interpreter", "--hinting-target", "normal",
                    "--exit-on-fail", temp + "/*.ttf"
            }, out, err);
            assertEquals(0, exit, () -> errBytes.toString(StandardCharsets.UTF_8));
            assertTrue(outBytes.toString(StandardCharsets.UTF_8).contains("sample.ttf"));
            assertTrue(outBytes.toString(StandardCharsets.UTF_8).contains("<size: 24.8"));
            assertEquals("", errBytes.toString(StandardCharsets.UTF_8));
        }
        var warnOut = new ByteArrayOutputStream();
        var warnErr = new ByteArrayOutputStream();
        try (var out = new PrintStream(warnOut, true, StandardCharsets.UTF_8);
             var err = new PrintStream(warnErr, true, StandardCharsets.UTF_8)) {
            assertEquals(0, FauntletMain.run(new String[]{temp.resolve("ignored.cff").toString()}, out, err));
            assertTrue(warnOut.toString(StandardCharsets.UTF_8).contains("warning:"));
            assertEquals(2, FauntletMain.run(new String[]{"--unknown"}, out, err));
        }
    }

    /// Named synthetic fixture record.
    @NotNullByDefault
    private record Named(String name, byte[] bytes, boolean trueType) {}
}
