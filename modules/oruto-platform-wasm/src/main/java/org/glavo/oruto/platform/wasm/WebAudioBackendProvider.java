package org.glavo.oruto.platform.wasm;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioSampleFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.spi.AudioBackendProvider;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.glavo.oruto.platform.wasm.internal.WebAudioBrowserDriver;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Browser Web Audio API backend for GraalVM Web Image / Wasm builds.
///
/// Degrades cleanly (`isAvailable() == false`) on standard JVM runtimes without a browser `AudioContext`.
@NotNullByDefault
public final class WebAudioBackendProvider implements AudioBackendProvider {
    /// Stable provider identifier.
    public static final String ID = "web-audio";
    /// Priority below native desktop backends and above the pure-Java null fallback.
    public static final int PRIORITY = 50;

    /// Underlying browser or test Web Audio driver.
    private final WebAudioBrowserDriver.Driver driver;

    /// Creates a provider bound to the browser `AudioContext` bridge.
    public WebAudioBackendProvider() {
        this(WebAudioBrowserDriver.BROWSER);
    }

    /// Creates a provider bound to an explicit test driver.
    WebAudioBackendProvider(WebAudioBrowserDriver.Driver driver) {
        this.driver = Objects.requireNonNull(driver, "driver");
    }

    /// Returns `"web-audio"`.
    @Override
    public String id() {
        return ID;
    }

    /// Returns `50`.
    @Override
    public int priority() {
        return PRIORITY;
    }

    /// Returns `true` only inside browser environments exposing `AudioContext`.
    @Override
    public boolean isAvailable() {
        return driver.isSupported();
    }

    /// Returns the browser default audio output descriptor when Web Audio is available.
    @Override
    public @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        if (!driver.isSupported()) {
            return List.of();
        }
        return List.of(new AudioDeviceInfo(
                "default",
                "Browser Web Audio Output",
                true,
                AudioFormat.STEREO_48K_FLOAT,
                128,
                4096,
                false
        ));
    }

    /// Opens a Web Audio output session scheduling interleaved float PCM blocks.
    @Override
    public AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(callback, "callback");
        if (!driver.isSupported()) {
            throw new IOException("Browser Web Audio API is unavailable");
        }
        AudioFormat requested = config.preferredFormat();
        @Nullable WebAudioBrowserDriver.Handle handle = driver.open(requested.sampleRate(), requested.channels());
        if (handle == null) {
            throw new IOException("Failed to initialize browser AudioContext");
        }
        int sampleRate = Math.max(AudioFormat.MIN_SAMPLE_RATE,
                Math.min(AudioFormat.MAX_SAMPLE_RATE, handle.sampleRate()));
        AudioFormat actualFormat = new AudioFormat(sampleRate, requested.channels(), AudioSampleFormat.FLOAT32);
        int bufferFrames = config.resolvedBufferFrames(sampleRate);
        long latencyNanos = Math.round((double) bufferFrames * 2_000_000_000.0 / sampleRate);
        return new WebAudioSession(handle, actualFormat, bufferFrames, latencyNanos, callback);
    }

    /// Web Audio session scheduling rendered PCM blocks through [WebAudioBrowserDriver.Handle].
    @NotNullByDefault
    private static final class WebAudioSession implements AudioOutputSession {
        /// Underlying browser context handle.
        private final WebAudioBrowserDriver.Handle handle;
        /// Negotiated output format (`FLOAT32`).
        private final AudioFormat actualFormat;
        /// Block size scheduled per pump call.
        private final int bufferFrames;
        /// Estimated scheduling latency in nanoseconds.
        private final long estimatedLatencyNanos;
        /// Mixer render callback.
        private final AudioRenderCallback callback;
        /// Reusable off-heap block segment for rendering.
        private final Arena arena;
        /// Output segment handed to [#callback].
        private final MemorySegment segment;
        /// Reusable interleaved float array uploaded to Web Audio JS.
        private final float[] interleaved;
        /// Running flag.
        private final AtomicBoolean running = new AtomicBoolean();
        /// Closed flag.
        private final AtomicBoolean closed = new AtomicBoolean();

        /// Initializes buffers and state for a Web Audio session.
        WebAudioSession(
                WebAudioBrowserDriver.Handle handle,
                AudioFormat actualFormat,
                int bufferFrames,
                long estimatedLatencyNanos,
                AudioRenderCallback callback
        ) {
            this.handle = handle;
            this.actualFormat = actualFormat;
            this.bufferFrames = bufferFrames;
            this.estimatedLatencyNanos = estimatedLatencyNanos;
            this.callback = callback;
            this.arena = Arena.ofShared();
            this.segment = arena.allocate(actualFormat.bytesForFrames(bufferFrames), 8);
            this.interleaved = new float[bufferFrames * actualFormat.channels()];
        }

        @Override
        public AudioFormat actualFormat() {
            return actualFormat;
        }

        @Override
        public int actualBufferFrames() {
            return bufferFrames;
        }

        @Override
        public AudioShareMode actualShareMode() {
            return AudioShareMode.SHARED;
        }

        @Override
        public long estimatedLatencyNanos() {
            return estimatedLatencyNanos;
        }

        @Override
        public void start() {
            if (!closed.get()) {
                running.set(true);
                handle.resume();
            }
        }

        @Override
        public void stop() {
            if (!closed.get() && running.getAndSet(false)) {
                handle.suspend();
            }
        }

        @Override
        public void pump() {
            if (closed.get() || !running.get()) {
                return;
            }
            if (!handle.isRunning()) {
                handle.resume();
                return;
            }
            int rendered = callback.render(segment, bufferFrames, actualFormat);
            if (rendered > 0) {
                int floatCount = rendered * actualFormat.channels();
                MemorySegment.copy(segment, ValueLayout.JAVA_FLOAT_UNALIGNED, 0L, interleaved, 0, floatCount);
                handle.scheduleInterleavedFloat(interleaved, rendered, actualFormat.channels(), actualFormat.sampleRate());
            }
        }

        @Override
        public boolean isRunning() {
            return running.get() && !closed.get();
        }

        @Override
        public long xrunCount() {
            return 0L;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                running.set(false);
                handle.close();
                arena.close();
            }
        }
    }
}
