package org.glavo.oruto.example.gallery.tests;

import org.jetbrains.annotations.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Exercises the packaged Studio on a virtual CPU surface.
@NotNullByDefault
final class StudioI18nSwitchTest {
    /// Checks the whole language round trip in a single mounted window.
    @Test void switchLanguages(@TempDir Path directory) throws Exception {
        verify(directory, "zh", "CN", "zh-CN", true);
        verify(directory, "ar", "EG", "ar", false);
        verify(directory, "mn", "CN", "mn-Mong", false);
        verify(directory, "de", "DE", "en", false);
    }

    /// Runs with a display locale independent of the build machine.
    private static void verify(Path directory, String language, String region, String expected,
                               boolean fullRoundTrip) throws Exception {
        var log = directory.resolve(language + ".log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Duser.language.display=" + language, "-Duser.country.display=" + region,
                "-Doruto.i18nSmoke=" + (fullRoundTrip ? "true" : "auto"), "--enable-native-access=ALL-UNNAMED", "-jar",
                System.getProperty("oruto.galleryJar"), "--platform=headless", "--backend=cpu", "--smoke")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS));
            var output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
            assertTrue(output.contains("Automatic language " + expected), output);
            if (fullRoundTrip) {
                assertEquals(java.util.List.of("en LTR", "zh-CN LTR", "ja LTR", "ar RTL", "mn-Mong LTR", "en LTR"),
                        output.lines().filter(line -> line.startsWith("Verified language "))
                                .map(line -> line.substring("Verified language ".length())).toList());
            }
        } finally {
            process.destroyForcibly();
        }
    }
}
