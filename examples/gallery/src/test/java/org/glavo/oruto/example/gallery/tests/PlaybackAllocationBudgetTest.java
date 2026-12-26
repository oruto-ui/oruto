package org.glavo.oruto.example.gallery.tests;

import org.jetbrains.annotations.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

/// Isolates live heap measurements from Gradle and JUnit.
@NotNullByDefault
@EnabledOnOs(OS.WINDOWS)
final class PlaybackAllocationBudgetTest {
    /// Measures 100 frames after 20 warm-up frames in the real packaged application.
    @Test void playback(@TempDir Path directory) throws Exception {
        var log = directory.resolve("playback.log");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                "-Doruto.profilePlayback=true", "-XX:InitialHeapSize=16m", "-XX:MinHeapFreeRatio=15",
                "-XX:MaxHeapFreeRatio=35", "-XX:G1PeriodicGCInterval=15000", "-jar",
                System.getProperty("oruto.galleryJar"), "--platform=win32", "--backend=d3d11", "--smoke")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        try {
            boolean exited = process.waitFor(120, TimeUnit.SECONDS);
            String output = Files.readString(log);
            assertTrue(exited, output);
            assertEquals(0, process.exitValue(), output);
            var budget = output.lines().filter(line -> line.startsWith("budget ")).findFirst().orElseThrow().split(" ");
            long bytes = Long.parseLong(budget[1]);
            assertTrue(bytes > 0 && bytes < 100 * 32768, output);
            assertTrue(Long.parseLong(budget[2]) < 30 * 1024 * 1024, output);
        } finally {
            process.destroyForcibly();
        }
    }
}
