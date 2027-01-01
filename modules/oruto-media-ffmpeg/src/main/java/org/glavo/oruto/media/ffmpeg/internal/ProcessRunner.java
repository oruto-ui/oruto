package org.glavo.oruto.media.ffmpeg.internal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.base.CancellationToken;
import org.glavo.oruto.base.OperationCancelledException;
import org.glavo.oruto.media.pipeline.MediaPipelineException;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Supervises external subprocesses with concurrent virtual-thread stream draining, bounded stderr capture,
/// and cooperative {@link CancellationToken} termination leaving zero zombie processes.
@NotNullByDefault
public final class ProcessRunner {
    /// Poll interval checking {@link CancellationToken#isCancelled()}.
    private static final long CANCEL_POLL_MS = 50L;

    /// Utility class only.
    private ProcessRunner() {}

    /// Consumes a subprocess stdout stream while draining stderr concurrently.
    @FunctionalInterface
    @NotNullByDefault
    public interface StdoutConsumer {
        /// Reads {@code stdout} until EOF.
        void read(InputStream stdout) throws IOException;
    }

    /// Executes {@code command} with optional stdin bytes, streaming stdout to {@code stdoutConsumer}.
    public static int run(
            List<String> command,
            byte @Nullable [] stdinBytes,
            StdoutConsumer stdoutConsumer,
            CancellationToken token,
            Duration graceTimeout,
            @Nullable Duration overallTimeout,
            BoundedTailBuffer stderrTail
    ) throws IOException {
        token.throwIfCancelled();
        var process = new ProcessBuilder(command).start();
        var cancelledByToken = new AtomicBoolean();
        var timedOut = new AtomicBoolean();
        var done = new AtomicBoolean();

        Thread stderrDrainer = startStderrDrainer(process.getErrorStream(), stderrTail);
        @Nullable Thread stdinWriter = null;
        if (stdinBytes != null) {
            byte[] payload = stdinBytes;
            stdinWriter = Thread.ofVirtual().name("oruto-ffmpeg-stdin").start(() -> {
                try (OutputStream out = process.getOutputStream()) {
                    out.write(payload);
                    out.flush();
                } catch (IOException ignored) {
                    // Process may exit early (e.g., invalid media or cancellation).
                }
            });
        } else {
            closeQuietly(process.getOutputStream());
        }

        long deadlineNanos = overallTimeout != null
                ? System.nanoTime() + overallTimeout.toNanos() : Long.MAX_VALUE;
        Thread watcher = Thread.ofVirtual().name("oruto-ffmpeg-watch").start(() -> {
            while (!done.get() && process.isAlive()) {
                if (token.isCancelled()) {
                    cancelledByToken.set(true);
                    terminateProcess(process, graceTimeout);
                    return;
                }
                if (overallTimeout != null && System.nanoTime() >= deadlineNanos) {
                    timedOut.set(true);
                    terminateProcess(process, graceTimeout);
                    return;
                }
                try {
                    Thread.sleep(CANCEL_POLL_MS);
                } catch (InterruptedException ignored) {
                    return;
                }
            }
        });

        @Nullable IOException stdoutFailure = null;
        try (InputStream stdout = process.getInputStream()) {
            stdoutConsumer.read(stdout);
        } catch (IOException ex) {
            stdoutFailure = ex;
        } finally {
            done.set(true);
            watcher.interrupt();
        }

        int exitCode;
        try {
            if (cancelledByToken.get() || token.isCancelled()) {
                terminateProcess(process, graceTimeout);
                exitCode = process.waitFor();
            } else {
                exitCode = process.waitFor();
            }
        } catch (InterruptedException ex) {
            terminateProcess(process, graceTimeout);
            Thread.currentThread().interrupt();
            throw new MediaPipelineException("Interrupted while waiting for subprocess", -1, stderrTail.asString(), ex);
        } finally {
            done.set(true);
            watcher.interrupt();
            joinQuietly(stderrDrainer, 2_000L);
            if (stdinWriter != null) joinQuietly(stdinWriter, 2_000L);
        }

        if (cancelledByToken.get() || token.isCancelled()) {
            throw new OperationCancelledException();
        }
        if (timedOut.get()) {
            throw new MediaPipelineException("Subprocess timed out after " + overallTimeout, exitCode, stderrTail.asString());
        }
        if (stdoutFailure != null) {
            throw stdoutFailure;
        }
        return exitCode;
    }

    /// Starts a virtual thread draining {@code stderr} into {@code tail}.
    public static Thread startStderrDrainer(InputStream stderr, BoundedTailBuffer tail) {
        return Thread.ofVirtual().name("oruto-ffmpeg-stderr").start(() -> {
            byte[] buf = new byte[4096];
            try (InputStream in = stderr) {
                int read;
                while ((read = in.read(buf)) >= 0) {
                    tail.append(buf, 0, read);
                }
            } catch (IOException ignored) {
                // Stream closed on process termination.
            }
        });
    }

    /// Terminates {@code process} and any descendants gracefully, escalating to forced kill after {@code graceTimeout}.
    public static void terminateProcess(Process process, Duration graceTimeout) {
        if (!process.isAlive()) return;
        process.destroy();
        long waitMillis = Math.max(0L, graceTimeout.toMillis());
        try {
            if (waitMillis > 0L && process.waitFor(waitMillis, TimeUnit.MILLISECONDS)) {
                return;
            }
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        process.descendants().forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(1_000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /// Joins {@code thread} briefly without propagating interruption.
    public static void joinQuietly(Thread thread, long timeoutMillis) {
        try {
            thread.join(timeoutMillis);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    /// Closes an output stream suppressing IO errors during teardown.
    private static void closeQuietly(OutputStream out) {
        try {
            out.close();
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }
}
