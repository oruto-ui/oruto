package org.glavo.oruto.audio.spi;

import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioSampleFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Silent deterministic fallback and test backend supporting manual synchronous block stepping.
@NotNullByDefault
public final class NullAudioBackendProvider implements AudioBackendProvider {
    /// Stable provider identifier.
    public static final String ID = "null";
    /// Lowest fallback priority so real system backends always win when available.
    public static final int PRIORITY = -1000;

    /// Most recent driver created by this provider instance (avoiding global state collisions across tests).
    private final AtomicReference<@Nullable TestAudioDriver> activeDriver = new AtomicReference<>();

    /// Creates a null audio backend provider.
    public NullAudioBackendProvider() {}

    /// Returns `"null"`.
    @Override
    public String id() {
        return ID;
    }

    /// Returns `-1000`.
    @Override
    public int priority() {
        return PRIORITY;
    }

    /// Always available on every platform and headless CI environment.
    @Override
    public boolean isAvailable() {
        return true;
    }

    /// Returns a single synthetic silent output device descriptor.
    @Override
    public @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        return List.of(new AudioDeviceInfo(
                ID,
                "Null Audio Output",
                true,
                AudioFormat.STEREO_48K_FLOAT,
                64,
                4096,
                true
        ));
    }

    /// Opens a deterministic silent session controllable via [#activeDriver()].
    @Override
    public AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(callback, "callback");
        AudioFormat format = config.preferredFormat();
        int bufferFrames = config.resolvedBufferFrames(format.sampleRate());
        long latencyNanos = Math.round((double) bufferFrames * 1_000_000_000.0 / format.sampleRate());
        var session = new NullSession(format, bufferFrames, config.shareMode(), latencyNanos, callback);
        activeDriver.set(session.driver);
        return session;
    }

    /// Returns the deterministic driver handle for the most recently opened session on this provider instance.
    public @Nullable TestAudioDriver activeDriver() {
        return activeDriver.get();
    }

    /// Deterministic stepping controller attached to a [NullAudioBackendProvider] session.
    @NotNullByDefault
    public static final class TestAudioDriver {
        /// Owning silent session.
        private final NullSession session;

        /// Creates a test driver bound to `session`.
        TestAudioDriver(NullSession session) {
            this.session = session;
        }

        /// Synchronously invokes the render callback for one full buffer block when running.
        ///
        /// @return number of rendered frames, or `0` if the session is stopped or closed
        public int stepBlock() {
            return session.stepBlock();
        }

        /// Advances the session's reported xrun counter for telemetry assertions.
        public void simulateXrun(long count) {
            if (count > 0L) {
                session.xrunCount.addAndGet(count);
            }
        }

        /// Returns the total number of blocks stepped on this driver.
        public long totalBlocksStepped() {
            return session.blocksStepped.get();
        }

        /// Returns whether the underlying session is currently running.
        public boolean isRunning() {
            return session.isRunning();
        }

        /// Returns whether the underlying session has been closed.
        public boolean isClosed() {
            return session.closed.get();
        }

        /// Returns a copy of the last rendered block decoded to normalized float samples.
        public float[] lastBlockFloat() {
            return session.copyLastBlockFloat();
        }

        /// Returns the buffer period in frames negotiated for this session.
        public int bufferFrames() {
            return session.actualBufferFrames();
        }

        /// Returns the negotiated output PCM format.
        public AudioFormat format() {
            return session.actualFormat();
        }
    }

    /// Silent deterministic session backed by a reusable off-heap block buffer.
    @NotNullByDefault
    private static final class NullSession implements AudioOutputSession {
        /// Negotiated output format.
        private final AudioFormat format;
        /// Negotiated buffer period in frames.
        private final int bufferFrames;
        /// Negotiated share mode.
        private final AudioShareMode shareMode;
        /// Estimated latency in nanoseconds.
        private final long estimatedLatencyNanos;
        /// Audio render callback provided by [org.glavo.oruto.audio.AudioEngine].
        private final AudioRenderCallback callback;
        /// Off-heap arena owning [#blockBuffer].
        private final Arena arena;
        /// Reusable output block segment.
        private final MemorySegment blockBuffer;
        /// Running state flag.
        private final AtomicBoolean running = new AtomicBoolean();
        /// Closed state flag.
        private final AtomicBoolean closed = new AtomicBoolean();
        /// Simulated xrun counter.
        private final AtomicLong xrunCount = new AtomicLong();
        /// Count of rendered blocks stepped by the test driver.
        private final AtomicLong blocksStepped = new AtomicLong();
        /// Test driver facade.
        private final TestAudioDriver driver;

        /// Initializes buffers and driver handle.
        NullSession(
                AudioFormat format,
                int bufferFrames,
                AudioShareMode shareMode,
                long estimatedLatencyNanos,
                AudioRenderCallback callback
        ) {
            this.format = format;
            this.bufferFrames = bufferFrames;
            this.shareMode = shareMode;
            this.estimatedLatencyNanos = estimatedLatencyNanos;
            this.callback = callback;
            this.arena = Arena.ofShared();
            this.blockBuffer = arena.allocate(format.bytesForFrames(bufferFrames), 8);
            this.driver = new TestAudioDriver(this);
        }

        /// Executes one synchronous render block if running and open.
        synchronized int stepBlock() {
            if (closed.get() || !running.get()) {
                return 0;
            }
            blockBuffer.fill((byte) 0);
            int rendered = callback.render(blockBuffer, bufferFrames, format);
            blocksStepped.incrementAndGet();
            return rendered;
        }

        /// Converts the last rendered block into interleaved float PCM samples.
        synchronized float[] copyLastBlockFloat() {
            int totalSamples = bufferFrames * format.channels();
            float[] out = new float[totalSamples];
            if (closed.get()) {
                return out;
            }
            AudioSampleFormat sampleFormat = format.sampleFormat();
            long offset = 0L;
            for (int i = 0; i < totalSamples; i++) {
                out[i] = switch (sampleFormat) {
                    case FLOAT32 -> blockBuffer.get(ValueLayout.JAVA_FLOAT_UNALIGNED, offset);
                    case INT16 -> blockBuffer.get(ValueLayout.JAVA_SHORT_UNALIGNED, offset) / 32_768f;
                    case INT24_PACKED -> {
                        int b0 = blockBuffer.get(ValueLayout.JAVA_BYTE, offset) & 0xFF;
                        int b1 = blockBuffer.get(ValueLayout.JAVA_BYTE, offset + 1L) & 0xFF;
                        int b2 = blockBuffer.get(ValueLayout.JAVA_BYTE, offset + 2L);
                        yield ((b2 << 16) | (b1 << 8) | b0) / 8_388_608f;
                    }
                    case INT32 -> (float) (blockBuffer.get(ValueLayout.JAVA_INT_UNALIGNED, offset) / 2_147_483_648.0);
                };
                offset += sampleFormat.bytesPerSample();
            }
            return out;
        }

        @Override
        public AudioFormat actualFormat() {
            return format;
        }

        @Override
        public int actualBufferFrames() {
            return bufferFrames;
        }

        @Override
        public AudioShareMode actualShareMode() {
            return shareMode;
        }

        @Override
        public long estimatedLatencyNanos() {
            return estimatedLatencyNanos;
        }

        @Override
        public void start() {
            if (!closed.get()) {
                running.set(true);
            }
        }

        @Override
        public void stop() {
            running.set(false);
        }

        @Override
        public boolean isRunning() {
            return running.get() && !closed.get();
        }

        @Override
        public long xrunCount() {
            return xrunCount.get();
        }

        @Override
        public synchronized void close() {
            if (closed.compareAndSet(false, true)) {
                running.set(false);
                arena.close();
            }
        }
    }
}
