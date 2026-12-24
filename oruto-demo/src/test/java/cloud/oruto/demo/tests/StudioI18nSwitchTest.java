package cloud.oruto.demo.tests;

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
        var log = directory.resolve("locale.log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Doruto.i18nSmoke=true", "--enable-native-access=ALL-UNNAMED", "-jar",
                System.getProperty("oruto.demoJar"), "--platform=headless", "--backend=cpu", "--smoke")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS));
            var output = Files.readString(log);
            assertEquals(0, process.exitValue(), output);
            assertEquals(java.util.List.of("en LTR", "zh-CN LTR", "ja LTR", "ar RTL", "en LTR"),
                    output.lines().filter(line -> line.startsWith("Verified language "))
                            .map(line -> line.substring("Verified language ".length())).toList());
        } finally {
            process.destroyForcibly();
        }
    }
}
