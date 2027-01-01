package org.glavo.oruto.audio.spi;

import java.io.IOException;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.jetbrains.annotations.NotNullByDefault;

/// Active audio output session returned by an [AudioBackendProvider].
@NotNullByDefault
public interface AudioOutputSession extends AutoCloseable {
    /// Returns the actual negotiated output PCM format.
    AudioFormat actualFormat();

    /// Returns the negotiated buffer period in frames.
    int actualBufferFrames();

    /// Returns the actual share mode granted by the operating system.
    AudioShareMode actualShareMode();

    /// Returns the estimated output latency in nanoseconds.
    long estimatedLatencyNanos();

    /// Starts hardware or driver output playback.
    void start();

    /// Suspends hardware or driver output playback so idle audio consumes zero CPU.
    void stop();

    /// Returns `true` while output playback is active.
    boolean isRunning();

    /// Returns the cumulative count of underruns or overruns reported by this session.
    long xrunCount();

    /// Returns `true` when [org.glavo.oruto.audio.AudioEngine]'s dedicated thread should call [#pump()]
    /// repeatedly while running. Self-driven or test-stepped backends return `false`.
    default boolean isExternallyDriven() {
        return false;
    }

    /// Renders and pushes one output period when [#isExternallyDriven()] returns `true`.
    default void pump() throws IOException {}

    /// Releases all native or test resources idempotently.
    @Override
    void close();
}
