package org.glavo.oruto.media.ffmpeg.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.glavo.oruto.base.CancellationSource;
import org.glavo.oruto.base.OperationCancelledException;
import org.glavo.oruto.media.ffmpeg.internal.BoundedTailBuffer;
import org.glavo.oruto.media.ffmpeg.internal.ProcessRunner;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies subprocess cancellation cleanup, stderr tail bounding, and zero pipe deadlock without requiring ffmpeg.
@NotNullByDefault
final class ProcessRunnerCancellationTest {
    /// Child JVM main that sleeps long enough to be cancelled by the test.
    public static void main(String[] args) throws InterruptedException {
        Thread.sleep(60_000L);
    }

    /// Cancelling a running child process terminates it promptly with OperationCancelledException.
    @Test
    void cancellationTerminatesSubprocessPromptly() {
        String javaBin = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java").toString();
        String cp = System.getProperty("java.class.path");
        var cmd = List.of(javaBin, "-cp", cp, ProcessRunnerCancellationTest.class.getName());
        var source = new CancellationSource();
        var tail = new BoundedTailBuffer(4096);

        try (var scheduler = Executors.newSingleThreadScheduledExecutor()) {
            scheduler.schedule(source::cancel, 250L, TimeUnit.MILLISECONDS);
            long start = System.nanoTime();
            assertThrows(OperationCancelledException.class, () ->
                    ProcessRunner.run(cmd, null, stdout -> {
                        byte[] buf = new byte[1024];
                        while (stdout.read(buf) >= 0) {
                            // Drain until termination.
                        }
                    }, source.token(), Duration.ofMillis(200), null, tail));
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            assertTrue(elapsedMs < 5_000L, "Expected prompt termination, took " + elapsedMs + " ms");
        }
    }

    /// Verifies ring buffer keeps only the trailing capacity bytes on wrap-around.
    @Test
    void boundedTailBufferRetainsTrailingBytes() {
        var tail = new BoundedTailBuffer(5);
        byte[] a = "abc".getBytes(StandardCharsets.UTF_8);
        byte[] b = "defg".getBytes(StandardCharsets.UTF_8);
        tail.append(a, 0, a.length);
        tail.append(b, 0, b.length);
        assertEquals("cdefg", tail.asString());

        byte[] c = "0123456789".getBytes(StandardCharsets.UTF_8);
        tail.append(c, 0, c.length);
        assertEquals("56789", tail.asString());
    }
}
